package com.ScienceFiction.DronePassAndroid.core.location

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import com.ScienceFiction.DronePassAndroid.core.legal.LOCATION_TERMS_VERSION
import com.ScienceFiction.DronePassAndroid.domain.model.Coordinate
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

/**
 * 앱이 정한 첫 지도 위치(광화문). 지도를 만들 때의 위치([com.ScienceFiction.DronePassAndroid.feature.map.MapDefaultSeoulLatitude])와
 * 같은 값이다. 이용자가 고른 곳이 아니므로 새 키에 저장하거나 일출·일몰 알림에 쓰지 않는다.
 */
internal val MapFallbackCenter = Coordinate(latitude = 37.575563, longitude = 126.976793)

/** 앱이 정한 시작 위치로 보는 범위(약 1m). 손으로 조금이라도 옮긴 중심은 넘는다. */
private const val APP_START_CENTER_TOLERANCE_DEGREES = 0.00001

/** 카메라가 앱이 정한 시작 위치에 그대로 있는지. */
internal fun isAppStartCenter(center: Coordinate): Boolean =
    abs(center.latitude - MapFallbackCenter.latitude) < APP_START_CENTER_TOLERANCE_DEGREES &&
        abs(center.longitude - MapFallbackCenter.longitude) < APP_START_CENTER_TOLERANCE_DEGREES

/** 새 키에 저장된 지도 중심. 3.6.6 이전 키는 출처를 알 수 없어 읽지 않는다. */
internal fun storedMapCenter(preferences: Preferences): Coordinate? {
    val latitude = preferences[LocationConsentKeys.MAP_CENTER_LATITUDE] ?: return null
    val longitude = preferences[LocationConsentKeys.MAP_CENTER_LONGITUDE] ?: return null
    if (!latitude.isFinite() || !longitude.isFinite()) return null
    return Coordinate(latitude, longitude)
}

/** '내 위치' 버튼으로 옮긴 중심(손·도형 중심과 따로 저장한다). */
internal fun storedLocationButtonCenter(preferences: Preferences): Coordinate? {
    val latitude = preferences[LocationConsentKeys.BUTTON_MAP_CENTER_LATITUDE] ?: return null
    val longitude = preferences[LocationConsentKeys.BUTTON_MAP_CENTER_LONGITUDE] ?: return null
    if (!latitude.isFinite() || !longitude.isFinite()) return null
    return Coordinate(latitude, longitude)
}

internal fun MutablePreferences.removeLocationButtonCenter() {
    remove(LocationConsentKeys.BUTTON_MAP_CENTER_LATITUDE)
    remove(LocationConsentKeys.BUTTON_MAP_CENTER_LONGITUDE)
}

/** 지도 중심이 정해진 방법. 버튼 출처는 기기 위치에서 왔으므로 따로 표시해 저장한다. */
enum class MapCenterOrigin {
    /** 손으로 옮기거나 도형으로 옮긴 중심 */
    USER,

    /** '내 위치' 버튼으로 옮긴 중심(기기 위치) */
    LOCATION_BUTTON,
}

/** 화면 날씨의 지도 위치 기준과 그 출처. */
data class MapWeatherBasis(val center: Coordinate, val fromLocationButton: Boolean)

/** 알림 기준으로 쓸 저장된 지도 위치의 상태. */
enum class SavedAlarmCenter { SAVED, NONE, UNREADABLE }

/** '내 위치' 버튼을 보일 대상. */
enum class LocationButtonVisibility {
    /** P1 동의와 권한이 있을 때 보인다(D-115 나안). */
    CURRENT_LOCATION_CONSENT,

    /** P1·P2 동의와 권한이 모두 있을 때만 보인다(가1안). */
    WEATHER_CONSENT_ONLY,
}

/**
 * '내 위치' 버튼과 버튼으로 옮긴 중심의 정책. 설정값으로 바꿀 수 있게 둔다.
 * D-118(대표 승인 12/6)로 가1안을 쓴다: 버튼은 P1·P2 동의와 권한이 모두 있을 때만 보이고, 버튼 출처 중심도 그때만 쓴다.
 *
 * 버튼 출처 값(J-9 추가 답변 3-4): 설정에서 P1·P2를 철회하면 지운다([LocationConsentRepository.withdraw]).
 * OS 권한만 끄면(일시 중지) 지우지 않고, 꺼진 동안 날씨·일출/일몰·알림 기준과 앱을 열 때의 시작 위치로 쓰지 않는다.
 *
 * @property buttonCenterNeedsWeatherConsent true(가1안)면 버튼으로 옮긴 중심은 P1·P2 동의와 권한이 모두 있을 때만 쓴다.
 */
@Singleton
class LocationButtonPolicy(
    val visibility: LocationButtonVisibility,
    val buttonCenterNeedsWeatherConsent: Boolean,
) {
    /** D-118 가1안: P1·P2 동의와 권한이 모두 있을 때만 버튼이 보이고, 버튼 출처 중심도 그때만 쓴다. */
    @Inject constructor() : this(LocationButtonVisibility.WEATHER_CONSENT_ONLY, buttonCenterNeedsWeatherConsent = true)
}

/** OS 위치 권한. 시험에서는 고정값으로 바꾼다. */
@Singleton
class LocationPermissionStatus(private val check: () -> Boolean) {
    @Inject constructor(@ApplicationContext context: Context) : this({ hasLocationPermission(context) })

    fun isGranted(): Boolean = check()
}

/**
 * 이번 프로세스에서 설정(동의·저장된 중심)을 읽지 못한 적이 있는지. 한 번 막으면 프로세스가 끝날 때까지 풀지 않는다.
 *
 * 3.6.8(D-115)부터 앱은 카메라를 스스로 기기 위치로 옮기지 않으므로, 현재 위치 표시(P1) 동의로는 막지 않는다.
 * 읽지 못한 경우만 막아, 무엇이 기준인지 모르는 채로 날씨·알림을 보내지 않게 한다.
 */
@Singleton
class MapCenterBlock @Inject constructor() {
    private val blocked = AtomicBoolean(false)

    val isBlocked: Boolean
        get() = blocked.get()

    fun block() {
        blocked.set(true)
    }
}

/**
 * 날씨·일출/일몰 동의(P2)와 권한이 없을 때 그 기준이 되는, 이용자가 정한 지도 중심.
 *
 * 3.6.8(D-115): 앱은 카메라를 스스로 기기 위치로 옮기지 않는다(앱을 열 때·동의나 권한을 받은 직후 이동 없음).
 * 그래서 지도 중심은 늘 이용자가 옮긴 곳이다. 손으로 옮긴 경우, 도형으로 옮긴 경우, '내 위치' 버튼을 눌러 옮긴 경우를
 * 모두 기준으로 쓴다(P1 동의와 관계없음). 버튼으로 옮긴 중심은 출처를 표시해 손·도형 중심과 따로 저장한다.
 * [LocationButtonPolicy.buttonCenterNeedsWeatherConsent] 면 P2 동의와 권한이 없을 때 버튼 중심을 쓰지 않고 지운다.
 */
@Singleton
class MapCenterStore @Inject constructor(
    private val dataStore: DataStore<Preferences>,
    private val block: MapCenterBlock,
    private val permission: LocationPermissionStatus = LocationPermissionStatus { false },
    private val policy: LocationButtonPolicy = LocationButtonPolicy(),
) {
    @Volatile private var liveCenter: Coordinate? = null
    @Volatile private var liveOrigin: MapCenterOrigin = MapCenterOrigin.USER

    val isBlocked: Boolean
        get() = block.isBlocked

    /** 설정을 읽지 못했을 때 부른다. 이번 프로세스에서는 지도 중심을 저장하거나 쓰지 않는다. */
    fun blockForUnreadableSettings() {
        block.block()
        liveCenter = null
    }

    /** 지금 지도 중심을 쓸 수 있으면 그때 읽은 설정을 돌려준다. 막혔거나 읽지 못하면 null. */
    private suspend fun usablePreferences(): Preferences? {
        if (block.isBlocked) return null
        val preferences = try {
            dataStore.data.first()
        } catch (e: IOException) {
            blockForUnreadableSettings()
            return null
        }
        return preferences.takeUnless { block.isBlocked }
    }

    /**
     * 저장된 버튼 출처 중심을 기준으로 써도 되는지. OS 권한이 꺼진 동안(일시 중지)은 쓰지 않는다(지우지는 않는다).
     * 가1안이면 P1·P2 동의도 있어야 한다.
     */
    private fun isLocationButtonCenterUsable(preferences: Preferences): Boolean {
        if (!permission.isGranted()) return false
        if (!policy.buttonCenterNeedsWeatherConsent) return true
        val consent = storedLocationConsent(preferences)
        return isLocationPurposeAllowed(consent, LocationPurpose.CURRENT_LOCATION, LOCATION_TERMS_VERSION) &&
            isLocationPurposeAllowed(consent, LocationPurpose.WEATHER_AND_SUN, LOCATION_TERMS_VERSION)
    }

    /** 저장된 기준 중심: 쓸 수 있는 버튼 출처 중심이 있으면 그것, 아니면 손·도형 중심. */
    private fun storedBasisCenter(preferences: Preferences): Coordinate? =
        storedLocationButtonCenter(preferences)?.takeIf { isLocationButtonCenterUsable(preferences) }
            ?: storedMapCenter(preferences)

    /** 날씨 요청을 보내기 직전에 지도 중심을 써도 되는지. */
    suspend fun isUsable(): Boolean = usablePreferences() != null

    /**
     * 지도 카메라가 멈출 때 호출한다.
     * [movedFromAppStart] 가 false 면(앱이 정한 시작 위치에서 이용자가 아직 옮기지 않았으면) 화면에만 쓰고 저장하지 않는다.
     */
    suspend fun onMapCenterChanged(
        center: Coordinate,
        movedFromAppStart: Boolean = true,
        origin: MapCenterOrigin = MapCenterOrigin.USER,
    ) {
        val current = usablePreferences() ?: return
        // 지금 화면의 중심은 출처와 관계없이 화면 날씨에 쓴다(권한을 꺼도 카메라와 그 자리 날씨는 그대로, J-9 3-2).
        liveCenter = center
        liveOrigin = origin
        // 쓸 수 없는 버튼 출처 중심(가1안에서 P1·P2가 없을 때 등)은 저장하지 않는다.
        if (origin == MapCenterOrigin.LOCATION_BUTTON && !isLocationButtonCenterUsable(current)) return
        // 앱이 정한 시작 위치는 화면에만 쓴다. 지도 여백이 바뀌면 중심이 조금 밀리므로 값 비교만으로는 부족하다.
        if (!movedFromAppStart) return
        if (isAppStartCenter(center)) {
            // 손·도형으로 광화문 그 점에 옮긴 경우: 시작 위치로는 저장하지 않지만, 이용자가 옮긴 순간 버튼 위치는
            // 목적을 다했으므로 지운다(regulatory 4-6, 예외 없음).
            if (origin == MapCenterOrigin.USER) {
                try {
                    dataStore.edit { preferences -> if (!block.isBlocked) preferences.removeLocationButtonCenter() }
                } catch (e: IOException) {
                    blockForUnreadableSettings()
                    throw e
                }
            }
            return
        }
        try {
            dataStore.edit { preferences ->
                if (block.isBlocked) return@edit
                when (origin) {
                    MapCenterOrigin.USER -> {
                        preferences[LocationConsentKeys.MAP_CENTER_LATITUDE] = center.latitude
                        preferences[LocationConsentKeys.MAP_CENTER_LONGITUDE] = center.longitude
                        // 손·도형으로 옮기면 버튼 중심은 더 이상 기준이 아니다.
                        preferences.removeLocationButtonCenter()
                    }
                    MapCenterOrigin.LOCATION_BUTTON -> {
                        // 손·도형 중심은 남겨 둔다(버튼 중심을 지우면 그곳으로 돌아간다).
                        preferences[LocationConsentKeys.BUTTON_MAP_CENTER_LATITUDE] = center.latitude
                        preferences[LocationConsentKeys.BUTTON_MAP_CENTER_LONGITUDE] = center.longitude
                    }
                }
            }
        } catch (e: IOException) {
            blockForUnreadableSettings()
            throw e
        }
        if (block.isBlocked) liveCenter = null
    }

    /** 지도 위치·동의 값이 바뀔 때마다 알린다(설정의 알림 기준 표시를 다시 고르는 데 쓴다). 읽기 실패도 한 번 알린다. */
    val changes: Flow<Unit> = dataStore.data.map { }.catch { emit(Unit) }

    /**
     * 설정의 알림 기준 표시용(D-119 4-3): 알림 기준으로 쓸, 이용자가 옮겨 저장한 지도 위치가 있는지.
     * 설정을 읽지 못했으면 [SavedAlarmCenter.UNREADABLE] 이다(이때는 지도를 옮기라고 안내하지 않는다).
     */
    suspend fun savedAlarmCenter(): SavedAlarmCenter = when {
        alarmBasisCenter() != null -> SavedAlarmCenter.SAVED
        block.isBlocked -> SavedAlarmCenter.UNREADABLE
        else -> SavedAlarmCenter.NONE
    }

    /** 앱을 열면 보이는 첫 지도 위치(P1 동의와 관계없음). 없거나 막혔으면 null. */
    suspend fun lastViewedCenter(): Coordinate? = alarmBasisCenter()

    /**
     * 일출·일몰 알림의 지도 위치 기준. 이용자가 옮겨 새 키에 저장한 중심만 쓰고, 지금 화면의 중심이나 앱이 정한
     * 시작 위치는 쓰지 않는다. 막혔으면 null.
     */
    suspend fun alarmBasisCenter(): Coordinate? {
        val preferences = usablePreferences() ?: return null
        return storedBasisCenter(preferences)?.takeUnless { block.isBlocked }
    }

    /**
     * 화면 날씨·일출/일몰의 지도 위치 기준: 지금 보고 있는 지도 중심 → 마지막으로 저장한 중심 → 광화문.
     * 막혔거나 설정을 읽지 못하면 null(쓸 위치가 없음).
     */
    suspend fun weatherBasisCenter(): Coordinate? = weatherBasis()?.center

    /**
     * [weatherBasisCenter] 와 같은 중심과, 그 중심이 '내 위치' 버튼에서 왔는지.
     * 버튼 출처 중심으로 날씨를 받을 때는 P2 목적(날씨·일출/일몰)으로 이용 기록을 남긴다(regulatory 추가 답변 3, 1-1).
     */
    suspend fun weatherBasis(): MapWeatherBasis? {
        val preferences = usablePreferences() ?: return null
        val live = liveCenter
        val basis = when {
            live != null -> MapWeatherBasis(live, fromLocationButton = liveOrigin == MapCenterOrigin.LOCATION_BUTTON)
            else -> {
                val button = storedLocationButtonCenter(preferences)?.takeIf { isLocationButtonCenterUsable(preferences) }
                when {
                    button != null -> MapWeatherBasis(button, fromLocationButton = true)
                    else -> MapWeatherBasis(storedMapCenter(preferences) ?: MapFallbackCenter, fromLocationButton = false)
                }
            }
        }
        return basis.takeUnless { block.isBlocked }
    }

    /** 버튼 출처 중심을 지금 기록과 함께 쓸 수 있는지(P1·P2 동의와 권한). 권한이 꺼졌거나 철회했으면 false. */
    suspend fun isLocationButtonCenterRecordable(): Boolean {
        val preferences = usablePreferences() ?: return false
        val consent = storedLocationConsent(preferences)
        return permission.isGranted() &&
            isLocationPurposeAllowed(consent, LocationPurpose.CURRENT_LOCATION, LOCATION_TERMS_VERSION) &&
            isLocationPurposeAllowed(consent, LocationPurpose.WEATHER_AND_SUN, LOCATION_TERMS_VERSION)
    }
}
