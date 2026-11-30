package com.ScienceFiction.DronePassAndroid.feature.weather

import com.ScienceFiction.DronePassAndroid.core.util.launchCatchingStorageErrors
import androidx.annotation.StringRes
import com.ScienceFiction.DronePassAndroid.R
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ScienceFiction.DronePassAndroid.core.data.repository.TimeMachineWeather
import com.ScienceFiction.DronePassAndroid.core.data.repository.WeatherRepository
import com.ScienceFiction.DronePassAndroid.core.location.DeviceLocation
import com.ScienceFiction.DronePassAndroid.core.location.DeviceLocationReader
import com.ScienceFiction.DronePassAndroid.core.location.DeviceLocationResult
import com.ScienceFiction.DronePassAndroid.core.location.LocationConsentRepository
import com.ScienceFiction.DronePassAndroid.core.location.LocationPurpose
import com.ScienceFiction.DronePassAndroid.core.location.LocationRecipient
import com.ScienceFiction.DronePassAndroid.core.location.LocationUsage
import com.ScienceFiction.DronePassAndroid.core.location.LocationUsagePurpose
import com.ScienceFiction.DronePassAndroid.core.location.MapCenterStore
import com.ScienceFiction.DronePassAndroid.core.util.AnalyticsLogger
import com.ScienceFiction.DronePassAndroid.core.util.DroneCategory
import com.ScienceFiction.DronePassAndroid.domain.model.WeatherData
import com.ScienceFiction.DronePassAndroid.service.NotificationScheduleRestorer
import com.ScienceFiction.DronePassAndroid.core.data.remote.weather.WeatherServiceException
import com.ScienceFiction.DronePassAndroid.core.data.remote.weather.WeatherServiceFailure
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject

private const val WEATHER_GPS_ACCURACY_THRESHOLD_METERS = 50.0

internal val WeatherDroneCategoryPreferenceKey = stringPreferencesKey("selectedDroneCategory")
internal val LegacyWeatherDroneCategoryPreferenceKey = stringPreferencesKey("weather_drone_category")
internal const val WeatherAutoRefreshIntervalMs = 3 * 60 * 1000L

internal fun storedWeatherDroneCategory(preferences: Preferences): DroneCategory {
    return DroneCategory.fromStoredValue(preferences[WeatherDroneCategoryPreferenceKey])
        ?: DroneCategory.fromStoredValue(preferences[LegacyWeatherDroneCategoryPreferenceKey])
        ?: DroneCategory.IosDefault
}

internal fun shouldFetchWeatherAfterCategorySelection(
    refreshWeather: Boolean = true,
): Boolean {
    return refreshWeather
}

internal enum class WeatherLocationSource { DEVICE, MAP_CENTER, UNAVAILABLE }

/**
 * 날씨 기준 위치 결정. 동의가 없거나 OS 위치 권한을 끈 경우(일시 중지, 위치약관 제9조②)는 지도 중심으로
 * 대체한다. 동의·권한이 있는데 위치를 못 읽은 경우는 대체하지 않고 오류로 둔다.
 */
internal fun resolveWeatherLocationSource(result: DeviceLocationResult): WeatherLocationSource = when (result) {
    is DeviceLocationResult.Available -> WeatherLocationSource.DEVICE
    DeviceLocationResult.NotAllowed,
    DeviceLocationResult.PermissionDenied -> WeatherLocationSource.MAP_CENTER
    DeviceLocationResult.Unavailable -> WeatherLocationSource.UNAVAILABLE
}

/** 날씨·일출/일몰의 기준 위치. 화면(지도 카드·시트)에 표시한다(사양 v2 A-8). */
enum class WeatherLocationBasis(
    @StringRes val labelRes: Int,
    /** 날씨 시트의 일출·일몰 카드 아래 설명(D-54, iOS 와 같은 문안). */
    @StringRes val sunBasisRes: Int,
) {
    /** 날씨·일출/일몰(P2)에 동의해 기기 위치로 받았다. */
    DEVICE(R.string.weather_basis_current_location, R.string.weather_sun_basis_current_location),

    /**
     * 동의(또는 OS 권한)가 없어 이용자가 정한 지도 중심으로 받았다.
     * 동의했는데 위치를 못 읽은 경우는 지도 중심으로 대체하지 않으므로 이 값이 되지 않는다.
     */
    MAP_CENTER(R.string.weather_basis_map_center, R.string.weather_sun_basis_map_center),
}

@HiltViewModel
class WeatherViewModel @Inject constructor(
    private val weatherRepository: WeatherRepository,
    private val deviceLocationReader: DeviceLocationReader,
    private val locationConsentRepository: LocationConsentRepository,
    private val mapCenterStore: MapCenterStore,
    private val dataStore: DataStore<Preferences>,
    private val analyticsLogger: AnalyticsLogger,
    private val notificationScheduleRestorer: NotificationScheduleRestorer,
) : ViewModel() {

    private val _weatherData = MutableStateFlow<WeatherData?>(null)
    val weatherData: StateFlow<WeatherData?> = _weatherData.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    /**
     * 에러 상태. UI 에서 `stringResource(error.messageRes)` 로 다국어 변환한다 (D-M9).
     */
    private val _error = MutableStateFlow<WeatherError?>(null)
    val error: StateFlow<WeatherError?> = _error.asStateFlow()

    private val _lastUpdateTime = MutableStateFlow<Long?>(null)
    val lastUpdateTime: StateFlow<Long?> = _lastUpdateTime.asStateFlow()

    private val _locationAccuracyMeters = MutableStateFlow<Double?>(null)
    val locationAccuracyMeters: StateFlow<Double?> = _locationAccuracyMeters.asStateFlow()

    private val _isUsingGps = MutableStateFlow(false)
    val isUsingGps: StateFlow<Boolean> = _isUsingGps.asStateFlow()

    /** 첫 요청 전에는 기준을 알 수 없어 표시하지 않는다(null). */
    private val _locationBasis = MutableStateFlow<WeatherLocationBasis?>(null)
    val locationBasis: StateFlow<WeatherLocationBasis?> = _locationBasis.asStateFlow()

    private val deviceSunBasisHolder = DeviceSunBasisHolder {
        locationConsentRepository.agreedAtNow(LocationPurpose.WEATHER_AND_SUN)
    }

    /** 마지막으로 성공한 기기 위치 요청의 좌표. 카드는 쓸 때마다 [canUseDeviceBasis] 를 확인한다. */
    internal val deviceSunBasis: StateFlow<DeviceSunBasis?> = deviceSunBasisHolder.basis

    private val _weatherConsentAt = MutableStateFlow<Long?>(null)

    /** 지금 날씨·일출/일몰 목적에 동의한 시각. 동의가 없으면 null. */
    internal val weatherConsentAt: StateFlow<Long?> = _weatherConsentAt.asStateFlow()

    /** 좌표를 지운 뒤 날씨를 다시 받기 전인지. 그동안은 타임머신 예보 때문에 위치를 읽지 않는다. */
    private var awaitsWeatherAfterClear = false

    private val _refreshCompleted = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val refreshCompleted: SharedFlow<Unit> = _refreshCompleted

    val selectedCategory: StateFlow<DroneCategory> = dataStore.data
        .map { preferences -> storedWeatherDroneCategory(preferences) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), DroneCategory.IosDefault)

    /**
     * 자동 갱신 Job. Composable 의 ON_START/ON_STOP 라이프사이클에 맞춰 시작/중단된다.
     * 백그라운드 무한 새로고침으로 인한 배터리/요금 부담을 차단한다.
     */
    private var autoRefreshJob: Job? = null
    private var timeMachineJob: Job? = null

    /** 타임머신 시간별 예보(D-59). 없으면 null(카드의 날씨 칸은 '–'). */
    val timeMachineWeather: StateFlow<TimeMachineWeather?> = weatherRepository.timeMachineWeather

    init {
        // 초기 1회 로드만 init 에서. 자동 갱신은 화면이 START 될 때만 시작.
        refreshWeather(showRefreshMessage = false)
        // 동의가 바뀌면 남은 기기 위치를 바로 지운다. 아래 날씨 요청이 끝나기를 기다리지 않게 따로 받는다.
        viewModelScope.launchCatchingStorageErrors {
            var previous: Long? = null
            locationConsentRepository.agreedAt(LocationPurpose.WEATHER_AND_SUN).collect { consentAt ->
                if (previous != null && previous != consentAt) clearDeviceCoordinates()
                previous = consentAt
                _weatherConsentAt.value = consentAt
            }
        }
        // 위치 동의·철회 즉시 기준 위치를 바꿔 다시 불러온다. 철회한 뒤 바로 다시 동의해도 시각이 달라 놓치지 않는다.
        viewModelScope.launchCatchingStorageErrors {
            locationConsentRepository.agreedAt(LocationPurpose.WEATHER_AND_SUN).drop(1).collect {
                weatherRepository.invalidateCache()
                fetchCurrentLocationAndWeather()
            }
        }
    }

    /**
     * 드론 카테고리 변경.
     *
     * iOS 는 WeatherForecastView 의 현재 날씨 카드에서 선택할 때만 날씨를 다시 가져오고,
     * WeatherInfoView 의 설명용 선택 메뉴에서는 저장값만 바꾼다.
     */
    fun setCategory(category: DroneCategory, refreshWeather: Boolean = true) {
        viewModelScope.launchCatchingStorageErrors {
            dataStore.edit { preferences ->
                preferences[WeatherDroneCategoryPreferenceKey] = category.iosRawValue
                preferences.remove(LegacyWeatherDroneCategoryPreferenceKey)
            }
            // WeatherForecastView 는 카테고리 변경 시 현재 위치 기준으로 강제 갱신한다.
            if (
                shouldFetchWeatherAfterCategorySelection(
                    refreshWeather = refreshWeather,
                )
            ) {
                weatherRepository.invalidateCache()
                fetchCurrentLocationAndWeather(categoryOverride = category)
            }
        }
    }

    /**
     * 위치 권한이 새로 허용된 직후 한 번 다시 불러온다.
     * 첫 실행에서는 권한을 허용하기 전에 보낸 요청이 권한 오류로 끝나, 그대로 두면 다음 자동 갱신(3분)까지
     * "위치 권한이 필요합니다" 가 남는다.
     */
    fun refreshAfterLocationPermissionGranted() {
        viewModelScope.launchCatchingStorageErrors { fetchCurrentLocationAndWeather() }
    }

    /**
     * 수동 갱신
     */
    fun refreshWeather(showRefreshMessage: Boolean = true) {
        analyticsLogger.logWeatherViewed()
        viewModelScope.launchCatchingStorageErrors {
            weatherRepository.invalidateCache()
            fetchCurrentLocationAndWeather()
            if (showRefreshMessage) {
                _refreshCompleted.tryEmit(Unit)
            }
        }
    }

    /**
     * 화면이 START 상태일 때만 3분 간격 자동 갱신을 시작한다.
     * Composable 의 DisposableEffect(ON_START) 에서 호출한다.
     *
     * 앱으로 돌아오면(START) 곧바로 한 번 갱신한다. 유효 기간 안의 요청은 중계 서버 캐시가
     * 받아 주므로 Apple 호출이 늘지 않고, 시작 직후 init 갱신과 겹치면 리포지토리가 한 번만 보낸다.
     */
    fun startAutoRefresh() {
        if (autoRefreshJob?.isActive == true) return
        autoRefreshJob = viewModelScope.launchCatchingStorageErrors {
            fetchCurrentLocationAndWeather()
            while (isActive) {
                delay(WeatherAutoRefreshIntervalMs)
                weatherRepository.invalidateCache()
                fetchCurrentLocationAndWeather()
            }
        }
    }

    /**
     * 화면이 STOP 될 때 자동 갱신을 중단한다.
     */
    fun stopAutoRefresh() {
        autoRefreshJob?.cancel()
        autoRefreshJob = null
    }

    /** 남은 기기 좌표를 모두 지운다. 타임머신 예보는 비우지 않는다(D-94). */
    private fun clearDeviceCoordinates() {
        deviceSunBasisHolder.clear()
        weatherRepository.clearRequestedCoordinate()
        awaitsWeatherAfterClear = true
    }

    /**
     * 타임머신을 쓰는 동안 시간별 예보를 준비한다(D-59·D-84). 같은 격자에서 1시간 안이면 위치를 읽지 않는다.
     * 기준 위치는 날씨 카드와 같은 규칙이다(동의·권한이 있으면 기기 위치, 없으면 지도 중심).
     * 기기 위치는 [DeviceLocationReader] 로만 읽어 동의 확인과 위치정보 이용 기록이 함께 남는다.
     * 칸을 옮길 때마다 부르지 않는다(타임머신에 들어갈 때와 날씨를 새로 받았을 때만).
     */
    fun ensureTimeMachineWeather() {
        if (timeMachineJob?.isActive == true) return
        val last = weatherRepository.lastRequestedCoordinate()
        val shouldPrepare = shouldPrepareTimeMachineWeather(last, awaitsWeatherAfterClear) { latitude, longitude ->
            weatherRepository.needsTimeMachineWeather(latitude, longitude, System.currentTimeMillis())
        }
        if (!shouldPrepare) return
        timeMachineJob = viewModelScope.launchCatchingStorageErrors {
            val consentAt = deviceSunBasisHolder.consentBeforeRead()
            val result = deviceLocationReader.read(
                LocationUsage(LocationUsagePurpose.WEATHER, LocationRecipient.WEATHERKIT_VIA_SERVER),
            )
            if (result is DeviceLocationResult.Available && !deviceSunBasisHolder.isCurrent(consentAt)) {
                return@launchCatchingStorageErrors
            }
            val coordinate = when (resolveWeatherLocationSource(result)) {
                WeatherLocationSource.DEVICE ->
                    (result as DeviceLocationResult.Available).location.let { it.latitude to it.longitude }
                WeatherLocationSource.MAP_CENTER -> mapCenterStore.weatherBasisCenter().let { it.latitude to it.longitude }
                WeatherLocationSource.UNAVAILABLE -> null
            } ?: return@launchCatchingStorageErrors
            weatherRepository.fetchTimeMachineWeather(coordinate.first, coordinate.second)
        }
    }

    /**
     * 현재 위치 가져와서 날씨 조회.
     * 위치 동의가 없으면 기기 위치를 읽지 않고, 그 시점의 지도 중심으로 요청한다.
     */
    private suspend fun fetchCurrentLocationAndWeather(categoryOverride: DroneCategory? = null) {
        _isLoading.value = true
        _error.value = null

        // 위치를 읽는 동안이나 날씨를 받는 동안 동의가 바뀌면 그 위치를 쓰지 않는다(동의 변경을 받는 쪽에서 다시 요청한다).
        val consentAt = deviceSunBasisHolder.consentBeforeRead()
        // 일출·일몰 시각도 같은 날씨 응답(회사 서버 경유 WeatherKit)에서 온다.
        val result = deviceLocationReader.read(
            LocationUsage(LocationUsagePurpose.WEATHER, LocationRecipient.WEATHERKIT_VIA_SERVER),
            LocationUsage(LocationUsagePurpose.SUNRISE_SUNSET, LocationRecipient.WEATHERKIT_VIA_SERVER),
        )
        when (resolveWeatherLocationSource(result)) {
            WeatherLocationSource.DEVICE -> {
                if (consentAt == null || !deviceSunBasisHolder.isCurrent(consentAt)) {
                    _isLoading.value = false
                    return
                }
                fetchWeatherForUserLocation(
                    location = (result as DeviceLocationResult.Available).location,
                    consentAt = consentAt,
                    categoryOverride = categoryOverride,
                )
            }
            WeatherLocationSource.MAP_CENTER -> fetchWeatherForMapCenter(categoryOverride)
            WeatherLocationSource.UNAVAILABLE -> failWeatherLocation(WeatherError.LocationUnavailable)
        }
    }

    private suspend fun fetchWeatherForUserLocation(
        location: DeviceLocation,
        consentAt: Long,
        categoryOverride: DroneCategory? = null,
    ) {
        _locationBasis.value = WeatherLocationBasis.DEVICE
        updateLocationAccuracy(location)
        fetchWeatherInternal(
            latitude = location.latitude,
            longitude = location.longitude,
            category = categoryOverride ?: selectedCategory.value,
            deviceConsentAt = consentAt,
        )
    }

    private suspend fun fetchWeatherForMapCenter(categoryOverride: DroneCategory? = null) {
        _locationBasis.value = WeatherLocationBasis.MAP_CENTER
        clearLocationAccuracy()
        // 동의나 OS 권한이 없어 지도 중심을 쓴다. 남은 기기 위치가 있으면 지운다.
        if (deviceSunBasis.value != null) clearDeviceCoordinates()
        val center = mapCenterStore.weatherBasisCenter()
        fetchWeatherInternal(
            latitude = center.latitude,
            longitude = center.longitude,
            category = categoryOverride ?: selectedCategory.value,
            deviceConsentAt = null,
        )
    }

    private fun failWeatherLocation(error: WeatherError) {
        _error.value = error
        clearLocationAccuracy()
        _isLoading.value = false
    }

    private fun updateLocationAccuracy(location: DeviceLocation) {
        val state = resolveWeatherLocationAccuracy(location.accuracyMeters)
        _locationAccuracyMeters.value = state.accuracyMeters
        _isUsingGps.value = state.isUsingGps
    }

    private fun clearLocationAccuracy() {
        _locationAccuracyMeters.value = null
        _isUsingGps.value = false
    }

    /**
     * 날씨 API 호출.
     * 일출·일몰 알림은 날씨를 받은 같은 기준 위치(기기 위치 또는 지도 중심)로 다시 예약한다.
     * [deviceConsentAt] 은 기기 위치로 보낸 요청일 때만 있고, 위치를 읽기 전의 동의 시각이다.
     * 받는 동안 동의가 바뀌었으면(철회한 뒤 다시 동의한 경우 포함) 응답과 위치를 모두 버린다.
     */
    private suspend fun fetchWeatherInternal(
        latitude: Double,
        longitude: Double,
        category: DroneCategory,
        deviceConsentAt: Long?,
    ) {
        weatherRepository.fetchWeather(latitude, longitude, category)
            .onSuccess { data ->
                if (deviceConsentAt != null && !deviceSunBasisHolder.save(latitude, longitude, deviceConsentAt)) {
                    _isLoading.value = false
                    return
                }
                awaitsWeatherAfterClear = false
                _weatherData.value = data
                _error.value = null
                // 중계 서버가 Apple 응답을 받은 시각. 만료 캐시(stale)를 받으면 그 시각이 그대로 보인다.
                _lastUpdateTime.value = data.fetchedAtMillis ?: System.currentTimeMillis()
                if (deviceConsentAt != null) {
                    runCatching {
                        locationConsentRepository.cacheSunAlarmLocation(latitude, longitude, deviceConsentAt)
                    }
                }
                runCatching {
                    val scheduled = notificationScheduleRestorer.rescheduleSunAlarmsForWeatherData(data)
                    if (scheduled && deviceConsentAt != null) {
                        // 이미 받은 날씨로 예약만 한다(위치를 새로 보내지 않는다).
                        locationConsentRepository.recordUsage(
                            LocationUsage(LocationUsagePurpose.SUNRISE_ALERT, LocationRecipient.NONE),
                        )
                    }
                }
            }
            .onFailure { cause ->
                _error.value = resolveWeatherLoadError(cause)
            }
        _isLoading.value = false
    }
}

internal data class WeatherLocationAccuracyState(
    val accuracyMeters: Double?,
    val isUsingGps: Boolean,
)

internal fun resolveWeatherLocationAccuracy(accuracyMeters: Float?): WeatherLocationAccuracyState {
    val normalizedAccuracy = accuracyMeters
        ?.takeIf { it.isFinite() && it >= 0f }
        ?.toDouble()

    return WeatherLocationAccuracyState(
        accuracyMeters = normalizedAccuracy,
        isUsingGps = normalizedAccuracy != null && normalizedAccuracy <= WEATHER_GPS_ACCURACY_THRESHOLD_METERS,
    )
}

/**
 * 날씨 화면에서 발생할 수 있는 에러 종류.
 *
 * UI 는 [messageRes] 를 `stringResource()` 로 변환해 다국어 표시한다 (D-M9).
 */
sealed class WeatherError(
    @StringRes val messageRes: Int,
    val formatArg: String? = null,
) {
    /** 위치 권한 거부됨 (Android 6.0+ runtime permission) */
    data object LocationPermission : WeatherError(R.string.weather_error_location_permission)

    /** 위치 서비스 비활성 / 마지막 위치도 없음 */
    data object LocationUnavailable : WeatherError(R.string.weather_error_location_unavailable)

    /** 중계 서버 상한 초과 등으로 줄 수 있는 날씨가 없음 (`unavailable`) */
    data object ServiceUnavailable : WeatherError(R.string.weather_error_service_unavailable)

    /** App Check 검증 실패 (`permission-denied`) — 비공식 빌드나 오래된 앱 */
    data object AppVerification : WeatherError(R.string.weather_error_app_verification)

    /** 날씨 호출 실패 (네트워크 오류 등) */
    data class LoadFailed(
        val detail: String?,
    ) : WeatherError(
        messageRes = if (detail == null) {
            R.string.weather_error_load_failed
        } else {
            R.string.weather_error_load_failed_detail
        },
        formatArg = detail,
    )

    /** 분류 불가 — 마지막 폴백 */
    data object Unknown : WeatherError(R.string.weather_error_unknown)
}

internal fun resolveWeatherLoadError(cause: Throwable): WeatherError = when (
    (cause as? WeatherServiceException)?.failure
) {
    WeatherServiceFailure.UNAVAILABLE -> WeatherError.ServiceUnavailable
    WeatherServiceFailure.APP_VERIFICATION -> WeatherError.AppVerification
    else -> WeatherError.LoadFailed(cause.localizedMessage)
}
