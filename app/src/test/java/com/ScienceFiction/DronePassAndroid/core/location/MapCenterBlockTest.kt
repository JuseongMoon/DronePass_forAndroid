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
        // 저장 규칙 자체를 보는 시험이라 동의 조건이 없는 정책(나안)으로 둔다. D-118 기본(가1)은 따로 본다.
        val store = MapCenterStore(dataStore, block, LocationPermissionStatus { true }, LocationButtonPolicy(LocationButtonVisibility.CURRENT_LOCATION_CONSENT, false))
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
        assertEquals(MapCenterOrigin.USER, tracker.settledOrigin)

        // 확대·축소 버튼은 기준을 바꾸지 않는다.
        tracker.onCameraChange(CameraUpdate.REASON_CONTROL)
        assertEquals(chosen, tracker.settledCenter(offsetCamera))

        // 손으로 다시 옮기면 카메라 중심이다.
        tracker.onCameraChange(CameraUpdate.REASON_GESTURE)
        assertEquals(other, tracker.settledCenter(other))
    }

    @Test
    fun `only the untouched center right after the location button is a button center`() {
        val tracker = MapCameraMoveTracker()
        tracker.beforeContentMove(chosen, MapCenterOrigin.LOCATION_BUTTON)
        assertEquals(chosen, tracker.settledCenter(Coordinate(chosen.latitude - 0.004, chosen.longitude)))
        assertEquals(MapCenterOrigin.LOCATION_BUTTON, tracker.settledOrigin)

        // 확대·축소 버튼은 출처를 바꾸지 않는다.
        tracker.onCameraChange(CameraUpdate.REASON_CONTROL)
        assertEquals(MapCenterOrigin.LOCATION_BUTTON, tracker.settledOrigin)

        // 손으로 옮기면(핀치 포함, 거리와 관계없이) 바로 손 출처다(J-9 3-2).
        tracker.onCameraChange(CameraUpdate.REASON_GESTURE)
        assertEquals(MapCenterOrigin.USER, tracker.settledOrigin)

        // 도형으로 옮겨도 손·도형 출처다.
        tracker.beforeContentMove(chosen, MapCenterOrigin.LOCATION_BUTTON)
        tracker.beforeContentMove(other)
        assertEquals(MapCenterOrigin.USER, tracker.settledOrigin)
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
    fun `with OS permission off the button center is kept but used neither for weather, alarms nor the start position`() = runBlocking {
        for (needsConsent in listOf(false, true)) {
            val dataStore = testPreferencesDataStore(folder.newFolder())
            var granted = true
            val policy = LocationButtonPolicy(LocationButtonVisibility.CURRENT_LOCATION_CONSENT, buttonCenterNeedsWeatherConsent = needsConsent)
            val consent = LocationConsentRepository(dataStore)
            val store = MapCenterStore(dataStore, MapCenterBlock(), LocationPermissionStatus { granted }, policy)
            consent.submitConsent(setOf(LocationPurpose.CURRENT_LOCATION, LocationPurpose.WEATHER_AND_SUN), ageConfirmed = true)
            store.onMapCenterChanged(chosen)
            store.onMapCenterChanged(other, origin = MapCenterOrigin.LOCATION_BUTTON)
            assertEquals("$needsConsent", other, store.alarmBasisCenter())

            // 권한만 끈다(일시 중지): 값은 남고, 알림·다시 열 때의 시작 위치로 쓰지 않는다.
            granted = false
            val next = MapCenterStore(dataStore, MapCenterBlock(), LocationPermissionStatus { granted }, policy)
            assertEquals("$needsConsent", chosen, next.alarmBasisCenter())
            assertEquals("$needsConsent", chosen, next.lastViewedCenter())
            assertEquals("$needsConsent", chosen, next.weatherBasisCenter())
            assertEquals("$needsConsent", other.latitude, dataStore.data.first()[LocationConsentKeys.BUTTON_MAP_CENTER_LATITUDE]!!, 0.0)
            // 끈 순간 화면에 남은 카메라(그 자리 날씨)는 막지 않는다(J-9 3-2).
            assertEquals("$needsConsent", other, store.weatherBasisCenter())

            // 권한을 다시 켜면 다시 쓴다.
            granted = true
            assertEquals("$needsConsent", other, next.alarmBasisCenter())
            assertEquals("$needsConsent", other, next.lastViewedCenter())
        }
    }

    @Test
    fun `with OS permission off and no hand or shape center the start position is Gwanghwamun`() = runBlocking {
        val dataStore = testPreferencesDataStore(folder.root)
        var granted = true
        val store = MapCenterStore(dataStore, MapCenterBlock(), LocationPermissionStatus { granted })
        store.onMapCenterChanged(other, origin = MapCenterOrigin.LOCATION_BUTTON)

        granted = false
        val next = MapCenterStore(dataStore, MapCenterBlock(), LocationPermissionStatus { granted })
        assertNull(next.lastViewedCenter())
        assertNull(next.alarmBasisCenter())
        assertEquals(MapFallbackCenter, next.weatherBasisCenter())
    }

    @Test
    fun `with the Ga1 policy a button center needs P1, P2 and the permission`() = runBlocking {
        val dataStore = testPreferencesDataStore(folder.root)
        val policy = LocationButtonPolicy(LocationButtonVisibility.WEATHER_CONSENT_ONLY, buttonCenterNeedsWeatherConsent = true)
        val consent = LocationConsentRepository(dataStore)
        val store = MapCenterStore(dataStore, MapCenterBlock(), LocationPermissionStatus { true }, policy)
        store.onMapCenterChanged(chosen)

        // P2가 없으면 버튼 중심은 저장하지 않는다.
        consent.submitConsent(setOf(LocationPurpose.CURRENT_LOCATION), ageConfirmed = true)
        store.onMapCenterChanged(other, origin = MapCenterOrigin.LOCATION_BUTTON)
        assertEquals(chosen, store.alarmBasisCenter())
        assertNull(dataStore.data.first()[LocationConsentKeys.BUTTON_MAP_CENTER_LATITUDE])

        // P1·P2·권한이 모두 있으면 쓴다.
        consent.submitConsent(setOf(LocationPurpose.CURRENT_LOCATION, LocationPurpose.WEATHER_AND_SUN), ageConfirmed = true)
        store.onMapCenterChanged(other, origin = MapCenterOrigin.LOCATION_BUTTON)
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
    fun `the default policy is Ga1 of D-118`() {
        val policy = LocationButtonPolicy()
        assertEquals(LocationButtonVisibility.WEATHER_CONSENT_ONLY, policy.visibility)
        assertTrue(policy.buttonCenterNeedsWeatherConsent)
    }

    @Test
    fun `a button center basis is marked so its weather is recorded as P2`() = runBlocking {
        val dataStore = testPreferencesDataStore(folder.root)
        val consent = LocationConsentRepository(dataStore)
        val store = MapCenterStore(dataStore, MapCenterBlock(), LocationPermissionStatus { true })
        consent.submitConsent(setOf(LocationPurpose.CURRENT_LOCATION, LocationPurpose.WEATHER_AND_SUN), ageConfirmed = true)

        store.onMapCenterChanged(chosen)
        assertFalse(requireNotNull(store.weatherBasis()).fromLocationButton)
        store.onMapCenterChanged(other, origin = MapCenterOrigin.LOCATION_BUTTON)
        assertEquals(MapWeatherBasis(other, fromLocationButton = true), store.weatherBasis())
        assertTrue(store.isLocationButtonCenterRecordable())
        // 새 프로세스(화면 중심 없음)에서도 저장된 버튼 중심이면 버튼 출처다.
        val next = MapCenterStore(dataStore, MapCenterBlock(), LocationPermissionStatus { true })
        assertEquals(MapWeatherBasis(other, fromLocationButton = true), next.weatherBasis())
        // 손으로 옮기면 손 출처다.
        store.onMapCenterChanged(chosen)
        assertFalse(requireNotNull(store.weatherBasis()).fromLocationButton)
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

    /**
     * regulatory 4-6(위치정보법 제23조①, 목적 달성 시 파기): 손이나 도형으로 옮겨 새 시작 위치가 저장되면 보관 중인
     * 버튼 위치를 지운다. 권한을 끈 동안 옮긴 경우도 같다.
     * 버튼 → 권한 끔 → 손(또는 도형) 이동 → 재시작 → 권한 다시 켬 → 버튼 위치는 없고 손(도형) 위치에서 시작.
     */
    @Test
    fun `a hand or shape move while the permission is off discards the kept button center`() = runBlocking {
        val handCenter = Coordinate(36.35, 127.38)
        for (label in listOf("hand", "shape")) {
            val dataStore = testPreferencesDataStore(folder.newFolder())
            val consent = LocationConsentRepository(dataStore)
            consent.submitConsent(setOf(LocationPurpose.CURRENT_LOCATION, LocationPurpose.WEATHER_AND_SUN), ageConfirmed = true)
            var granted = true
            MapCenterStore(dataStore, MapCenterBlock(), LocationPermissionStatus { granted }).apply {
                onMapCenterChanged(chosen)
                onMapCenterChanged(other, origin = MapCenterOrigin.LOCATION_BUTTON)
            }
            assertEquals(label, other.latitude, dataStore.data.first()[LocationConsentKeys.BUTTON_MAP_CENTER_LATITUDE]!!, 0.0)

            // 권한을 끈 채 다시 연 실행에서 손(또는 도형)으로 옮긴다. 손·도형 이동의 출처는 USER 다.
            granted = false
            val pausedRun = MapCenterStore(dataStore, MapCenterBlock(), LocationPermissionStatus { granted })
            val tracker = MapCameraMoveTracker()
            if (label == "hand") tracker.onCameraChange(CameraUpdate.REASON_GESTURE) else tracker.beforeContentMove(handCenter)
            assertEquals(label, MapCenterOrigin.USER, tracker.settledOrigin)
            pausedRun.onMapCenterChanged(handCenter, tracker.movedFromAppStart, tracker.settledOrigin)

            // 버튼 위치는 그때 지워진다.
            assertNull(label, dataStore.data.first()[LocationConsentKeys.BUTTON_MAP_CENTER_LATITUDE])
            assertNull(label, dataStore.data.first()[LocationConsentKeys.BUTTON_MAP_CENTER_LONGITUDE])

            // 재시작한 뒤 권한을 다시 켜도 버튼 위치는 돌아오지 않고, 손(도형) 위치에서 시작한다.
            granted = true
            val next = MapCenterStore(dataStore, MapCenterBlock(), LocationPermissionStatus { granted })
            assertEquals(label, handCenter, next.lastViewedCenter())
            assertEquals(label, handCenter, next.alarmBasisCenter())
            assertEquals(label, MapWeatherBasis(handCenter, fromLocationButton = false), next.weatherBasis())
        }
    }

    @Test
    fun `a hand move onto the app start point discards the button center without storing the start point`() = runBlocking {
        val dataStore = testPreferencesDataStore(folder.root)
        val consent = LocationConsentRepository(dataStore)
        consent.submitConsent(setOf(LocationPurpose.CURRENT_LOCATION, LocationPurpose.WEATHER_AND_SUN), ageConfirmed = true)
        val store = MapCenterStore(dataStore, MapCenterBlock(), LocationPermissionStatus { true })
        store.onMapCenterChanged(other, origin = MapCenterOrigin.LOCATION_BUTTON)

        // 앱이 카메라를 시작 위치에 둔 것(이용자가 옮기지 않음)은 버튼 위치를 지우지 않는다.
        store.onMapCenterChanged(MapFallbackCenter, movedFromAppStart = false)
        assertEquals(other.latitude, dataStore.data.first()[LocationConsentKeys.BUTTON_MAP_CENTER_LATITUDE]!!, 0.0)

        // 손으로 광화문 그 점에 옮기면: 시작 위치로는 저장하지 않고, 버튼 위치는 지운다.
        store.onMapCenterChanged(MapFallbackCenter, movedFromAppStart = true, origin = MapCenterOrigin.USER)
        val stored = dataStore.data.first()
        assertNull(stored[LocationConsentKeys.BUTTON_MAP_CENTER_LATITUDE])
        assertNull(stored[LocationConsentKeys.BUTTON_MAP_CENTER_LONGITUDE])
        assertNull(stored[LocationConsentKeys.MAP_CENTER_LATITUDE])
        val next = MapCenterStore(dataStore, MapCenterBlock(), LocationPermissionStatus { true })
        assertNull(next.lastViewedCenter())
        assertEquals(MapWeatherBasis(MapFallbackCenter, fromLocationButton = false), next.weatherBasis())
    }

    /**
     * regulatory 4-7: 로그아웃·탈퇴(같은 정리 함수)는 지도 시작 위치(손·도형, 버튼)를 지운다.
     * 알림용 위치, 위치 동의 상태, 위치 이용 기록은 남긴다.
     */
    @Test
    fun `logout or account deletion removes the map start keys and keeps alarm location, consent and records`() = runBlocking {
        val dataStore = testPreferencesDataStore(folder.root)
        val consent = LocationConsentRepository(dataStore)
        consent.submitConsent(setOf(LocationPurpose.CURRENT_LOCATION, LocationPurpose.WEATHER_AND_SUN), ageConfirmed = true)
        assertTrue(consent.recordUsage(LocationUsage(LocationUsagePurpose.WEATHER, LocationRecipient.WEATHERKIT_VIA_SERVER)))
        dataStore.edit {
            it[com.ScienceFiction.DronePassAndroid.core.data.UserLocationKeys.KEY_LAST_LATITUDE] = 35.18
            it[com.ScienceFiction.DronePassAndroid.core.data.UserLocationKeys.KEY_LAST_LONGITUDE] = 129.08
        }
        MapCenterStore(dataStore, MapCenterBlock(), LocationPermissionStatus { true }).apply {
            onMapCenterChanged(chosen)
            onMapCenterChanged(other, origin = MapCenterOrigin.LOCATION_BUTTON)
        }
        val recordsBefore = consent.usageRecords.first()

        // AccountSessionFlows.wipeDeviceAccountData 가 하는 것과 같은 정리
        dataStore.edit { preferences ->
            com.ScienceFiction.DronePassAndroid.core.account.DEVICE_ACCOUNT_DATA_PREFERENCE_KEYS.forEach { preferences.remove(it) }
        }

        val stored = dataStore.data.first()
        assertNull(stored[LocationConsentKeys.MAP_CENTER_LATITUDE])
        assertNull(stored[LocationConsentKeys.MAP_CENTER_LONGITUDE])
        assertNull(stored[LocationConsentKeys.BUTTON_MAP_CENTER_LATITUDE])
        assertNull(stored[LocationConsentKeys.BUTTON_MAP_CENTER_LONGITUDE])
        // 다음 실행은 광화문에서 시작한다.
        val next = MapCenterStore(dataStore, MapCenterBlock(), LocationPermissionStatus { true })
        assertNull(next.lastViewedCenter())
        assertEquals(MapWeatherBasis(MapFallbackCenter, fromLocationButton = false), next.weatherBasis())
        // 남는 것: 알림용 위치, 동의 상태, 이용 기록
        assertEquals(35.18, stored[com.ScienceFiction.DronePassAndroid.core.data.UserLocationKeys.KEY_LAST_LATITUDE]!!, 0.0)
        assertTrue(consent.isAllowed(LocationPurpose.CURRENT_LOCATION))
        assertTrue(consent.isAllowed(LocationPurpose.WEATHER_AND_SUN))
        assertEquals(recordsBefore, consent.usageRecords.first())
        assertTrue(recordsBefore.isNotEmpty())
    }

    /**
     * 시나리오 5-5(regulatory 4-2): 같은 실행 중 권한을 다시 허용해도 카메라를 옮기지 않고, 화면 기준을 버튼 값으로 바꾸지
     * 않는다(보이는 중심 그대로). 버튼 값은 다음 실행의 시작 위치와 알림 기준으로만 돌아온다.
     */
    @Test
    fun `granting the permission again in the same run keeps the visible center and does not move the camera`() = runBlocking {
        val dataStore = testPreferencesDataStore(folder.root)
        val consent = LocationConsentRepository(dataStore)
        consent.submitConsent(setOf(LocationPurpose.CURRENT_LOCATION, LocationPurpose.WEATHER_AND_SUN), ageConfirmed = true)
        var granted = true
        MapCenterStore(dataStore, MapCenterBlock(), LocationPermissionStatus { granted }).apply {
            onMapCenterChanged(chosen)
            onMapCenterChanged(other, origin = MapCenterOrigin.LOCATION_BUTTON)
        }

        // 권한을 끈 채 다시 연 실행: 손·도형 중심에서 시작해 화면에 그 중심이 보인다.
        granted = false
        val run = MapCenterStore(dataStore, MapCenterBlock(), LocationPermissionStatus { granted })
        assertEquals(chosen, run.lastViewedCenter())
        run.onMapCenterChanged(chosen, movedFromAppStart = false)

        // 같은 실행 중 권한을 다시 허용: 화면 기준은 보이는 중심 그대로(버튼 값 아님).
        granted = true
        assertEquals(MapWeatherBasis(chosen, fromLocationButton = false), run.weatherBasis())
        // 다음 실행부터 버튼 위치에서 시작한다.
        assertEquals(other, MapCenterStore(dataStore, MapCenterBlock(), LocationPermissionStatus { true }).lastViewedCenter())

        // 카메라: 권한·동의를 받은 직후 경로에는 카메라를 옮기는 호출이 없다.
        val root = listOf("src/main/java", "app/src/main/java")
            .map { java.io.File(java.io.File(requireNotNull(System.getProperty("user.dir"))), it) }
            .first { it.isDirectory }
        val screen = java.io.File(root, "com/ScienceFiction/DronePassAndroid/feature/map/MapScreen.kt").readText()
        val permissionEffect = screen.substringAfter("LaunchedEffect(locationPermissionGranted) {").substringBefore("\n    }\n")
        val trackingEffect = screen.substringAfter("LaunchedEffect(locationUsable, mapReady) {").substringBefore("\n    }\n")
        val initialEffect = screen.substringAfter("var initialCameraResolved").substringBefore("LaunchedEffect(locationUsable")
        for (block in listOf(permissionEffect, trackingEffect)) {
            assertFalse(block.contains("cameraPosition"))
            assertFalse(block.contains("moveCamera"))
            assertFalse(block.contains("moveCameraTo"))
        }
        // 첫 카메라는 지도를 만든 뒤 한 번뿐이다(권한을 받아도 다시 정하지 않는다).
        assertTrue(initialEffect.contains("if (!mapReady || initialCameraResolved) return@LaunchedEffect"))
        assertTrue(initialEffect.contains("LaunchedEffect(mapReady) {"))
    }

    /**
     * D-118: 화면 날씨가 기기 위치를 읽는 것은 화면 기준 스위치가 꺼져 있고 P2 동의와 권한이 있을 때뿐이다.
     * 그 밖에는 지도 화면 위치이고, 기기 위치 기준일 때는 지도를 옮겨도 다시 받지 않는다.
     */
    @Test
    fun `the weather screen reads the device location only for P2 users while the switch is off`() {
        val root = listOf("src/main/java", "app/src/main/java")
            .map { java.io.File(java.io.File(requireNotNull(System.getProperty("user.dir"))), it) }
            .first { it.isDirectory }
        val weather = java.io.File(root, "com/ScienceFiction/DronePassAndroid/feature/weather/WeatherViewModel.kt").readText()
        assertEquals(1, Regex("""deviceLocationReader\.read\(""").findAll(weather).count())
        val fetch = weather.substringAfter("private suspend fun fetchCurrentLocationAndWeather").substringBefore("\n    }\n")
        val gate = "if (!RemoteFeatureFlags.p2ScreenMapBasisEnabled.value && requestGuard.allows(WeatherRequestSource.DEVICE)) {"
        assertTrue(fetch.indexOf(gate) in 0 until fetch.indexOf("deviceLocationReader.read("))
        assertTrue(fetch.contains("mapCenterStore.weatherBasis()"))
        val settled = weather.substringAfter("fun onMapCenterSettled()").substringBefore("\n    }\n")
        assertTrue(settled.contains("if (basisKind == WeatherBasisKind.DEVICE) return"))
    }

    private class FailingDataStore : DataStore<Preferences> {
        override val data: Flow<Preferences> = flow { throw IOException("unreadable") }
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            throw IOException("unwritable")
    }
}
