package com.ScienceFiction.DronePassAndroid.core.location

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.doublePreferencesKey
import com.ScienceFiction.DronePassAndroid.domain.model.Coordinate
import com.ScienceFiction.DronePassAndroid.feature.map.MapCameraMoveTracker
import com.ScienceFiction.DronePassAndroid.feature.map.MapCreateShapeFallbackLatitude
import com.ScienceFiction.DronePassAndroid.feature.map.MapCreateShapeFallbackLongitude
import com.ScienceFiction.DronePassAndroid.feature.map.MapDefaultSeoulLatitude
import com.ScienceFiction.DronePassAndroid.feature.map.MapDefaultSeoulLongitude
import com.naver.maps.map.CameraUpdate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

/**
 * 3.6.8(D-115): 앱은 카메라를 스스로 기기 위치로 옮기지 않는다. 그래서 이용자가 옮긴 지도 중심(손, 도형,
 * '내 위치' 버튼)은 현재 위치 표시(P1) 동의와 관계없이 저장하고 날씨·일출/일몰·알림의 기준으로 쓴다.
 * 지도 중심을 막는 것은 설정을 읽지 못했을 때뿐이다.
 */
class MapCenterBlockTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val chosen = Coordinate(35.1796, 129.0756)
    private val other = Coordinate(33.4996, 126.5312)

    private class Process(dataStore: DataStore<Preferences>) {
        val block = MapCenterBlock()
        val consent = LocationConsentRepository(dataStore)
        val store = MapCenterStore(dataStore, block)
    }

    @Test
    fun `without P1 the moved center is stored in the new key and used for weather and alarms`() = runBlocking {
        val process = Process(testPreferencesDataStore(folder.root))

        process.store.onMapCenterChanged(chosen)

        assertEquals(chosen, process.store.weatherBasisCenter())
        assertEquals(chosen, process.store.alarmBasisCenter())
        assertEquals(chosen, process.store.lastViewedCenter())
        assertFalse(process.store.isBlocked)
    }

    @Test
    fun `the app start center is shown but never stored or used for alarms`() = runBlocking {
        val process = Process(testPreferencesDataStore(folder.root))

        assertEquals(MapFallbackCenter, process.store.weatherBasisCenter())
        process.store.onMapCenterChanged(MapFallbackCenter)

        assertEquals(MapFallbackCenter, process.store.weatherBasisCenter())
        assertNull(process.store.alarmBasisCenter())
        assertNull(process.store.lastViewedCenter())
    }

    @Test
    fun `agreeing to P1 keeps the stored center and does not block`() = runBlocking {
        val dataStore = testPreferencesDataStore(folder.root)
        val process = Process(dataStore)
        process.store.onMapCenterChanged(chosen)

        process.consent.submitConsent(setOf(LocationPurpose.CURRENT_LOCATION), ageConfirmed = true)

        assertFalse(process.store.isBlocked)
        assertEquals(chosen, process.store.weatherBasisCenter())
        assertEquals(chosen, process.store.alarmBasisCenter())
        assertEquals(chosen.latitude, dataStore.data.first()[LocationConsentKeys.MAP_CENTER_LATITUDE]!!, 0.0)
    }

    @Test
    fun `a move while P1 is allowed is stored and used for weather and alarms`() = runBlocking {
        val dataStore = testPreferencesDataStore(folder.root)
        val process = Process(dataStore)
        process.consent.submitConsent(setOf(LocationPurpose.CURRENT_LOCATION), ageConfirmed = true)

        // 손으로 옮겼든 '내 위치' 버튼으로 옮겼든 이용자가 옮긴 중심이다.
        process.store.onMapCenterChanged(other)

        assertEquals(other, process.store.weatherBasisCenter())
        assertEquals(other, process.store.alarmBasisCenter())
        assertEquals(other, process.store.lastViewedCenter())
    }

    @Test
    fun `withdrawing P1 does not block and keeps the stored center`() = runBlocking {
        val dataStore = testPreferencesDataStore(folder.root)
        val process = Process(dataStore)
        process.consent.submitConsent(setOf(LocationPurpose.CURRENT_LOCATION), ageConfirmed = true)
        process.store.onMapCenterChanged(chosen)

        process.consent.withdraw(LocationPurpose.CURRENT_LOCATION)
        process.store.onMapCenterChanged(other)

        assertFalse(process.store.isBlocked)
        assertEquals(other, process.store.weatherBasisCenter())
        assertEquals(other, process.store.alarmBasisCenter())
    }

    @Test
    fun `a new process with P1 allowed starts from the stored center`() = runBlocking {
        val dataStore = testPreferencesDataStore(folder.root)
        val first = Process(dataStore)
        first.consent.submitConsent(setOf(LocationPurpose.CURRENT_LOCATION), ageConfirmed = true)
        first.store.onMapCenterChanged(chosen)

        val next = Process(dataStore)

        assertFalse(next.store.isBlocked)
        assertEquals(chosen, next.store.lastViewedCenter())
        assertEquals(chosen, next.store.weatherBasisCenter())
        assertEquals(chosen, next.store.alarmBasisCenter())
    }

    @Test
    fun `P2 consent does not block the map center`() = runBlocking {
        val process = Process(testPreferencesDataStore(folder.root))
        process.consent.submitConsent(
            setOf(LocationPurpose.CURRENT_LOCATION, LocationPurpose.WEATHER_AND_SUN),
            ageConfirmed = true,
        )

        process.store.onMapCenterChanged(chosen)

        assertFalse(process.store.isBlocked)
        assertTrue(process.store.isUsable())
        assertEquals(chosen, process.store.alarmBasisCenter())
    }

    @Test
    fun `the 3_6_6 center keys are never read and are removed at launch`() = runBlocking {
        val dataStore = testPreferencesDataStore(folder.root)
        val legacyLatitude = doublePreferencesKey("last_map_center_latitude")
        val legacyLongitude = doublePreferencesKey("last_map_center_longitude")
        dataStore.edit {
            it[legacyLatitude] = other.latitude
            it[legacyLongitude] = other.longitude
        }
        val process = Process(dataStore)

        assertNull(process.store.lastViewedCenter())
        assertNull(process.store.alarmBasisCenter())
        assertEquals(MapFallbackCenter, process.store.weatherBasisCenter())

        process.consent.runLaunchMaintenance()
        assertNull(dataStore.data.first()[legacyLatitude])
        assertNull(dataStore.data.first()[legacyLongitude])
    }

    @Test
    fun `an unreadable setting blocks the map center for the process`() = runBlocking {
        val block = MapCenterBlock()
        val store = MapCenterStore(FailingDataStore(), block)

        assertNull(store.weatherBasisCenter())
        assertFalse(store.isUsable())
        assertTrue(block.isBlocked)
    }

    @Test
    fun `once blocked for unreadable settings later centers are neither stored nor used`() = runBlocking {
        val dataStore = testPreferencesDataStore(folder.root)
        val process = Process(dataStore)
        process.store.onMapCenterChanged(chosen)

        process.store.blockForUnreadableSettings()
        process.store.onMapCenterChanged(other)

        assertNull(process.store.weatherBasisCenter())
        assertNull(process.store.alarmBasisCenter())
        assertEquals(chosen.latitude, dataStore.data.first()[LocationConsentKeys.MAP_CENTER_LATITUDE]!!, 0.0)
    }

    @Test
    fun `the start position shifted by the map padding is not stored until the user moves the map`() = runBlocking {
        val dataStore = testPreferencesDataStore(folder.root)
        val process = Process(dataStore)
        val shiftedStart = Coordinate(MapFallbackCenter.latitude - 0.003, MapFallbackCenter.longitude)

        process.store.onMapCenterChanged(shiftedStart, movedFromAppStart = false)
        assertEquals(shiftedStart, process.store.weatherBasisCenter())
        assertNull(process.store.alarmBasisCenter())

        process.store.onMapCenterChanged(chosen, movedFromAppStart = true)
        assertEquals(chosen, process.store.alarmBasisCenter())
    }

    @Test
    fun `a gesture, a content move or the location button leaves the app start position`() {
        val tracker = MapCameraMoveTracker()
        assertFalse(tracker.movedFromAppStart)

        // 시작 위치로 옮기는 앱 이동, 지도 여백, 확대·축소 버튼, SDK 추적 이동은 시작 위치를 벗어난 것이 아니다.
        tracker.onCameraChange(CameraUpdate.REASON_DEVELOPER)
        tracker.onCameraChange(CameraUpdate.REASON_CONTENT_PADDING)
        tracker.onCameraChange(CameraUpdate.REASON_CONTROL)
        tracker.onCameraChange(CameraUpdate.REASON_LOCATION)
        assertFalse(tracker.movedFromAppStart)

        // 도형 포커스처럼 이용자 콘텐츠로 옮긴 이동
        tracker.beforeContentMove(chosen)
        assertTrue(tracker.movedFromAppStart)

        val gesture = MapCameraMoveTracker()
        gesture.onCameraChange(CameraUpdate.REASON_GESTURE)
        assertTrue(gesture.movedFromAppStart)

        // '내 위치' 버튼으로 옮긴 경우도 이용자가 옮긴 것이다(D-115).
        val button = MapCameraMoveTracker()
        button.beforeContentMove(chosen, MapCenterOrigin.LOCATION_BUTTON)
        assertTrue(button.movedFromAppStart)
    }

    @Test
    fun `a shape move stores the shape coordinate instead of the offset camera center`() {
        val tracker = MapCameraMoveTracker()
        val offsetCamera = Coordinate(chosen.latitude - 0.004, chosen.longitude)

        tracker.beforeContentMove(chosen)
        assertEquals(chosen, tracker.settledCenter(offsetCamera))
        assertEquals(MapCenterOrigin.USER, tracker.settledOrigin(chosen))

        // 확대·축소 버튼은 기준을 바꾸지 않는다.
        tracker.onCameraChange(CameraUpdate.REASON_CONTROL)
        assertEquals(chosen, tracker.settledCenter(offsetCamera))

        // 손으로 다시 옮기면 카메라 중심이다.
        tracker.onCameraChange(CameraUpdate.REASON_GESTURE)
        assertEquals(other, tracker.settledCenter(other))
    }

    @Test
    fun `a pinch near the location button center keeps the button origin and a far move does not`() {
        val tracker = MapCameraMoveTracker()
        tracker.beforeContentMove(chosen, MapCenterOrigin.LOCATION_BUTTON)
        assertEquals(chosen, tracker.settledCenter(Coordinate(chosen.latitude - 0.004, chosen.longitude)))
        assertEquals(MapCenterOrigin.LOCATION_BUTTON, tracker.settledOrigin(chosen))

        // 핀치·회전으로 조금(약 300m) 밀린 중심은 여전히 버튼 출처다.
        tracker.onCameraChange(CameraUpdate.REASON_GESTURE)
        val pinched = Coordinate(chosen.latitude + 0.0027, chosen.longitude)
        assertEquals(pinched, tracker.settledCenter(pinched))
        assertEquals(MapCenterOrigin.LOCATION_BUTTON, tracker.settledOrigin(pinched))

        // 멀리 옮기면 손으로 옮긴 중심이고, 다시 가까이 와도 손으로 옮긴 중심이다.
        assertEquals(MapCenterOrigin.USER, tracker.settledOrigin(other))
        assertEquals(MapCenterOrigin.USER, tracker.settledOrigin(pinched))
        assertFalse(isNearLocationButtonCenter(Coordinate(chosen.latitude + 0.01, chosen.longitude), chosen))
    }

    @Test
    fun `the location button center is stored apart and a hand move replaces it`() = runBlocking {
        val dataStore = testPreferencesDataStore(folder.root)
        val process = Process(dataStore)
        process.store.onMapCenterChanged(chosen)

        process.store.onMapCenterChanged(other, origin = MapCenterOrigin.LOCATION_BUTTON)

        // 나안(지금): 버튼 중심도 기준이다. 손·도형 중심은 남아 있다.
        assertEquals(other, process.store.weatherBasisCenter())
        assertEquals(other, process.store.alarmBasisCenter())
        assertEquals(other, Process(dataStore).store.lastViewedCenter())
        assertEquals(chosen.latitude, dataStore.data.first()[LocationConsentKeys.MAP_CENTER_LATITUDE]!!, 0.0)

        // 손으로 옮기면 버튼 중심은 지운다.
        val moved = Coordinate(36.35, 127.38)
        process.store.onMapCenterChanged(moved)
        assertNull(dataStore.data.first()[LocationConsentKeys.BUTTON_MAP_CENTER_LATITUDE])
        assertEquals(moved, process.store.alarmBasisCenter())
    }

    @Test
    fun `with the consent policy a button center is used only with P2 and permission and is cleared otherwise`() = runBlocking {
        val dataStore = testPreferencesDataStore(folder.root)
        var granted = true
        val policy = LocationButtonPolicy(
            LocationButtonVisibility.WEATHER_CONSENT_ONLY,
            buttonCenterNeedsWeatherConsent = true,
            buttonCenterWhenPermissionOff = ButtonCenterWhenPermissionOff.DELETE,
        )
        val consent = LocationConsentRepository(dataStore)
        val store = MapCenterStore(dataStore, MapCenterBlock(), LocationPermissionStatus { granted }, policy)
        store.onMapCenterChanged(chosen)

        // P2가 없으면 버튼 중심은 쓰지도 저장하지도 않는다.
        consent.submitConsent(setOf(LocationPurpose.CURRENT_LOCATION), ageConfirmed = true)
        store.onMapCenterChanged(other, origin = MapCenterOrigin.LOCATION_BUTTON)
        assertEquals(chosen, store.weatherBasisCenter())
        assertNull(dataStore.data.first()[LocationConsentKeys.BUTTON_MAP_CENTER_LATITUDE])

        // P2와 권한이 있으면 쓴다.
        consent.submitConsent(setOf(LocationPurpose.CURRENT_LOCATION, LocationPurpose.WEATHER_AND_SUN), ageConfirmed = true)
        store.onMapCenterChanged(other, origin = MapCenterOrigin.LOCATION_BUTTON)
        assertEquals(other, store.weatherBasisCenter())
        assertEquals(other, store.alarmBasisCenter())

        // 권한을 끄면 버튼 중심을 지우고 직전의 손·도형 중심으로 돌아간다.
        granted = false
        assertEquals(chosen, store.weatherBasisCenter())
        assertEquals(chosen, store.alarmBasisCenter())
        assertNull(dataStore.data.first()[LocationConsentKeys.BUTTON_MAP_CENTER_LATITUDE])

        // P2를 철회해도 같다. 손·도형 중심이 없으면 광화문이다.
        granted = true
        val fresh = testPreferencesDataStore(folder.newFolder())
        val freshConsent = LocationConsentRepository(fresh)
        val freshStore = MapCenterStore(fresh, MapCenterBlock(), LocationPermissionStatus { true }, policy)
        freshConsent.submitConsent(setOf(LocationPurpose.CURRENT_LOCATION, LocationPurpose.WEATHER_AND_SUN), ageConfirmed = true)
        freshStore.onMapCenterChanged(other, origin = MapCenterOrigin.LOCATION_BUTTON)
        assertEquals(other, freshStore.alarmBasisCenter())
        freshConsent.withdraw(LocationPurpose.WEATHER_AND_SUN)
        assertNull(freshStore.alarmBasisCenter())
        assertEquals(MapFallbackCenter, freshStore.weatherBasisCenter())
        assertNull(fresh.data.first()[LocationConsentKeys.BUTTON_MAP_CENTER_LATITUDE])
    }

    @Test
    fun `with the consent policy turning off only the OS permission keeps the button center unused`() = runBlocking {
        val dataStore = testPreferencesDataStore(folder.root)
        var granted = true
        val policy = LocationButtonPolicy(LocationButtonVisibility.WEATHER_CONSENT_ONLY, buttonCenterNeedsWeatherConsent = true)
        val consent = LocationConsentRepository(dataStore)
        val store = MapCenterStore(dataStore, MapCenterBlock(), LocationPermissionStatus { granted }, policy)
        consent.submitConsent(setOf(LocationPurpose.CURRENT_LOCATION, LocationPurpose.WEATHER_AND_SUN), ageConfirmed = true)
        store.onMapCenterChanged(chosen)
        store.onMapCenterChanged(other, origin = MapCenterOrigin.LOCATION_BUTTON)

        // 권한만 끄면 버튼 중심은 남겨 두고 쓰지 않는다.
        granted = false
        assertEquals(chosen, store.weatherBasisCenter())
        assertEquals(chosen, store.alarmBasisCenter())
        assertEquals(other.latitude, dataStore.data.first()[LocationConsentKeys.BUTTON_MAP_CENTER_LATITUDE]!!, 0.0)

        // 권한을 다시 켜면 다시 쓴다.
        granted = true
        assertEquals(other, store.alarmBasisCenter())
    }

    @Test
    fun `withdrawing P1 or P2 always removes the button center and keeps the hand or shape center`() = runBlocking {
        for (purpose in listOf(LocationPurpose.CURRENT_LOCATION, LocationPurpose.WEATHER_AND_SUN)) {
            val dataStore = testPreferencesDataStore(folder.newFolder())
            val process = Process(dataStore)
            process.consent.submitConsent(
                setOf(LocationPurpose.CURRENT_LOCATION, LocationPurpose.WEATHER_AND_SUN),
                ageConfirmed = true,
            )
            process.store.onMapCenterChanged(chosen)
            process.store.onMapCenterChanged(other, origin = MapCenterOrigin.LOCATION_BUTTON)
            assertEquals(other.latitude, dataStore.data.first()[LocationConsentKeys.BUTTON_MAP_CENTER_LATITUDE]!!, 0.0)

            process.consent.withdraw(purpose)

            val stored = dataStore.data.first()
            assertNull("$purpose", stored[LocationConsentKeys.BUTTON_MAP_CENTER_LATITUDE])
            assertNull("$purpose", stored[LocationConsentKeys.BUTTON_MAP_CENTER_LONGITUDE])
            assertEquals("$purpose", chosen.latitude, stored[LocationConsentKeys.MAP_CENTER_LATITUDE]!!, 0.0)
            assertEquals("$purpose", chosen, Process(dataStore).store.alarmBasisCenter())
        }
    }

    @Test
    fun `the default policy keeps the D-115 behavior`() {
        val policy = LocationButtonPolicy()
        assertEquals(LocationButtonVisibility.ALWAYS, policy.visibility)
        assertFalse(policy.buttonCenterNeedsWeatherConsent)
        assertEquals(ButtonCenterWhenPermissionOff.KEEP_UNUSED, policy.buttonCenterWhenPermissionOff)
    }

    @Test
    fun `the first map position is Gwanghwamun and the shape fallback is unchanged`() {
        assertEquals(MapDefaultSeoulLatitude, MapFallbackCenter.latitude, 0.0)
        assertEquals(MapDefaultSeoulLongitude, MapFallbackCenter.longitude, 0.0)
        assertTrue(isAppStartCenter(Coordinate(MapDefaultSeoulLatitude, MapDefaultSeoulLongitude)))
        assertFalse(isAppStartCenter(Coordinate(MapCreateShapeFallbackLatitude, MapCreateShapeFallbackLongitude)))
        // 핀치로 조금 움직인 중심(약 9m)은 앱이 정한 시작 위치가 아니다.
        assertFalse(isAppStartCenter(Coordinate(MapDefaultSeoulLatitude + 0.00008, MapDefaultSeoulLongitude)))
    }

    /** 앱이 스스로 카메라를 기기 위치로 옮기는 코드가 다시 들어오지 않게 지도 화면 소스를 검사한다. */
    @Test
    fun `the map screen never moves the camera to the device location by itself`() {
        val root = listOf("src/main/java", "app/src/main/java")
            .map { java.io.File(java.io.File(requireNotNull(System.getProperty("user.dir"))), it) }
            .first { it.isDirectory }
        val mapDir = java.io.File(root, "com/ScienceFiction/DronePassAndroid/feature/map")
        val sources = mapDir.walkTopDown().filter { it.extension == "kt" }.associate { it.name to it.readText() }
        val forbidden = listOf(
            "lastLocation",
            "getCurrentLocation",
            "getFusedLocationProviderClient",
            "LocationTrackingMode.Follow",
            "LocationTrackingMode.Face",
            // SDK '내 위치' 버튼(누를 때마다 따라가기·나침반 모드)은 켜지 않는다.
            "isLocationButtonEnabled = true",
        )
        sources.forEach { (name, text) ->
            forbidden.forEach { token -> assertFalse("$name: $token", text.contains(token)) }
        }
        val screen = requireNotNull(sources["MapScreen.kt"])
        // 추적은 한 곳에서 NoFollow(위치 점만 표시)로 켠다.
        assertEquals(1, Regex("""setupLocationTracking\(map""").findAll(screen).count())
        assertEquals(1, Regex("""locationTrackingMode = MapInitialLocationTrackingMode""").findAll(screen).count())
        // 첫 카메라는 위치 동의와 관계없이 저장된 중심 → 광화문이다.
        val initial = screen.substringAfter("var initialCameraResolved").substringBefore("LaunchedEffect(locationUsable")
        assertTrue(initial.contains("viewModel.initialMapCenter()"))
        assertFalse(initial.contains("locationAllowed"))
        // '내 위치' 버튼은 기기 위치를 한 번 읽어 한 번만 옮긴다.
        val viewModel = requireNotNull(sources["MapViewModel.kt"])
        val buttonMove = viewModel.substringAfter("fun moveCameraToDeviceLocation()").substringBefore("\n    }\n")
        assertTrue(buttonMove.contains("deviceLocationReader.read("))
        assertTrue(buttonMove.contains("MapCenterOrigin.LOCATION_BUTTON"))
    }

    /** D-117: 화면 날씨·일출/일몰은 위치 동의와 관계없이 지도 중심이다. 화면은 기기 위치를 읽지 않는다. */
    @Test
    fun `the weather screen never reads the device location`() {
        val root = listOf("src/main/java", "app/src/main/java")
            .map { java.io.File(java.io.File(requireNotNull(System.getProperty("user.dir"))), it) }
            .first { it.isDirectory }
        val weather = java.io.File(root, "com/ScienceFiction/DronePassAndroid/feature/weather/WeatherViewModel.kt").readText()
        assertFalse(weather.contains("DeviceLocationReader"))
        assertFalse(weather.contains("WeatherRequestSource.DEVICE"))
        val fetch = weather.substringAfter("private suspend fun fetchCurrentLocationAndWeather").substringBefore("\n    }\n")
        assertTrue(fetch.contains("mapCenterStore.weatherBasisCenter()"))
    }

    private class FailingDataStore : DataStore<Preferences> {
        override val data: Flow<Preferences> = flow { throw IOException("unreadable") }
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            throw IOException("unwritable")
    }
}
