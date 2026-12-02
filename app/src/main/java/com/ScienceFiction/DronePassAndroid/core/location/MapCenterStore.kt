package com.ScienceFiction.DronePassAndroid.core.location

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import com.ScienceFiction.DronePassAndroid.core.legal.LOCATION_TERMS_VERSION
import com.ScienceFiction.DronePassAndroid.domain.model.Coordinate
import kotlinx.coroutines.flow.first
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

internal fun MutablePreferences.removeStoredMapCenter() {
    remove(LocationConsentKeys.MAP_CENTER_LATITUDE)
    remove(LocationConsentKeys.MAP_CENTER_LONGITUDE)
}

internal fun isCurrentLocationPurposeAllowed(preferences: Preferences): Boolean =
    isLocationPurposeAllowed(storedLocationConsent(preferences), LocationPurpose.CURRENT_LOCATION, LOCATION_TERMS_VERSION)

/**
 * 이번 프로세스에서 지도 카메라가 기기 위치로 옮겨졌을 수 있는지. 한 번 막으면 프로세스가 끝날 때까지 풀지 않는다.
 * 현재 위치 표시(P1)가 한 번이라도 허용됐거나, 동의를 읽지 못했거나, 카메라를 기기 위치로 옮기기 전에 막는다.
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
 * 날씨·일출/일몰 동의(P2)가 없을 때 그 기준이 되는 지도 중심.
 *
 * 현재 위치 표시(P1)가 허용되면 카메라가 기기 위치를 따라갈 수 있고, 핀치·회전만으로도 그 중심이 이용자가 옮긴
 * 위치처럼 보인다. 그래서 이번 프로세스에서 P1이 한 번이라도 허용되면 [MapCenterBlock] 으로 막고, 프로세스가
 * 끝날 때까지 중심을 저장하거나 쓰지 않는다.
 */
@Singleton
class MapCenterStore @Inject constructor(
    private val dataStore: DataStore<Preferences>,
    private val block: MapCenterBlock,
) {
    @Volatile private var liveCenter: Coordinate? = null

    val isBlocked: Boolean
        get() = block.isBlocked

    /** 카메라를 기기 위치로 옮기거나 위치 추적을 켜기 전에 부른다. 기다리지 않고 바로 막는다. */
    fun blockForDeviceLocation() {
        block.block()
        liveCenter = null
    }

    /**
     * 지금 지도 중심을 쓸 수 있으면 그때 읽은 설정을 돌려준다. P1이 허용돼 있거나 동의를 읽지 못하면 막고 null.
     */
    private suspend fun usablePreferences(): Preferences? {
        if (block.isBlocked) return null
        val preferences = try {
            dataStore.data.first()
        } catch (e: IOException) {
            blockForDeviceLocation()
            return null
        }
        if (isCurrentLocationPurposeAllowed(preferences)) {
            blockForDeviceLocation()
            return null
        }
        return preferences.takeUnless { block.isBlocked }
    }

    /** 날씨 요청을 보내기 직전에 지도 중심을 써도 되는지. */
    suspend fun isUsable(): Boolean = usablePreferences() != null

    /**
     * 지도 카메라가 멈출 때 호출한다. [followsDeviceLocation] 이면 기록하지 않는다.
     * [movedFromAppStart] 가 false 면(앱이 정한 시작 위치에서 이용자가 아직 옮기지 않았으면) 화면에만 쓰고 저장하지 않는다.
     */
    suspend fun onMapCenterChanged(center: Coordinate, followsDeviceLocation: Boolean, movedFromAppStart: Boolean = true) {
        if (followsDeviceLocation) return
        usablePreferences() ?: return
        liveCenter = center
        if (block.isBlocked) {
            liveCenter = null
            return
        }
        // 앱이 정한 시작 위치는 화면에만 쓴다. 지도 여백이 바뀌면 중심이 조금 밀리므로 값 비교만으로는 부족하다.
        if (!movedFromAppStart || isAppStartCenter(center)) return
        try {
            dataStore.edit { preferences ->
                if (block.isBlocked || isCurrentLocationPurposeAllowed(preferences)) {
                    block.block()
                    preferences.removeStoredMapCenter()
                    return@edit
                }
                preferences[LocationConsentKeys.MAP_CENTER_LATITUDE] = center.latitude
                preferences[LocationConsentKeys.MAP_CENTER_LONGITUDE] = center.longitude
            }
        } catch (e: IOException) {
            blockForDeviceLocation()
            throw e
        }
        if (block.isBlocked) liveCenter = null
    }

    /** 현재 위치 표시가 허용되지 않았을 때 앱을 열면 보이는 첫 지도 위치. 없거나 막혔으면 null. */
    suspend fun lastViewedCenter(): Coordinate? = alarmBasisCenter()

    /**
     * 일출·일몰 알림의 지도 중심 기준. 이용자가 옮겨 새 키에 저장한 중심만 쓰고, 지금 화면의 중심이나 앱이 정한
     * 시작 위치는 쓰지 않는다. 막혔으면 null.
     */
    suspend fun alarmBasisCenter(): Coordinate? {
        val preferences = usablePreferences() ?: return null
        return storedMapCenter(preferences)?.takeUnless { block.isBlocked }
    }

    /**
     * 화면 날씨·일출/일몰의 지도 중심 기준: 지금 보고 있는 지도 중심 → 마지막으로 저장한 중심 → 광화문.
     * 막혔거나 동의를 읽지 못하면 null(쓸 위치가 없음).
     */
    suspend fun weatherBasisCenter(): Coordinate? {
        val preferences = usablePreferences() ?: return null
        val center = liveCenter ?: storedMapCenter(preferences) ?: MapFallbackCenter
        return center.takeUnless { block.isBlocked }
    }
}
