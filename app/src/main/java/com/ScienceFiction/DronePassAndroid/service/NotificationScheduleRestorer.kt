package com.ScienceFiction.DronePassAndroid.service

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import com.ScienceFiction.DronePassAndroid.core.data.anySunAlarmEnabled
import com.ScienceFiction.DronePassAndroid.core.data.removeSunAlarmLocationIfAlarmsOff
import com.ScienceFiction.DronePassAndroid.core.data.saveSunAlarmLocationIfAllowed
import com.ScienceFiction.DronePassAndroid.core.data.repository.ShapeRepository
import com.ScienceFiction.DronePassAndroid.core.data.repository.WeatherRepository
import com.ScienceFiction.DronePassAndroid.core.data.repository.WeatherRequestUse
import com.ScienceFiction.DronePassAndroid.core.data.storedEndDateAlarmEnabled
import com.ScienceFiction.DronePassAndroid.core.data.storedSunAlarmLocation
import com.ScienceFiction.DronePassAndroid.core.data.storedSunriseAlarmEnabled
import com.ScienceFiction.DronePassAndroid.core.data.storedSunsetAlarmEnabled
import com.ScienceFiction.DronePassAndroid.core.legal.LOCATION_TERMS_VERSION
import com.ScienceFiction.DronePassAndroid.core.location.DeviceLocationReader
import com.ScienceFiction.DronePassAndroid.core.location.DeviceLocationResult
import com.ScienceFiction.DronePassAndroid.core.location.LocationConsentRepository
import com.ScienceFiction.DronePassAndroid.core.location.LocationPurpose
import com.ScienceFiction.DronePassAndroid.core.location.LocationRecipient
import com.ScienceFiction.DronePassAndroid.core.location.LocationUsage
import com.ScienceFiction.DronePassAndroid.core.location.LocationUsagePurpose
import com.ScienceFiction.DronePassAndroid.core.location.MapCenterStore
import com.ScienceFiction.DronePassAndroid.core.location.WeatherRequestGuard
import com.ScienceFiction.DronePassAndroid.core.location.WeatherRequestSource
import com.ScienceFiction.DronePassAndroid.core.location.hasLocationPermission
import com.ScienceFiction.DronePassAndroid.core.location.isLocationPurposeAllowed
import com.ScienceFiction.DronePassAndroid.core.location.storedLocationConsent
import com.ScienceFiction.DronePassAndroid.domain.model.Coordinate
import com.ScienceFiction.DronePassAndroid.domain.model.WeatherData
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/** 지금 일출·일몰 알림에 쓸 수 있는 기준. */
internal sealed interface SunAlarmBasisResolution {
    /** 동의를 읽어 정했다. [basis] 가 null 이면 쓸 기준이 없다. */
    data class Known(val basis: SunAlarmBasis?) : SunAlarmBasisResolution

    /** 동의를 읽지 못했다. 예약을 지우지도, 새로 만들지도 않는다. */
    data object Unknown : SunAlarmBasisResolution
}

/**
 * 저장된 시각의 종류와 지금 기준을 비교해 일출·일몰 예약을 어떻게 할지 정한다.
 * - 같으면 그대로 둔다.
 * - 3.6.6에서 올라와 종류가 없고 지금 기준이 내 위치면, OS 예약은 새 시각을 받을 때까지 두고 종류가 없는
 *   시각만 지운다(안 A).
 * - 그 밖에는 일출·일몰 예약을 취소하고 저장된 시각을 지운다.
 */
internal enum class SunAlarmReconcileAction { KEEP, CLEAR_LEGACY_TIMES, CANCEL_AND_CLEAR }

/**
 * 일출·일몰 알림의 기준. 내 위치는 P2 동의와 OS 권한이 모두 있을 때만이다. 권한이 꺼진 동안(일시 중지)은 기기 위치를
 * 읽거나 알림용으로 남긴 위치를 쓰지 않으므로 이용 기록도 새로 남지 않는다(regulatory J-9 3-4).
 */
internal fun sunAlarmBasisFor(
    weatherAllowed: Boolean,
    permissionGranted: Boolean,
    mapCenterAvailable: Boolean,
): SunAlarmBasis? = when {
    weatherAllowed && permissionGranted -> SunAlarmBasis.DEVICE
    mapCenterAvailable -> SunAlarmBasis.MAP_CENTER
    else -> null
}

internal fun resolveSunAlarmReconcileAction(stored: SunAlarmBasis?, current: SunAlarmBasis?): SunAlarmReconcileAction =
    when {
        stored == current && stored != null -> SunAlarmReconcileAction.KEEP
        stored == null && current == SunAlarmBasis.DEVICE -> SunAlarmReconcileAction.CLEAR_LEGACY_TIMES
        else -> SunAlarmReconcileAction.CANCEL_AND_CLEAR
    }

/**
 * iOS SettingManager.restoreNotificationSchedules 와 같은 앱 시작/부팅 알림 복구 담당.
 *
 * 일출·일몰 예약은 모두 여기서 한 잠금으로 처리한다. 잠금 안에서는 네트워크나 저장(`edit`)을 기다리지 않고,
 * 예약하기 직전에 지금 알림 설정·기준·정리 번호를 다시 확인한다.
 */
@Singleton
class NotificationScheduleRestorer @Inject constructor(
    private val dataStore: DataStore<Preferences>,
    private val notificationScheduler: NotificationScheduler,
    private val weatherRepository: WeatherRepository,
    private val shapeRepository: ShapeRepository,
    private val locationConsentRepository: LocationConsentRepository,
    private val mapCenterStore: MapCenterStore,
    private val requestGuard: WeatherRequestGuard,
    private val deviceLocationReader: DeviceLocationReader,
    @ApplicationContext private val appContext: Context,
) {
    companion object {
        private const val TAG = "NotificationScheduleRestorer"

        /** 알람 브로드캐스트 안에서도 끝나도록(제한 약 60초) 날씨 조회를 끊는다. 끊기면 저장된 시각으로 예약한다. */
        private const val SUN_WEATHER_FETCH_TIMEOUT_MS = 25_000L
    }

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val sunAlarmMutex = Mutex()

    /** 알려진 기준이 바뀌어 예약을 정리할 때마다 오른다. 그 전에 시작한 요청의 응답으로는 예약하지 않는다. */
    @Volatile private var sunAlarmEpoch: Int = 0

    /** 날씨 요청을 시작할 때 읽어 두고 [rescheduleSunAlarmsForWeatherData] 에 넘긴다. */
    val currentSunAlarmEpoch: Int
        get() = sunAlarmEpoch

    fun rescheduleEnabledAlarmsAsync(reason: String) {
        scope.launch {
            runCatching { rescheduleEnabledAlarms(reason) }
                .onFailure { Log.e(TAG, "알림 재예약 실패: reason=$reason", it) }
        }
    }

    suspend fun rescheduleEnabledAlarms(reason: String) {
        val preferences = dataStore.data.first()
        val sunriseEnabled = storedSunriseAlarmEnabled(preferences)
        val sunsetEnabled = storedSunsetAlarmEnabled(preferences)
        val endDateEnabled = storedEndDateAlarmEnabled(preferences)

        Log.d(
            TAG,
            "알림 설정 복구: reason=$reason, sunrise=$sunriseEnabled, sunset=$sunsetEnabled, endDate=$endDateEnabled",
        )

        // 일출·일몰 알림이 모두 꺼져 있으면 알림용으로 남긴 기기 위치를 지운다.
        runCatching { dataStore.removeSunAlarmLocationIfAlarmsOff() }
            .onFailure { Log.w(TAG, "알림용 위치 정리 실패", it) }

        // 알림이 꺼져 있어도 기준이 바뀌었으면 예약과 저장된 시각을 정리한다.
        rescheduleSunAlarms(reason)

        if (endDateEnabled) {
            rescheduleEndDateAlarms()
        }
    }

    /**
     * 그날 마지막 일출·일몰 알림(10분 전)을 보여 준 뒤 다음 이벤트를 예약한다. 앱을 열지 않아도 매일 이어진다.
     * 알림 리시버가 goAsync 안에서 부른다.
     */
    suspend fun rescheduleSunAlarmsAfterDelivery(reason: String) {
        Log.d(TAG, "알림 표시 후 일출·일몰 재예약: reason=$reason")
        rescheduleSunAlarms(reason)
    }

    /**
     * 화면에서 받은 날씨로 켜진 일출·일몰 알림을 다시 예약한다. 하나라도 예약했으면 true.
     * 지도 중심 응답은 이용자가 옮겨 저장한 새 중심([latitude], [longitude] 가 같을 때)으로 받은 것만 쓴다.
     */
    suspend fun rescheduleSunAlarmsForWeatherData(
        weatherData: WeatherData,
        source: WeatherRequestSource,
        latitude: Double,
        longitude: Double,
        epoch: Int,
    ): Boolean {
        val basis = source.toSunAlarmBasis()
        val mapCenter = if (basis == SunAlarmBasis.MAP_CENTER) Coordinate(latitude, longitude) else null
        return scheduleSunAlarms(basis, weatherData, epoch, mapCenter)
    }

    /**
     * 지금 기준으로 일출·일몰 알림을 정리하고, 켜진 알림을 다시 예약한다.
     *
     * @param freshDeviceLocation 알림을 켤 때처럼 기기 위치를 새로 읽을 때 쓴다. 없으면 알림용으로 남긴 위치를 쓴다.
     *   새로 읽지 못하면(null) 예약하지 않는다.
     */
    suspend fun rescheduleSunAlarms(
        reason: String,
        freshDeviceLocation: (suspend () -> Pair<Double, Double>?)? = null,
    ) {
        val basis = (reconcileSunAlarms() as? SunAlarmBasisResolution.Known)?.basis ?: return
        val preferences = dataStore.data.first()
        if (!anySunAlarmEnabled(preferences)) return
        val epoch = sunAlarmEpoch

        var mapCenter: Coordinate? = null
        val coordinate: Pair<Double, Double>? = when (basis) {
            SunAlarmBasis.DEVICE -> if (freshDeviceLocation != null) {
                freshDeviceLocation() ?: return
            } else {
                // 캐시한 위치로 날씨(일출·일몰 시각)를 받는다. 기록하지 못하면 그 위치를 쓰지 않는다.
                storedSunAlarmLocation(preferences)?.takeIf {
                    locationConsentRepository.recordUsage(
                        LocationUsage(LocationUsagePurpose.SUNRISE_ALERT, LocationRecipient.WEATHERKIT_VIA_SERVER),
                    )
                } ?: run {
                    Log.w(TAG, "저장된 위치가 없어 저장된 일출·일몰 시각으로 예약합니다: reason=$reason")
                    null
                }
            }
            SunAlarmBasis.MAP_CENTER -> mapCenterStore.alarmBasisCenter()?.let {
                mapCenter = it
                it.latitude to it.longitude
            } ?: return
        }

        // 받지 못하면 null 로 넘긴다. 같은 종류로 저장된 시각이 있으면 그 시각으로 예약한다.
        val source = basis.toRequestSource()
        val weatherData = coordinate?.let { (lat, lon) ->
            withTimeoutOrNull(SUN_WEATHER_FETCH_TIMEOUT_MS) {
                weatherRepository.fetchWeather(
                    latitude = lat,
                    longitude = lon,
                    source = source,
                    use = WeatherRequestUse.ALARM,
                    beforeSend = { requestGuard.allows(source) },
                ).getOrNull()
            }
        }
        scheduleSunAlarms(basis, weatherData, epoch, mapCenter)
    }

    /**
     * 일출·일몰 알림을 새로 받아 예약한다. 기준이 내 위치면 기기 위치를 새로 읽어 쓴다.
     *
     * 3.6.8(D-117): 화면 날씨는 늘 지도 중심이라 화면 응답으로는 내 위치 기준 알림을 다시 예약하지 않는다.
     * 그래서 앱이 앞에 올 때·동의나 권한이 바뀔 때·알림을 켤 때 이 함수로 따로 받는다.
     *
     * @param deviceOnly true 면 기준이 내 위치일 때만 한다(지도 위치 기준은 화면 응답이 예약한다).
     */
    suspend fun refreshSunAlarms(reason: String, deviceOnly: Boolean = false) {
        if (deviceOnly) {
            val basis = (reconcileSunAlarms() as? SunAlarmBasisResolution.Known)?.basis
            if (basis != SunAlarmBasis.DEVICE) return
        }
        rescheduleSunAlarms(reason, freshDeviceLocation = ::readFreshSunAlarmDeviceLocation)
    }

    /**
     * 알림용 기기 위치를 새로 읽는다. 날씨·일출/일몰 동의(P2)와 권한으로 읽지 못하면 null(예약을 건너뛴다).
     * 읽으면 알림용 위치 캐시(0.01°)를 갱신한다. 같은 편집에서 동의와 켜진 알림을 다시 확인한다.
     */
    private suspend fun readFreshSunAlarmDeviceLocation(): Pair<Double, Double>? {
        // 읽기 전의 동의 시각. 읽는 사이 철회했거나 철회한 뒤 다시 동의했으면 이 위치를 쓰지 않는다(D-100).
        val consentAt = locationConsentRepository.agreedAtNow(LocationPurpose.WEATHER_AND_SUN) ?: return null
        // 이 위치로 날씨(일출·일몰 시각)를 받으므로 제공받는 자는 회사 서버 경유 WeatherKit 이다.
        val result = deviceLocationReader.read(
            LocationUsage(LocationUsagePurpose.SUNRISE_ALERT, LocationRecipient.WEATHERKIT_VIA_SERVER),
        )
        val location = (result as? DeviceLocationResult.Available)?.location ?: run {
            Log.w(TAG, "위치 조회 실패, 일출/일몰 알림 예약 건너뜀: $result")
            return null
        }
        if (locationConsentRepository.agreedAtNow(LocationPurpose.WEATHER_AND_SUN) != consentAt) return null
        runCatching { dataStore.saveSunAlarmLocationIfAllowed(location.latitude, location.longitude, consentAt) }
            .onFailure { Log.w(TAG, "위치 캐시 갱신 실패", it) }
        return location.latitude to location.longitude
    }

    /** 일출 알림을 끈다(설정을 저장한 뒤 부른다). */
    suspend fun cancelSunriseAlarms() {
        sunAlarmMutex.withLock { notificationScheduler.cancelSunriseAlarms() }
    }

    /** 일몰 알림을 끈다(설정을 저장한 뒤 부른다). */
    suspend fun cancelSunsetAlarms() {
        sunAlarmMutex.withLock { notificationScheduler.cancelSunsetAlarms() }
    }

    /** [reconcileSunAlarms] 를 화면과 관계없이 끝까지 실행한다(철회 직후 등). */
    fun reconcileSunAlarmsAsync() {
        scope.launch {
            runCatching { reconcileSunAlarms() }
                .onFailure { Log.e(TAG, "일출·일몰 예약 정리 실패", it) }
        }
    }

    /** 저장된 시각의 종류와 지금 기준이 다르면 일출·일몰 예약과 시각을 정리한다. */
    internal suspend fun reconcileSunAlarms(): SunAlarmBasisResolution = sunAlarmMutex.withLock {
        resolveSunAlarmBasis().also(::reconcileLocked)
    }

    private suspend fun scheduleSunAlarms(
        basis: SunAlarmBasis,
        weatherData: WeatherData?,
        epoch: Int,
        mapCenter: Coordinate?,
    ): Boolean = sunAlarmMutex.withLock {
        val resolution = resolveSunAlarmBasis()
        reconcileLocked(resolution)
        if (resolution !is SunAlarmBasisResolution.Known || resolution.basis != basis) return@withLock false
        if (epoch != sunAlarmEpoch) return@withLock false
        if (basis == SunAlarmBasis.MAP_CENTER &&
            (mapCenter == null || mapCenterStore.alarmBasisCenter() != mapCenter)
        ) {
            return@withLock false
        }
        val preferences = try {
            dataStore.data.first()
        } catch (e: IOException) {
            return@withLock false
        }
        val sunriseEnabled = storedSunriseAlarmEnabled(preferences)
        val sunsetEnabled = storedSunsetAlarmEnabled(preferences)
        if (sunriseEnabled) {
            notificationScheduler.scheduleSunriseAlarms(
                sunriseTimeStrings = weatherData?.sunriseTimes,
                utcOffsetSeconds = weatherData?.utcOffsetSeconds,
                basis = basis,
            )
        }
        if (sunsetEnabled) {
            notificationScheduler.scheduleSunsetAlarms(
                sunsetTimeStrings = weatherData?.sunsetTimes,
                utcOffsetSeconds = weatherData?.utcOffsetSeconds,
                basis = basis,
            )
        }
        sunriseEnabled || sunsetEnabled
    }

    /** 잠금 안에서만 부른다. */
    private fun reconcileLocked(resolution: SunAlarmBasisResolution) {
        val current = (resolution as? SunAlarmBasisResolution.Known ?: return).basis
        val stored = notificationScheduler.storedSunAlarmBasis()
        when (resolveSunAlarmReconcileAction(stored, current)) {
            SunAlarmReconcileAction.KEEP -> Unit
            SunAlarmReconcileAction.CLEAR_LEGACY_TIMES -> {
                if (notificationScheduler.hasSunAlarmCache()) notificationScheduler.clearSunAlarmCache()
            }
            SunAlarmReconcileAction.CANCEL_AND_CLEAR -> {
                notificationScheduler.cancelSunriseAlarms()
                notificationScheduler.cancelSunsetAlarms()
                if (notificationScheduler.hasSunAlarmCache()) notificationScheduler.clearSunAlarmCache()
                // 알려진 기준이 바뀐 경우만 올린다. 종류가 없던 예약을 정리할 때 올리면 첫 새 예약까지 버려진다.
                if (stored != null) sunAlarmEpoch += 1
                Log.d(TAG, "일출·일몰 기준이 바뀌어 예약을 정리했습니다: stored=$stored, current=$current")
            }
        }
    }

    /**
     * 날씨·일출/일몰 동의(P2)와 OS 권한이 있으면 내 위치, 아니고 이용자가 옮겨 저장한 지도 중심이 쓸 수 있으면
     * 지도 중심, 둘 다 아니면 없음. 위치를 아직 받지 못한 것은 '없음'이 아니다.
     */
    private suspend fun resolveSunAlarmBasis(): SunAlarmBasisResolution {
        val preferences = try {
            dataStore.data.first()
        } catch (e: IOException) {
            mapCenterStore.blockForUnreadableSettings()
            return SunAlarmBasisResolution.Unknown
        }
        val weatherAllowed = isLocationPurposeAllowed(
            storedLocationConsent(preferences),
            LocationPurpose.WEATHER_AND_SUN,
            LOCATION_TERMS_VERSION,
        )
        val permissionGranted = hasLocationPermission(appContext)
        val mapCenterAvailable = if (weatherAllowed && permissionGranted) {
            false
        } else {
            mapCenterStore.alarmBasisCenter() != null
        }
        return SunAlarmBasisResolution.Known(sunAlarmBasisFor(weatherAllowed, permissionGranted, mapCenterAvailable))
    }

    private suspend fun rescheduleEndDateAlarms() {
        val plan = buildEndDateAlarmReconcilePlan(shapeRepository.getAllShapes().first())
        notificationScheduler.cancelKnownEndDateAlarms(plan.cancelShapeIds)
        plan.shapesToSchedule.forEach { shape ->
            val flightEndDate = shape.flightEndDate ?: return@forEach
            notificationScheduler.scheduleEndDateAlarm(
                shapeId = shape.id,
                flightEndDate = flightEndDate,
                shapeTitle = shape.title,
            )
        }
    }
}

private fun WeatherRequestSource.toSunAlarmBasis(): SunAlarmBasis = when (this) {
    WeatherRequestSource.DEVICE -> SunAlarmBasis.DEVICE
    WeatherRequestSource.MAP_CENTER -> SunAlarmBasis.MAP_CENTER
}

private fun SunAlarmBasis.toRequestSource(): WeatherRequestSource = when (this) {
    SunAlarmBasis.DEVICE -> WeatherRequestSource.DEVICE
    SunAlarmBasis.MAP_CENTER -> WeatherRequestSource.MAP_CENTER
}
