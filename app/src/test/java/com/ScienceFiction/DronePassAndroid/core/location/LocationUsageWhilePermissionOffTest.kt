package com.ScienceFiction.DronePassAndroid.core.location

import com.ScienceFiction.DronePassAndroid.domain.model.Coordinate
import com.ScienceFiction.DronePassAndroid.service.SunAlarmBasis
import com.ScienceFiction.DronePassAndroid.service.sunAlarmBasisFor
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * regulatory J-9 3-4: OS 위치 권한만 끈 동안(일시 중지)은 위치 이용 기록을 새로 남기지 않는다.
 *
 * 기록을 남기는 곳은 네 군데다.
 * 1. [DeviceLocationReader.read]: 기기 위치를 읽은 경우만(내 위치 버튼, 알림을 켤 때·앞에 올 때의 새 위치).
 * 2. 지도에 현재 위치 점을 띄울 때(`MapViewModel.onDeviceLocationShown`): 동의와 권한이 있을 때만 부른다.
 * 3. 알림용으로 남긴 위치를 쓸 때(`NotificationScheduleRestorer`): 알림 기준이 내 위치일 때만이다.
 * 4. '내 위치' 버튼으로 옮긴 중심으로 화면 날씨를 받을 때(`WeatherViewModel`, D-118): P1·P2와 권한이 있을 때만이다.
 * 동의(P1·P2)는 그대로 두고 권한만 끈 상태에서 각 경로가 기록을 남기지 않는지 본다.
 */
class LocationUsageWhilePermissionOffTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val buttonCenter = Coordinate(35.1796, 129.0756)
    private val handCenter = Coordinate(33.4996, 126.5312)

    private suspend fun consentedRepository(): LocationConsentRepository {
        val repository = LocationConsentRepository(testPreferencesDataStore(folder.root))
        repository.submitConsent(
            setOf(LocationPurpose.CURRENT_LOCATION, LocationPurpose.WEATHER_AND_SUN),
            ageConfirmed = true,
        )
        return repository
    }

    @Test
    fun `reading the device location with the permission off records nothing`() = runBlocking {
        val repository = consentedRepository()
        // 권한이 꺼지면 위치 API 가 SecurityException 을 던진다.
        val reader = DeviceLocationReader(repository, CountingDeviceLocationSource { throw SecurityException("permission off") })

        val usages = listOf(
            // '내 위치' 버튼
            LocationUsage(LocationUsagePurpose.CURRENT_LOCATION_ON_MAP, LocationRecipient.NONE),
            // 알림을 켤 때·앱이 앞에 올 때의 새 위치
            LocationUsage(LocationUsagePurpose.SUNRISE_ALERT, LocationRecipient.WEATHERKIT_VIA_SERVER),
            // 날씨·일출/일몰
            LocationUsage(LocationUsagePurpose.WEATHER, LocationRecipient.WEATHERKIT_VIA_SERVER),
        )
        usages.forEach { usage ->
            assertEquals(usage.purpose.name, DeviceLocationResult.PermissionDenied, reader.read(usage))
        }

        assertTrue(repository.usageRecords.first().isEmpty())
    }

    @Test
    fun `the map center store records nothing while the permission is off`() = runBlocking {
        val dataStore = testPreferencesDataStore(folder.root)
        val repository = LocationConsentRepository(dataStore)
        repository.submitConsent(
            setOf(LocationPurpose.CURRENT_LOCATION, LocationPurpose.WEATHER_AND_SUN),
            ageConfirmed = true,
        )
        var granted = true
        val store = MapCenterStore(dataStore, MapCenterBlock(), LocationPermissionStatus { granted })
        store.onMapCenterChanged(handCenter)
        store.onMapCenterChanged(buttonCenter, origin = MapCenterOrigin.LOCATION_BUTTON)

        granted = false
        // 날씨·알림 기준, 다시 열 때의 시작 위치, 카메라 멈춤을 모두 지나도 기록은 없다.
        assertEquals(handCenter, store.alarmBasisCenter())
        assertEquals(handCenter, store.lastViewedCenter())
        store.weatherBasisCenter()
        store.isUsable()
        store.onMapCenterChanged(buttonCenter, origin = MapCenterOrigin.LOCATION_BUTTON)
        // 화면에 남은 버튼 자리 날씨는 막지 않되 기록하지 않는다(J-9 3-2·3-4).
        assertTrue(requireNotNull(store.weatherBasis()).fromLocationButton)
        assertTrue(!store.isLocationButtonCenterRecordable())

        assertTrue(repository.usageRecords.first().isEmpty())

        // 권한을 다시 켜면 기록할 수 있다.
        granted = true
        assertTrue(store.isLocationButtonCenterRecordable())
    }

    @Test
    fun `sun alarms do not use the device location while the permission is off`() {
        // 동의가 있어도 권한이 꺼지면 내 위치 기준이 아니다(기기 위치를 읽지도, 알림용 위치를 쓰지도 않는다).
        assertEquals(SunAlarmBasis.MAP_CENTER, sunAlarmBasisFor(weatherAllowed = true, permissionGranted = false, mapCenterAvailable = true))
        assertNull(sunAlarmBasisFor(weatherAllowed = true, permissionGranted = false, mapCenterAvailable = false))
        assertEquals(SunAlarmBasis.DEVICE, sunAlarmBasisFor(weatherAllowed = true, permissionGranted = true, mapCenterAvailable = true))
        assertEquals(SunAlarmBasis.MAP_CENTER, sunAlarmBasisFor(weatherAllowed = false, permissionGranted = true, mapCenterAvailable = true))
    }

    /** 기록을 남기는 호출이 권한을 확인한 경로 안에만 있는지 소스로 고정한다. */
    @Test
    fun `every usage record call sits behind a permission check`() {
        val root = listOf("src/main/java", "app/src/main/java")
            .map { File(File(requireNotNull(System.getProperty("user.dir"))), it) }
            .first { it.isDirectory }
        val base = File(root, "com/ScienceFiction/DronePassAndroid")
        val callers = base.walkTopDown()
            .filter { it.extension == "kt" }
            .filter { Regex("""\.recordUsage\(""").containsMatchIn(it.readText()) }
            .map { it.relativeTo(base).path }
            .toSet()
        assertEquals(
            setOf(
                "core/location/DeviceLocationReader.kt",
                "feature/map/MapViewModel.kt",
                "feature/weather/WeatherViewModel.kt",
                "service/NotificationScheduleRestorer.kt",
            ),
            callers,
        )

        // 4. 버튼 출처 중심 날씨의 P2 기록(D-118)은 P1·P2 동의와 권한을 확인한 뒤에만 남긴다.
        val weather = File(base, "feature/weather/WeatherViewModel.kt").readText()
        assertEquals(2, Regex("""\.recordUsage\(""").findAll(weather).count())
        val buttonRecord = weather.substringAfter("private suspend fun recordLocationButtonWeatherUsage()")
            .substringBefore("\n    }\n")
        assertTrue(buttonRecord.indexOf("mapCenterStore.isLocationButtonCenterRecordable()") in 0 until buttonRecord.indexOf(".recordUsage("))
        // 타임머신 예보(D-149)의 기록은 화면 날씨와 같은 확인(requestGuard.allows)을 지난 뒤에만 부르고,
        // 버튼 출처 중심이면 같은 기록 가능 확인을 먼저 한다.
        val timeMachineSend = weather.substringAfter("fun ensureTimeMachineWeather()").substringBefore("\n    }\n")
        assertTrue(timeMachineSend.indexOf("requestGuard.allows(basis.source)") in 0 until timeMachineSend.indexOf("recordTimeMachineUsage(basis)"))
        val timeMachineRecord = weather.substringAfter("private suspend fun recordTimeMachineUsage(")
            .substringBefore("\n    }\n")
        assertTrue(timeMachineRecord.indexOf("mapCenterStore.isLocationButtonCenterRecordable()") in 0 until timeMachineRecord.indexOf(".recordUsage("))

        // 1. 위치를 실제로 읽은 뒤에만 기록한다(권한이 없으면 그 전에 PermissionDenied 로 끝난다).
        val reader = File(base, "core/location/DeviceLocationReader.kt").readText()
        assertTrue(reader.indexOf("catch (e: SecurityException)") < reader.indexOf(".recordUsage("))

        // 2. 현재 위치 점 기록은 동의와 권한이 모두 있을 때(locationUsable)만 부른다.
        val screen = File(base, "feature/map/MapScreen.kt").readText()
        assertEquals(1, Regex("""viewModel\.onDeviceLocationShown\(\)""").findAll(screen).count())
        val usableBranch = screen.substringAfter("if (locationUsable) {").substringBefore("} else {")
        assertTrue(usableBranch.contains("viewModel.onDeviceLocationShown()"))
        assertTrue(screen.contains("val locationUsable = locationAllowed == true && locationPermissionGranted"))
        // '내 위치' 버튼은 직접 기록하지 않고 DeviceLocationReader 로만 읽는다.
        val viewModel = File(base, "feature/map/MapViewModel.kt").readText()
        assertEquals(1, Regex("""\.recordUsage\(""").findAll(viewModel).count())
        assertTrue(viewModel.substringAfter("fun onDeviceLocationShown()").substringBefore("\n    }\n").contains(".recordUsage("))

        // 3. 알림용 위치 기록은 알림 기준이 내 위치(P2 동의와 권한)일 때만이다.
        val restorer = File(base, "service/NotificationScheduleRestorer.kt").readText()
        assertEquals(1, Regex("""\.recordUsage\(""").findAll(restorer).count())
        val deviceBranch = restorer.substringAfter("SunAlarmBasis.DEVICE -> if (freshDeviceLocation != null) {")
            .substringBefore("SunAlarmBasis.MAP_CENTER ->")
        assertTrue(deviceBranch.contains(".recordUsage("))
        assertTrue(restorer.contains("sunAlarmBasisFor(weatherAllowed, permissionGranted, mapCenterAvailable)"))
    }
}
