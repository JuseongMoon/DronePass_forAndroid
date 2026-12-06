package com.ScienceFiction.DronePassAndroid.core.location

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import com.ScienceFiction.DronePassAndroid.core.legal.LOCATION_TERMS_VERSION
import com.ScienceFiction.DronePassAndroid.domain.model.Coordinate
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sqrt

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

/** '내 위치' 버튼으로 옮긴 뒤 이 거리 안에서 핀치·회전한 중심은 버튼 출처로 본다(날씨 격자 0.01°와 비슷한 크기). */
internal const val LOCATION_BUTTON_NEAR_METERS = 1_000.0

internal fun isNearLocationButtonCenter(center: Coordinate, buttonCenter: Coordinate): Boolean {
    val metersPerDegree = 111_320.0
    val dy = (center.latitude - buttonCenter.latitude) * metersPerDegree
    val dx = (center.longitude - buttonCenter.longitude) * metersPerDegree *
        cos(Math.toRadians((center.latitude + buttonCenter.latitude) / 2))
    return sqrt(dx * dx + dy * dy) < LOCATION_BUTTON_NEAR_METERS
}

/** '내 위치' 버튼을 보일 대상. */
enum class LocationButtonVisibility {
    /** 늘 보인다. P1과 권한이 있으면 옮기고, 없으면 누를 때 안내한다(D-115 나안). */
    ALWAYS,

    /** P1·P2 동의와 권한이 모두 있을 때만 보인다(가1안). */
    WEATHER_CONSENT_ONLY,
}

/**
 * '내 위치' 버튼과 버튼으로 옮긴 중심의 정책. 대표 결정(가1·가·나) 전이라 설정값으로 바꿀 수 있게 둔다.
 * 지금은 나안(D-115 그대로): 버튼은 늘 보이고, 버튼으로 옮긴 중심도 P2 없이 기준으로 쓴다.
 *
 * @property buttonCenterNeedsWeatherConsent true(가1·가안)면 버튼으로 옮긴 중심은 P2 동의와 권한이 있을 때만
 *   기준으로 쓰고, 그렇지 않으면 지워서 직전의 손·도형 중심(없으면 광화문)으로 돌아간다.
 */
@Singleton
class LocationButtonPolicy(
    val visibility: LocationButtonVisibility,
    val buttonCenterNeedsWeatherConsent: Boolean,
    val buttonCenterWhenPermissionOff: ButtonCenterWhenPermissionOff = ButtonCenterWhenPermissionOff.KEEP_UNUSED,
) {
    @Inject constructor() : this(LocationButtonVisibility.ALWAYS, buttonCenterNeedsWeatherConsent = false)
}

/**
 * [LocationButtonPolicy.buttonCenterNeedsWeatherConsent] 일 때 OS 위치 권한만 꺼진 경우의 버튼 중심 처리.
 * 동의를 철회한 경우는 이와 관계없이 늘 지운다(법 의무, [LocationConsentRepository.withdraw]).
 */
enum class ButtonCenterWhenPermissionOff {
    /** 남겨 두고 권한이 꺼진 동안 쓰지 않는다(총괄 제안, 대표 확인 중). */
    KEEP_UNUSED,

    /** 지운다. */
    DELETE,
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

    /**
     * 지금 지도 중심을 쓸 수 있으면 그때 읽은 설정을 돌려준다. 막혔거나 읽지 못하면 null.
     * 정책상 버튼 중심을 쓸 수 없으면(가1·가안에서 P2나 권한이 꺼짐) 버튼 중심을 지운 설정을 돌려준다.
     */
    private suspend fun usablePreferences(): Preferences? {
        if (block.isBlocked) return null
        val preferences = try {
            dataStore.data.first()
        } catch (e: IOException) {
            blockForUnreadableSettings()
            return null
        }
        if (block.isBlocked) return null
        if (isLocationButtonCenterUsable(preferences)) return preferences
        if (liveOrigin == MapCenterOrigin.LOCATION_BUTTON) liveCenter = null
        if (storedLocationButtonCenter(preferences) == null) return preferences
        // 동의는 있고 OS 권한만 꺼졌으면 정책에 따라 남겨 두고 쓰지 않는다([storedBasisCenter] 가 건너뛴다).
        if (isLocationButtonConsentGiven(preferences) &&
            policy.buttonCenterWhenPermissionOff == ButtonCenterWhenPermissionOff.KEEP_UNUSED
        ) {
            return preferences
        }
        return try {
            dataStore.edit { it.removeLocationButtonCenter() }
        } catch (e: IOException) {
            blockForUnreadableSettings()
            null
        }?.takeUnless { block.isBlocked }
    }

    /** 버튼으로 옮긴 중심을 기준으로 써도 되는지(정책과 P2 동의·권한). */
    private fun isLocationButtonCenterUsable(preferences: Preferences): Boolean =
        !policy.buttonCenterNeedsWeatherConsent || (isLocationButtonConsentGiven(preferences) && permission.isGranted())

    private fun isLocationButtonConsentGiven(preferences: Preferences): Boolean =
        isLocationPurposeAllowed(storedLocationConsent(preferences), LocationPurpose.WEATHER_AND_SUN, LOCATION_TERMS_VERSION)

    /** 저장된 기준 중심: 쓸 수 있는 버튼 중심이 있으면 그것, 아니면 손·도형 중심. */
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
        // 정책상 쓸 수 없는 버튼 중심은 화면에도 저장에도 쓰지 않는다(직전 중심을 그대로 둔다).
        if (origin == MapCenterOrigin.LOCATION_BUTTON && !isLocationButtonCenterUsable(current)) return
        liveCenter = center
        liveOrigin = origin
        // 앱이 정한 시작 위치는 화면에만 쓴다. 지도 여백이 바뀌면 중심이 조금 밀리므로 값 비교만으로는 부족하다.
        if (!movedFromAppStart || isAppStartCenter(center)) return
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

    /** 앱을 열면 보이는 첫 지도 위치(P1 동의와 관계없음). 없거나 막혔으면 null. */
    suspend fun lastViewedCenter(): Coordinate? = alarmBasisCenter()

    /**
     * 일출·일몰 알림의 지도 중심 기준. 이용자가 옮겨 새 키에 저장한 중심만 쓰고, 지금 화면의 중심이나 앱이 정한
     * 시작 위치는 쓰지 않는다. 막혔으면 null.
     */
    suspend fun alarmBasisCenter(): Coordinate? {
        val preferences = usablePreferences() ?: return null
        return storedBasisCenter(preferences)?.takeUnless { block.isBlocked }
    }

    /**
     * 화면 날씨·일출/일몰의 지도 중심 기준: 지금 보고 있는 지도 중심 → 마지막으로 저장한 중심 → 광화문.
     * 막혔거나 설정을 읽지 못하면 null(쓸 위치가 없음).
     */
    suspend fun weatherBasisCenter(): Coordinate? {
        val preferences = usablePreferences() ?: return null
        val center = liveCenter ?: storedBasisCenter(preferences) ?: MapFallbackCenter
        return center.takeUnless { block.isBlocked }
    }
}
