package com.ScienceFiction.DronePassAndroid.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 3.6.7: 저장된 해 시각의 종류와 지금 기준을 비교해 일출·일몰 예약을 정리한다. */
class SunAlarmBasisTest {

    @Test
    fun `same known basis keeps the alarms and times`() {
        assertEquals(
            SunAlarmReconcileAction.KEEP,
            resolveSunAlarmReconcileAction(SunAlarmBasis.DEVICE, SunAlarmBasis.DEVICE),
        )
        assertEquals(
            SunAlarmReconcileAction.KEEP,
            resolveSunAlarmReconcileAction(SunAlarmBasis.MAP_CENTER, SunAlarmBasis.MAP_CENTER),
        )
    }

    @Test
    fun `a changed basis cancels the alarms and clears the times`() {
        assertEquals(
            SunAlarmReconcileAction.CANCEL_AND_CLEAR,
            resolveSunAlarmReconcileAction(SunAlarmBasis.DEVICE, SunAlarmBasis.MAP_CENTER),
        )
        assertEquals(
            SunAlarmReconcileAction.CANCEL_AND_CLEAR,
            resolveSunAlarmReconcileAction(SunAlarmBasis.MAP_CENTER, SunAlarmBasis.DEVICE),
        )
        assertEquals(SunAlarmReconcileAction.CANCEL_AND_CLEAR, resolveSunAlarmReconcileAction(SunAlarmBasis.DEVICE, null))
        assertEquals(SunAlarmReconcileAction.CANCEL_AND_CLEAR, resolveSunAlarmReconcileAction(SunAlarmBasis.MAP_CENTER, null))
    }

    @Test
    fun `3_6_6 alarms without a basis stay for a valid device basis but their times are not used (plan A)`() {
        assertEquals(
            SunAlarmReconcileAction.CLEAR_LEGACY_TIMES,
            resolveSunAlarmReconcileAction(null, SunAlarmBasis.DEVICE),
        )
    }

    @Test
    fun `3_6_6 alarms without a basis are cancelled when the device basis is not valid`() {
        assertEquals(
            SunAlarmReconcileAction.CANCEL_AND_CLEAR,
            resolveSunAlarmReconcileAction(null, SunAlarmBasis.MAP_CENTER),
        )
        assertEquals(SunAlarmReconcileAction.CANCEL_AND_CLEAR, resolveSunAlarmReconcileAction(null, null))
    }

    @Test
    fun `the stored basis has no coordinates and unknown values read as missing`() {
        assertEquals(SunAlarmBasis.DEVICE, SunAlarmBasis.fromRaw("device"))
        assertEquals(SunAlarmBasis.MAP_CENTER, SunAlarmBasis.fromRaw("mapCenter"))
        assertNull(SunAlarmBasis.fromRaw(null))
        assertNull(SunAlarmBasis.fromRaw("37.5,127.0"))
    }

    @Test
    fun `sun alarm scheduling goes through the restorer lock and checks the current settings`() {
        val root = listOf("src/main/java", "app/src/main/java")
            .map { java.io.File(java.io.File(requireNotNull(System.getProperty("user.dir"))), it) }
            .first { it.isDirectory }
        val base = "com/ScienceFiction/DronePassAndroid"
        val settings = java.io.File(root, "$base/feature/settings/SettingsViewModel.kt").readText()
        val weather = java.io.File(root, "$base/feature/weather/WeatherViewModel.kt").readText()
        // 일출·일몰 예약·취소는 복구 담당의 잠금을 거친다.
        listOf(settings, weather).forEach { source ->
            listOf("scheduleSunriseAlarms(", "scheduleSunsetAlarms(", "notificationScheduler.cancelSun")
                .forEach { call -> assertEquals(call, false, source.contains(call)) }
        }
        val restorer = java.io.File(root, "$base/service/NotificationScheduleRestorer.kt").readText()
        val schedule = restorer.substringAfter("private suspend fun scheduleSunAlarms(").substringBefore("/** 잠금 안에서만 부른다. */")
        listOf("sunAlarmMutex.withLock", "resolveSunAlarmBasis()", "epoch != sunAlarmEpoch", "storedSunriseAlarmEnabled(")
            .forEach { assertEquals(it, true, schedule.contains(it)) }
        // 종료일 등록부가 같은 파일에 있으므로 파일 전체를 비우지 않는다.
        val scheduler = java.io.File(root, "$base/service/NotificationScheduler.kt").readText()
        assertEquals(false, scheduler.contains(".clear()"))
    }
}
