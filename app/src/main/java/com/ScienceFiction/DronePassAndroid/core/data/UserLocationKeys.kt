package com.ScienceFiction.DronePassAndroid.core.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import com.ScienceFiction.DronePassAndroid.core.data.remote.weather.weatherGridCoordinate
import com.ScienceFiction.DronePassAndroid.core.legal.LOCATION_TERMS_VERSION
import com.ScienceFiction.DronePassAndroid.core.location.LocationPurpose
import com.ScienceFiction.DronePassAndroid.core.location.locationPurposeAgreedAt
import com.ScienceFiction.DronePassAndroid.core.location.storedLocationConsent
import kotlinx.coroutines.flow.first

/**
 * 사용자의 마지막 알려진 위치를 [androidx.datastore.preferences.core.Preferences] 에
 * 캐시하기 위한 공유 키 집합.
 *
 * 재부팅 후 [com.ScienceFiction.DronePassAndroid.service.BootCompletedReceiver] 가
 * 마지막으로 확인된 실제 좌표를 사용해 일출/일몰을 다시 계산하도록 한다.
 *
 * 캐시 갱신은 [com.ScienceFiction.DronePassAndroid.feature.settings.SettingsViewModel]
 * 등 위치를 조회하는 ViewModel 이 수행한다.
 */
object UserLocationKeys {
    val KEY_LAST_LATITUDE = doublePreferencesKey("last_known_latitude")
    val KEY_LAST_LONGITUDE = doublePreferencesKey("last_known_longitude")
}

internal fun storedSunAlarmLocation(preferences: Preferences): Pair<Double, Double>? {
    val latitude = preferences[UserLocationKeys.KEY_LAST_LATITUDE]
    val longitude = preferences[UserLocationKeys.KEY_LAST_LONGITUDE]
    return if (latitude != null && longitude != null) {
        latitude to longitude
    } else {
        null
    }
}

internal fun MutablePreferences.removeSunAlarmLocation() {
    remove(UserLocationKeys.KEY_LAST_LATITUDE)
    remove(UserLocationKeys.KEY_LAST_LONGITUDE)
}

/** 일출·일몰 알림이 하나라도 켜져 있는지. */
internal fun anySunAlarmEnabled(preferences: Preferences): Boolean =
    storedSunriseAlarmEnabled(preferences) || storedSunsetAlarmEnabled(preferences)

/**
 * 일출·일몰 알림용 기기 위치를 0.01°로 반올림해 남긴다. 같은 편집 안에서 날씨·일출/일몰 동의(P2)와 켜진
 * 일출·일몰 알림을 다시 확인해, 철회했거나 알림을 모두 껐으면 남기지 않는다.
 * [consentAtMillis] 는 위치를 읽기 전에 확인한 P2 동의 시각이다. 그사이 철회한 뒤 다시 동의했으면 다른 동의라
 * 남기지 않는다(D-100).
 */
internal suspend fun DataStore<Preferences>.saveSunAlarmLocationIfAllowed(
    latitude: Double,
    longitude: Double,
    consentAtMillis: Long,
) {
    edit { preferences ->
        val agreedAt = locationPurposeAgreedAt(
            storedLocationConsent(preferences),
            LocationPurpose.WEATHER_AND_SUN,
            LOCATION_TERMS_VERSION,
        )
        if (agreedAt != consentAtMillis || !anySunAlarmEnabled(preferences)) return@edit
        preferences[UserLocationKeys.KEY_LAST_LATITUDE] = weatherGridCoordinate(latitude)
        preferences[UserLocationKeys.KEY_LAST_LONGITUDE] = weatherGridCoordinate(longitude)
    }
}

/** 일출·일몰 알림이 모두 꺼져 있으면 남아 있는 알림용 기기 위치를 지운다(앱을 시작할 때). */
internal suspend fun DataStore<Preferences>.removeSunAlarmLocationIfAlarmsOff() {
    val preferences = data.first()
    if (anySunAlarmEnabled(preferences) || storedSunAlarmLocation(preferences) == null) return
    edit { current ->
        if (!anySunAlarmEnabled(current)) current.removeSunAlarmLocation()
    }
}
