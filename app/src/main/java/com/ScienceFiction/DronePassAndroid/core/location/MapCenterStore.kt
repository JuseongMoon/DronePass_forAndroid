package com.ScienceFiction.DronePassAndroid.core.location

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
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
 * 모두 같이 저장하고, P1 동의와 관계없이 날씨·일출/일몰·알림의 기준으로 쓴다.
 */
@Singleton
class MapCenterStore @Inject constructor(
    private val dataStore: DataStore<Preferences>,
    private val block: MapCenterBlock,
) {
    @Volatile private var liveCenter: Coordinate? = null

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

    /** 날씨 요청을 보내기 직전에 지도 중심을 써도 되는지. */
    suspend fun isUsable(): Boolean = usablePreferences() != null

    /**
     * 지도 카메라가 멈출 때 호출한다.
     * [movedFromAppStart] 가 false 면(앱이 정한 시작 위치에서 이용자가 아직 옮기지 않았으면) 화면에만 쓰고 저장하지 않는다.
     */
    suspend fun onMapCenterChanged(center: Coordinate, movedFromAppStart: Boolean = true) {
        usablePreferences() ?: return
        liveCenter = center
        // 앱이 정한 시작 위치는 화면에만 쓴다. 지도 여백이 바뀌면 중심이 조금 밀리므로 값 비교만으로는 부족하다.
        if (!movedFromAppStart || isAppStartCenter(center)) return
        try {
            dataStore.edit { preferences ->
                if (block.isBlocked) return@edit
                preferences[LocationConsentKeys.MAP_CENTER_LATITUDE] = center.latitude
                preferences[LocationConsentKeys.MAP_CENTER_LONGITUDE] = center.longitude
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
        return storedMapCenter(preferences)?.takeUnless { block.isBlocked }
    }

    /**
     * 화면 날씨·일출/일몰의 지도 중심 기준: 지금 보고 있는 지도 중심 → 마지막으로 저장한 중심 → 광화문.
     * 막혔거나 설정을 읽지 못하면 null(쓸 위치가 없음).
     */
    suspend fun weatherBasisCenter(): Coordinate? {
        val preferences = usablePreferences() ?: return null
        val center = liveCenter ?: storedMapCenter(preferences) ?: MapFallbackCenter
        return center.takeUnless { block.isBlocked }
    }
}
