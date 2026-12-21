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
import com.ScienceFiction.DronePassAndroid.core.data.UserLocationKeys
import com.ScienceFiction.DronePassAndroid.core.data.repository.TimeMachineWeather
import com.ScienceFiction.DronePassAndroid.core.data.repository.WeatherRepository
import com.ScienceFiction.DronePassAndroid.core.data.remote.weather.WeatherRequestBlockedException
import com.ScienceFiction.DronePassAndroid.core.location.DeviceLocationResult
import com.ScienceFiction.DronePassAndroid.core.location.LocationConsentRepository
import com.ScienceFiction.DronePassAndroid.core.location.LocationPurpose
import com.ScienceFiction.DronePassAndroid.core.location.DeviceLocation
import com.ScienceFiction.DronePassAndroid.core.location.DeviceLocationReader
import com.ScienceFiction.DronePassAndroid.core.location.LocationRecipient
import com.ScienceFiction.DronePassAndroid.core.location.LocationUsage
import com.ScienceFiction.DronePassAndroid.core.location.LocationUsagePurpose
import com.ScienceFiction.DronePassAndroid.core.location.MapWeatherBasis
import com.ScienceFiction.DronePassAndroid.subscription.RemoteFeatureFlags
import com.ScienceFiction.DronePassAndroid.core.location.MapCenterStore
import com.ScienceFiction.DronePassAndroid.core.location.WeatherRequestGuard
import com.ScienceFiction.DronePassAndroid.core.location.WeatherRequestSource
import com.ScienceFiction.DronePassAndroid.domain.model.Coordinate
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
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.IOException
import javax.inject.Inject

private const val WEATHER_GPS_ACCURACY_THRESHOLD_METERS = 50.0

internal val WeatherDroneCategoryPreferenceKey = stringPreferencesKey("selectedDroneCategory")
internal val LegacyWeatherDroneCategoryPreferenceKey = stringPreferencesKey("weather_drone_category")
internal const val WeatherAutoRefreshIntervalMs = 3 * 60 * 1000L

/** 지도가 멈춘 뒤 날씨를 다시 받기까지 기다리는 시간. 지도를 이어서 움직이는 동안은 보내지 않는다. */
internal const val MapMoveWeatherRefreshDelayMs = 1_000L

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

/**
 * 날씨·일출/일몰의 기준 위치. 화면(지도 카드·날씨 시트)에 표시하고, TalkBack 도 같은 글자를 읽는다(D-119 4-3 라벨).
 */
enum class WeatherLocationBasis(@StringRes val labelRes: Int) {
    /** 스위치가 꺼진 P2 동의·권한 이용자: 기기의 실제 위치로 받았다. */
    DEVICE(R.string.weather_basis_device_location),

    /** 그 밖: 지도에서 보는 곳(이용자가 옮긴 곳)으로 받았다. */
    MAP_CENTER(R.string.weather_basis_map_center),
}

/**
 * 화면에 보일 기준 라벨. 값과 라벨은 함께 바뀐다. 날씨를 기다리거나(값 없음) 조회에 실패하면(오류) 라벨을 숨기고
 * 오류 문구(E)를 쓴다(D-119 4-3 조건).
 */
internal fun displayedWeatherBasis(
    basis: WeatherLocationBasis?,
    hasWeather: Boolean,
    error: WeatherError?,
): WeatherLocationBasis? = basis?.takeIf { hasWeather && error == null }

/** 화면 날씨 기준의 종류. 바뀌면 이전 종류의 값과 응답을 쓰지 않는다. */
internal enum class WeatherBasisKind { DEVICE, MAP_CENTER, NONE, UNKNOWN }

@HiltViewModel
class WeatherViewModel @Inject constructor(
    private val weatherRepository: WeatherRepository,
    private val deviceLocationReader: DeviceLocationReader,
    private val locationConsentRepository: LocationConsentRepository,
    private val mapCenterStore: MapCenterStore,
    private val requestGuard: WeatherRequestGuard,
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

    /** 화면 라벨: 날씨 값이 있고 오류가 없을 때만 기준을 보인다([displayedWeatherBasis]). */
    val locationBasis: StateFlow<WeatherLocationBasis?> = combine(_locationBasis, _weatherData, _error) { basis, data, error ->
        displayedWeatherBasis(basis, hasWeather = data != null, error = error)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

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

    /** 지금 화면 기준의 종류. 메인 스레드에서만 바꾼다. */
    private var basisKind: WeatherBasisKind? = null

    /** 기준의 종류가 바뀔 때마다 오른다. 이전 종류로 시작한 요청의 성공과 실패는 화면에 쓰지 않는다. */
    private var basisGeneration: Int = 0

    /**
     * 지금 화면 날씨가 실제로 받은 기준(좌표·출처). 타임머신 예보와 카드의 해 계산이 이 값만 쓴다(D-149).
     * 기준의 종류가 바뀌면(철회·권한 끔 포함) 비운다. 메인 스레드에서만 바꾸고, 보내기 직전 확인(IO 스레드)이 읽는다.
     */
    @Volatile private var screenWeatherBasis: ScreenWeatherBasis? = null

    init {
        // 초기 1회 로드만 init 에서. 자동 갱신은 화면이 START 될 때만 시작.
        refreshWeather(showRefreshMessage = false)
        // 날씨·일출/일몰 동의(P2)가 바뀌면 알림 기준이 바뀌고, 스위치가 꺼져 있으면 화면 기준도 바뀐다.
        viewModelScope.launchCatchingStorageErrors {
            locationConsentRepository.allowed(LocationPurpose.WEATHER_AND_SUN).drop(1).collect {
                weatherRepository.invalidateCache()
                fetchCurrentLocationAndWeather()
                notificationScheduleRestorer.refreshSunAlarms(reason = "weather_consent_changed")
            }
        }
        // 화면 기준 스위치(D-118)가 바뀌면 다시 정한다.
        viewModelScope.launchCatchingStorageErrors {
            RemoteFeatureFlags.p2ScreenMapBasisEnabled.drop(1).collect {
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
            // WeatherForecastView 는 카테고리 변경 시 기기 위치 기준으로 강제 갱신한다.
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
        viewModelScope.launchCatchingStorageErrors {
            fetchCurrentLocationAndWeather()
            // 내 위치 기준 알림은 권한이 생긴 지금 기기 위치로 다시 받는다.
            notificationScheduleRestorer.refreshSunAlarms(reason = "location_permission_granted", deviceOnly = true)
        }
    }

    private var mapMoveRefreshJob: Job? = null

    /**
     * 지도 카메라가 멈췄다(D-117). 화면 날씨·일출/일몰은 지도 위치 기준이므로 잠깐 기다린 뒤 그 중심으로 다시 받는다.
     * 같은 0.01° 격자 안이면 리포지토리가 최근 응답을 다시 쓴다.
     */
    fun onMapCenterSettled() {
        // 기기의 실제 위치 기준(스위치가 꺼진 P2 이용자)이면 지도를 옮겨도 바뀌지 않는다(위치를 다시 읽지 않는다).
        if (basisKind == WeatherBasisKind.DEVICE) return
        mapMoveRefreshJob?.cancel()
        mapMoveRefreshJob = viewModelScope.launchCatchingStorageErrors {
            delay(MapMoveWeatherRefreshDelayMs)
            fetchCurrentLocationAndWeather()
        }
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
            // 화면 응답은 지도 중심이라, 내 위치 기준 알림은 앱이 앞에 올 때 한 번 기기 위치로 따로 받는다.
            launchCatchingStorageErrors {
                notificationScheduleRestorer.refreshSunAlarms(reason = "foreground", deviceOnly = true)
            }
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

    /**
     * 지금 화면 날씨의 기준 위치(타임머신 카드의 해 계산에 쓴다, 기기 안에서만). 화면 날씨가 없거나 기준이 없으면 null
     * (카드의 해 칸은 '--:--'). 지도 카메라 중심으로 대신하지 않는다.
     */
    fun weatherBasisCoordinate(): Pair<Double, Double>? = screenWeatherBasis?.let { it.latitude to it.longitude }

    /**
     * 타임머신을 쓰는 동안 시간별 예보를 준비한다(D-59·D-84). 칸을 옮길 때마다 부르지 않는다
     * (타임머신에 들어갈 때와 날씨를 새로 받았을 때만).
     *
     * 기준은 화면 날씨와 같다(D-149): 화면 날씨가 실제로 받은 좌표·출처를 그대로 쓰고, 위치를 따로 읽지 않는다.
     * 그래서 화면 기준 스위치·동의·권한·지도 중심 규칙(3.6.7·3.6.8)을 그대로 따른다. 화면 날씨가 없으면 받지 않는다.
     * 보내기 직전에 화면 날씨와 같은 확인을 다시 하고, 기기 위치를 보낼 때는 이용 기록을 남긴다(남기지 못하면 보내지 않는다).
     */
    fun ensureTimeMachineWeather() {
        if (timeMachineJob?.isActive == true) return
        val basis = screenWeatherBasis ?: return
        if (!weatherRepository.needsTimeMachineWeather(basis.latitude, basis.longitude, System.currentTimeMillis())) return
        timeMachineJob = viewModelScope.launchCatchingStorageErrors {
            weatherRepository.fetchTimeMachineWeather(
                latitude = basis.latitude,
                longitude = basis.longitude,
                beforeSend = { screenWeatherBasis == basis && requestGuard.allows(basis.source) && recordTimeMachineUsage(basis) },
            )
        }
    }

    /**
     * 타임머신 예보 요청에 기기 위치가 담기면 날씨 목적 이용 기록을 남긴다(타임머신 예보는 날씨만 쓴다).
     * - 출처가 기기 위치면 늘 남긴다.
     * - '내 위치' 버튼으로 옮긴 중심이면 화면 날씨와 같이 기록할 수 있을 때만 남긴다([recordLocationButtonWeatherUsage]).
     */
    private suspend fun recordTimeMachineUsage(basis: ScreenWeatherBasis): Boolean {
        val needsRecord = when (basis.source) {
            WeatherRequestSource.DEVICE -> true
            WeatherRequestSource.MAP_CENTER -> basis.fromLocationButton && mapCenterStore.isLocationButtonCenterRecordable()
        }
        if (!needsRecord) return true
        return locationConsentRepository.recordUsage(
            LocationUsage(LocationUsagePurpose.WEATHER, LocationRecipient.WEATHERKIT_VIA_SERVER),
        )
    }

    /**
     * 화면 날씨·일출/일몰을 받는다(D-118).
     * - 날씨·일출/일몰 동의(P2)와 권한이 있고 화면 기준 스위치가 꺼져 있으면 기기의 실제 위치 기준이다.
     * - 그 밖에는(스위치가 켜졌거나 P2·권한이 없으면) 지도 화면 위치 기준이다(지금 화면 → 저장된 중심 → 광화문).
     * 설정을 읽지 못하면 쓸 위치가 없다. 동의와 권한이 있는데 위치를 잠깐 받지 못한 것은 '없음'이 아니다.
     */
    private suspend fun fetchCurrentLocationAndWeather(categoryOverride: DroneCategory? = null) {
        _isLoading.value = true
        _error.value = null

        if (!RemoteFeatureFlags.p2ScreenMapBasisEnabled.value && requestGuard.allows(WeatherRequestSource.DEVICE)) {
            // 일출·일몰 시각도 같은 날씨 응답(회사 서버 경유 WeatherKit)에서 온다.
            val result = try {
                deviceLocationReader.read(
                    LocationUsage(LocationUsagePurpose.WEATHER, LocationRecipient.WEATHERKIT_VIA_SERVER),
                    LocationUsage(LocationUsagePurpose.SUNRISE_SUNSET, LocationRecipient.WEATHERKIT_VIA_SERVER),
                )
            } catch (e: IOException) {
                // 동의를 읽지 못했다. 지도 중심은 이 프로세스에서 막고, 요청하지 않는다(예약은 지우지 않는다).
                mapCenterStore.blockForUnreadableSettings()
                applyBasisKind(WeatherBasisKind.UNKNOWN)
                failWeatherLocation(WeatherError.LocationUnavailable)
                return
            }
            when (resolveWeatherLocationSource(result)) {
                WeatherLocationSource.DEVICE -> {
                    applyBasisKind(WeatherBasisKind.DEVICE)
                    fetchWeatherForUserLocation((result as DeviceLocationResult.Available).location, categoryOverride)
                    return
                }
                WeatherLocationSource.UNAVAILABLE -> {
                    // 동의와 권한은 있지만 위치를 받지 못했다(E-1). 종류는 기기 위치 그대로이므로 값을 비우지 않는다.
                    applyBasisKind(WeatherBasisKind.DEVICE)
                    failWeatherLocation(WeatherError.DeviceLocationNotReceived)
                    return
                }
                // 확인한 뒤 철회·권한 회수가 겹쳤다. 지도 화면 위치로 받는다.
                WeatherLocationSource.MAP_CENTER -> Unit
            }
        }

        val basis = mapCenterStore.weatherBasis()
        if (basis == null) {
            applyBasisKind(WeatherBasisKind.NONE)
            failWeatherLocation(WeatherError.NoLocationForWeather)
        } else {
            applyBasisKind(WeatherBasisKind.MAP_CENTER)
            fetchWeatherForMapCenter(basis, categoryOverride)
        }
    }

    /** 기준의 종류가 바뀌면 이전 종류의 날씨·해 시각·최근 응답·CRI 평균을 비운다. */
    private fun applyBasisKind(kind: WeatherBasisKind) {
        if (basisKind == kind) return
        basisKind = kind
        basisGeneration += 1
        weatherRepository.resetScreenState()
        // 타임머신 예보와 해 기준도 이전 종류의 것을 쓰지 않는다(철회·권한 끔이면 기기 좌표가 남지 않게, J-10 ④)
        screenWeatherBasis = null
        weatherRepository.clearTimeMachineWeather()
        _weatherData.value = null
        _lastUpdateTime.value = null
        _locationBasis.value = null
        clearLocationAccuracy()
        // 알림도 새 응답을 기다리지 않고 정리한다(오프라인이면 이전 기준의 예약이 남지 않게).
        if (kind != WeatherBasisKind.UNKNOWN) {
            viewModelScope.launchCatchingStorageErrors {
                notificationScheduleRestorer.reconcileSunAlarms()
            }
        }
    }

    private suspend fun fetchWeatherForUserLocation(location: DeviceLocation, categoryOverride: DroneCategory? = null) {
        _locationBasis.value = WeatherLocationBasis.DEVICE
        updateLocationAccuracy(location)
        fetchWeatherInternal(
            latitude = location.latitude,
            longitude = location.longitude,
            category = categoryOverride ?: selectedCategory.value,
            source = WeatherRequestSource.DEVICE,
        )
    }

    private suspend fun fetchWeatherForMapCenter(basis: MapWeatherBasis, categoryOverride: DroneCategory? = null) {
        _locationBasis.value = WeatherLocationBasis.MAP_CENTER
        clearLocationAccuracy()
        fetchWeatherInternal(
            latitude = basis.center.latitude,
            longitude = basis.center.longitude,
            category = categoryOverride ?: selectedCategory.value,
            source = WeatherRequestSource.MAP_CENTER,
            fromLocationButton = basis.fromLocationButton,
            recordBeforeSend = if (basis.fromLocationButton) ::recordLocationButtonWeatherUsage else null,
        )
    }

    /**
     * '내 위치' 버튼으로 옮긴 중심(기기 위치)으로 날씨를 받기 직전에 P2 목적(날씨·일출/일몰) 이용 기록을 남긴다
     * (regulatory 추가 답변 3, 1-1). 기록하지 못하면 보내지 않는다.
     * 권한을 끄거나 철회한 뒤 화면에 남은 그 자리는 기록 없이 받는다(J-9 3-2·3-4: 그 자리 날씨는 막지 않고, 새 기록은 남기지 않는다).
     */
    private suspend fun recordLocationButtonWeatherUsage(): Boolean {
        if (!mapCenterStore.isLocationButtonCenterRecordable()) return true
        return listOf(
            LocationUsage(LocationUsagePurpose.WEATHER, LocationRecipient.WEATHERKIT_VIA_SERVER),
            LocationUsage(LocationUsagePurpose.SUNRISE_SUNSET, LocationRecipient.WEATHERKIT_VIA_SERVER),
        ).map { locationConsentRepository.recordUsage(it) }.all { it }
    }

    private fun updateLocationAccuracy(location: DeviceLocation) {
        val state = resolveWeatherLocationAccuracy(location.accuracyMeters)
        _locationAccuracyMeters.value = state.accuracyMeters
        _isUsingGps.value = state.isUsingGps
    }

    private fun failWeatherLocation(error: WeatherError) {
        _error.value = error
        clearLocationAccuracy()
        _isLoading.value = false
    }

    private fun clearLocationAccuracy() {
        _locationAccuracyMeters.value = null
        _isUsingGps.value = false
    }

    /**
     * 날씨 API 호출.
     * 일출·일몰 알림은 이용자가 옮겨 저장한 새 중심으로 받은 응답이고 알림 기준도 지도 중심일 때만 다시 예약한다.
     * 내 위치 기준 알림은 [NotificationScheduleRestorer.refreshSunAlarms] 가 따로 받는다.
     */
    private suspend fun fetchWeatherInternal(
        latitude: Double,
        longitude: Double,
        category: DroneCategory,
        source: WeatherRequestSource,
        fromLocationButton: Boolean = false,
        recordBeforeSend: (suspend () -> Boolean)? = null,
    ) {
        val generation = basisGeneration
        val alarmEpoch = notificationScheduleRestorer.currentSunAlarmEpoch
        val result = weatherRepository.fetchWeather(
            latitude = latitude,
            longitude = longitude,
            category = category,
            source = source,
            beforeSend = { requestGuard.allows(source) && (recordBeforeSend?.invoke() ?: true) },
        )
        // 요청하는 동안 기준의 종류가 바뀌었으면 성공·실패 모두 버린다(로딩 표시는 새 요청이 끝낸다).
        if (generation != basisGeneration) return
        result
            .onSuccess { data ->
                _weatherData.value = data
                _error.value = null
                screenWeatherBasis = ScreenWeatherBasis(latitude, longitude, source, fromLocationButton)
                // 중계 서버가 Apple 응답을 받은 시각. 만료 캐시(stale)를 받으면 그 시각이 그대로 보인다.
                _lastUpdateTime.value = data.fetchedAtMillis ?: System.currentTimeMillis()
                // 내 위치 기준 알림은 화면 응답으로 예약하지 않는다(알림 복구 담당이 따로 받는다).
                if (source == WeatherRequestSource.MAP_CENTER) runCatching {
                    notificationScheduleRestorer.rescheduleSunAlarmsForWeatherData(
                        weatherData = data,
                        source = source,
                        latitude = latitude,
                        longitude = longitude,
                        epoch = alarmEpoch,
                    )
                }
            }
            .onFailure { cause ->
                // 보내기 직전 확인에서 막혔으면 기준이 바뀐 것이다. 다음 확인에서 화면을 정리한다.
                if (cause !is WeatherRequestBlockedException) {
                    _error.value = resolveWeatherLoadError(cause)
                }
            }
        _isLoading.value = false
    }
}

/** 화면 날씨가 실제로 받은 기준. 타임머신 예보가 같은 기준을 쓴다(D-149). */
internal data class ScreenWeatherBasis(
    val latitude: Double,
    val longitude: Double,
    val source: WeatherRequestSource,
    /** '내 위치' 버튼으로 옮긴 지도 중심인지(그 자리는 기기 위치다). */
    val fromLocationButton: Boolean,
)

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

    /** 날씨를 받을 위치가 없음(C-3): 동의 기록·설정을 읽지 못해 기기 위치도 지도 위치도 쓸 수 없다. 기준 라벨은 숨긴다. */
    data object NoLocationForWeather : WeatherError(R.string.weather_error_no_location_for_weather)

    /** P2 동의와 권한이 있는데 기기의 실제 위치를 받지 못함(E-1, 약 10초 기다린 뒤). 스위치 후에는 쓰이지 않는다. */
    data object DeviceLocationNotReceived : WeatherError(R.string.weather_error_device_location_not_received)

    /** 중계 서버 상한 초과 등으로 줄 수 있는 날씨가 없음 (`unavailable`) */
    data object ServiceUnavailable : WeatherError(R.string.weather_error_service_unavailable)

    /** App Check 검증 실패 (`permission-denied`) — 비공식 빌드나 오래된 앱 */
    data object AppVerification : WeatherError(R.string.weather_error_app_verification)

    /**
     * 날씨 조회 실패(E-2): 지금 기준의 조회가 실패했고 더 구체적인 원인을 확인하지 못했다(네트워크 오류 등).
     * 예외 메시지는 화면에 붙이지 않는다. 이전 기준의 늦은 실패는 [WeatherViewModel] 이 버린다.
     */
    data object LoadFailed : WeatherError(R.string.weather_error_load_failed)
}

internal fun resolveWeatherLoadError(cause: Throwable): WeatherError = when (
    (cause as? WeatherServiceException)?.failure
) {
    WeatherServiceFailure.UNAVAILABLE -> WeatherError.ServiceUnavailable
    WeatherServiceFailure.APP_VERIFICATION -> WeatherError.AppVerification
    else -> WeatherError.LoadFailed
}
