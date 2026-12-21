package com.ScienceFiction.DronePassAndroid.core.data

import androidx.datastore.preferences.core.edit
import com.ScienceFiction.DronePassAndroid.core.location.LocationConsentRepository
import com.ScienceFiction.DronePassAndroid.core.location.LocationPurpose
import com.ScienceFiction.DronePassAndroid.core.location.testPreferencesDataStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** 3.6.7: 알림용 기기 위치(KEY_LAST_*)는 P2와 켜진 일출·일몰 알림이 있을 때만 남긴다. */
class SunAlarmLocationCacheTest {

    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun `saved only with P2 and an enabled sun alarm`() = runBlocking {
        val dataStore = testPreferencesDataStore(folder.root)
        val consent = LocationConsentRepository(dataStore)

        dataStore.saveSunAlarmLocationIfAllowed(36.0, 127.0)
        assertNull(storedSunAlarmLocation(dataStore.data.first()))

        consent.submitConsent(setOf(LocationPurpose.WEATHER_AND_SUN), ageConfirmed = true)
        dataStore.saveSunAlarmLocationIfAllowed(36.0, 127.0)
        // 알림이 모두 꺼져 있으면 남기지 않는다.
        assertNull(storedSunAlarmLocation(dataStore.data.first()))

        dataStore.edit { it[NotificationPreferenceKeys.SUNSET_ALARM_ENABLED] = true }
        dataStore.saveSunAlarmLocationIfAllowed(36.0, 127.0)
        assertNotNull(storedSunAlarmLocation(dataStore.data.first()))
    }

    @Test
    fun `a late save after withdrawing P2 is not kept`() = runBlocking {
        val dataStore = testPreferencesDataStore(folder.root)
        val consent = LocationConsentRepository(dataStore)
        consent.submitConsent(setOf(LocationPurpose.WEATHER_AND_SUN), ageConfirmed = true)
        dataStore.edit { it[NotificationPreferenceKeys.SUNRISE_ALARM_ENABLED] = true }

        consent.withdraw(LocationPurpose.WEATHER_AND_SUN)
        dataStore.saveSunAlarmLocationIfAllowed(36.0, 127.0)

        assertNull(storedSunAlarmLocation(dataStore.data.first()))
    }

    @Test
    fun `removed at launch when every sun alarm is off and kept while one is on`() = runBlocking {
        val dataStore = testPreferencesDataStore(folder.root)
        dataStore.edit {
            it[UserLocationKeys.KEY_LAST_LATITUDE] = 36.0
            it[UserLocationKeys.KEY_LAST_LONGITUDE] = 127.0
            it[NotificationPreferenceKeys.SUNRISE_ALARM_ENABLED] = true
        }
        dataStore.removeSunAlarmLocationIfAlarmsOff()
        assertNotNull(storedSunAlarmLocation(dataStore.data.first()))

        dataStore.edit { it[NotificationPreferenceKeys.SUNRISE_ALARM_ENABLED] = false }
        dataStore.removeSunAlarmLocationIfAlarmsOff()
        assertNull(storedSunAlarmLocation(dataStore.data.first()))
    }

    @Test
    fun `turning off the last sun alarm removes the location in the same edit`() {
        val root = listOf("src/main/java", "app/src/main/java")
            .map { java.io.File(java.io.File(requireNotNull(System.getProperty("user.dir"))), it) }
            .first { it.isDirectory }
        val settings = java.io.File(root, "com/ScienceFiction/DronePassAndroid/feature/settings/SettingsViewModel.kt").readText()
        listOf("fun toggleSunriseAlarm(", "fun toggleSunsetAlarm(").forEach { name ->
            val edit = settings.substringAfter(name).substringAfter("dataStore.edit {").substringBefore("\n            }")
            assert(edit.contains("if (!anySunAlarmEnabled(preferences)) preferences.removeSunAlarmLocation()")) { name }
        }
    }
}
