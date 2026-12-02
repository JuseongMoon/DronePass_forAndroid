package com.ScienceFiction.DronePassAndroid.core.location

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.doublePreferencesKey
import com.ScienceFiction.DronePassAndroid.domain.model.Coordinate
import com.ScienceFiction.DronePassAndroid.feature.map.CameraDeviceLocationFollow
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
 * 3.6.7: 이번 프로세스에서 현재 위치 표시(P1)가 한 번이라도 허용되면 지도 중심을 저장하거나 쓰지 않는다.
 * 핀치·회전 뒤 기기 위치와 같은 중심이 날씨 기준이 된 문제(12/1 재현)를 막는다.
 */
class MapCenterBlockTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val chosen = Coordinate(35.1796, 129.0756)
    private val other = Coordinate(33.4996, 126.5312)

    private class Process(dataStore: DataStore<Preferences>) {
        val block = MapCenterBlock()
        val consent = LocationConsentRepository(dataStore, block)
        val store = MapCenterStore(dataStore, block)
    }

    @Test
    fun `without P1 the moved center is stored in the new key and used for weather and alarms`() = runBlocking {
        val process = Process(testPreferencesDataStore(folder.root))

        process.store.onMapCenterChanged(chosen, followsDeviceLocation = false)

        assertEquals(chosen, process.store.weatherBasisCenter())
        assertEquals(chosen, process.store.alarmBasisCenter())
        assertEquals(chosen, process.store.lastViewedCenter())
        assertFalse(process.store.isBlocked)
    }

    @Test
    fun `the app start center is shown but never stored or used for alarms`() = runBlocking {
        val process = Process(testPreferencesDataStore(folder.root))

        assertEquals(MapFallbackCenter, process.store.weatherBasisCenter())
        process.store.onMapCenterChanged(MapFallbackCenter, followsDeviceLocation = false)

        assertEquals(MapFallbackCenter, process.store.weatherBasisCenter())
        assertNull(process.store.alarmBasisCenter())
        assertNull(process.store.lastViewedCenter())
    }

    @Test
    fun `agreeing to P1 blocks before saving and removes the stored center`() = runBlocking {
        val dataStore = testPreferencesDataStore(folder.root)
        val process = Process(dataStore)
        process.store.onMapCenterChanged(chosen, followsDeviceLocation = false)

        process.consent.submitConsent(setOf(LocationPurpose.CURRENT_LOCATION), ageConfirmed = true)

        assertTrue(process.store.isBlocked)
        assertNull(process.store.weatherBasisCenter())
        assertNull(process.store.alarmBasisCenter())
        assertNull(dataStore.data.first()[LocationConsentKeys.MAP_CENTER_LATITUDE])
    }

    @Test
    fun `a pinch while P1 is allowed is neither stored nor used`() = runBlocking {
        val dataStore = testPreferencesDataStore(folder.root)
        val process = Process(dataStore)
        process.consent.submitConsent(setOf(LocationPurpose.CURRENT_LOCATION), ageConfirmed = true)

        // 핀치·회전은 REASON_GESTURE 라 기기 위치를 따라가지 않는 것으로 보인다.
        process.store.onMapCenterChanged(other, followsDeviceLocation = false)

        assertNull(process.store.weatherBasisCenter())
        assertNull(dataStore.data.first()[LocationConsentKeys.MAP_CENTER_LATITUDE])
    }

    @Test
    fun `the block stays after withdrawing P1 or turning it off in the same process`() = runBlocking {
        val dataStore = testPreferencesDataStore(folder.root)
        val process = Process(dataStore)
        process.consent.submitConsent(setOf(LocationPurpose.CURRENT_LOCATION), ageConfirmed = true)
        process.consent.withdraw(LocationPurpose.CURRENT_LOCATION)

        process.store.onMapCenterChanged(other, followsDeviceLocation = false)

        assertTrue(process.store.isBlocked)
        assertNull(process.store.weatherBasisCenter())
        assertNull(process.store.alarmBasisCenter())
        assertNull(dataStore.data.first()[LocationConsentKeys.MAP_CENTER_LATITUDE])
    }

    @Test
    fun `withdrawing P1 blocks even if the store was never asked while P1 was allowed`() = runBlocking {
        val dataStore = testPreferencesDataStore(folder.root)
        Process(dataStore).consent.submitConsent(setOf(LocationPurpose.CURRENT_LOCATION), ageConfirmed = true)

        // 새 프로세스: P1이 허용된 채로 시작해 저장소를 한 번도 부르기 전에 철회한다.
        val process = Process(dataStore)
        process.consent.withdraw(LocationPurpose.CURRENT_LOCATION)
        process.store.onMapCenterChanged(other, followsDeviceLocation = false)

        assertNull(process.store.weatherBasisCenter())
    }

    @Test
    fun `a new process with P1 allowed is blocked from the first read`() = runBlocking {
        val dataStore = testPreferencesDataStore(folder.root)
        Process(dataStore).consent.submitConsent(setOf(LocationPurpose.CURRENT_LOCATION), ageConfirmed = true)

        val process = Process(dataStore)

        assertNull(process.store.weatherBasisCenter())
        assertTrue(process.store.isBlocked)
    }

    @Test
    fun `a new process after P1 was withdrawn starts without the old center`() = runBlocking {
        val dataStore = testPreferencesDataStore(folder.root)
        val first = Process(dataStore)
        first.store.onMapCenterChanged(chosen, followsDeviceLocation = false)
        first.consent.submitConsent(setOf(LocationPurpose.CURRENT_LOCATION), ageConfirmed = true)
        first.consent.withdraw(LocationPurpose.CURRENT_LOCATION)

        val next = Process(dataStore)

        assertFalse(next.store.isBlocked)
        assertNull(next.store.lastViewedCenter())
        assertNull(next.store.alarmBasisCenter())
        assertEquals(MapFallbackCenter, next.store.weatherBasisCenter())
    }

    @Test
    fun `P2 consent alone does not block the map center`() = runBlocking {
        val process = Process(testPreferencesDataStore(folder.root))
        process.consent.submitConsent(setOf(LocationPurpose.WEATHER_AND_SUN), ageConfirmed = true)

        process.store.onMapCenterChanged(chosen, followsDeviceLocation = false)

        assertFalse(process.store.isBlocked)
        assertEquals(chosen, process.store.alarmBasisCenter())
    }

    @Test
    fun `blocking before the camera follows the device keeps later centers out`() = runBlocking {
        val dataStore = testPreferencesDataStore(folder.root)
        val process = Process(dataStore)
        process.store.onMapCenterChanged(chosen, followsDeviceLocation = false)

        process.store.blockForDeviceLocation()
        process.store.onMapCenterChanged(other, followsDeviceLocation = false)

        assertNull(process.store.weatherBasisCenter())
        assertNull(process.store.alarmBasisCenter())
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
    fun `an unreadable consent blocks the map center for the process`() = runBlocking {
        val block = MapCenterBlock()
        val store = MapCenterStore(FailingDataStore(), block)

        assertNull(store.weatherBasisCenter())
        assertFalse(store.isUsable())
        assertTrue(block.isBlocked)
    }

    @Test
    fun `the camera follow tracker blocks when the camera moves to the device location`() {
        var blocked = 0
        val follow = CameraDeviceLocationFollow(onDeviceLocationCamera = { blocked += 1 })

        follow.onCameraChange(CameraUpdate.REASON_GESTURE)
        assertEquals(0, blocked)

        follow.beforeMoveToDeviceLocation()
        assertEquals(1, blocked)

        follow.onCameraChange(CameraUpdate.REASON_LOCATION)
        assertEquals(2, blocked)
        assertTrue(follow.followsDeviceLocation)
    }

    @Test
    fun `the start position shifted by the map padding is not stored until the user moves the map`() = runBlocking {
        val dataStore = testPreferencesDataStore(folder.root)
        val process = Process(dataStore)
        val shiftedStart = Coordinate(MapFallbackCenter.latitude - 0.003, MapFallbackCenter.longitude)

        process.store.onMapCenterChanged(shiftedStart, followsDeviceLocation = false, movedFromAppStart = false)
        assertEquals(shiftedStart, process.store.weatherBasisCenter())
        assertNull(process.store.alarmBasisCenter())

        process.store.onMapCenterChanged(chosen, followsDeviceLocation = false, movedFromAppStart = true)
        assertEquals(chosen, process.store.alarmBasisCenter())
    }

    @Test
    fun `only a gesture or a content move leaves the app start position`() {
        val follow = CameraDeviceLocationFollow()
        assertFalse(follow.movedFromAppStart)

        // 시작 위치로 옮기는 앱 이동, 지도 여백, 확대·축소 버튼, 기기 위치 이동은 시작 위치를 벗어난 것이 아니다.
        follow.onCameraChange(CameraUpdate.REASON_DEVELOPER)
        follow.onCameraChange(CameraUpdate.REASON_CONTENT_PADDING)
        follow.onCameraChange(CameraUpdate.REASON_CONTROL)
        follow.beforeMoveToDeviceLocation()
        follow.onCameraChange(CameraUpdate.REASON_DEVELOPER)
        assertFalse(follow.movedFromAppStart)

        // 도형 포커스처럼 이용자 콘텐츠로 옮긴 이동
        follow.beforeContentMove()
        assertTrue(follow.movedFromAppStart)

        val gesture = CameraDeviceLocationFollow()
        gesture.onCameraChange(CameraUpdate.REASON_GESTURE)
        assertTrue(gesture.movedFromAppStart)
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

    @Test
    fun `the map screen blocks the map center before turning on location tracking`() {
        val root = listOf("src/main/java", "app/src/main/java")
            .map { java.io.File(java.io.File(requireNotNull(System.getProperty("user.dir"))), it) }
            .first { it.isDirectory }
        val screen = java.io.File(root, "com/ScienceFiction/DronePassAndroid/feature/map/MapScreen.kt").readText()
        val tracking = screen.substringAfter("if (locationUsable) {").substringBefore("} else {")
        val block = tracking.indexOf("viewModel.blockMapCenterForDeviceLocation()")
        assertTrue(block >= 0)
        assertTrue(block < tracking.indexOf("isLocationButtonEnabled = true"))
        assertTrue(block < tracking.indexOf("setupLocationTracking("))
        // 다른 곳에서 추적을 켜지 않는다.
        assertEquals(1, Regex("""setupLocationTracking\(map""").findAll(screen).count())
        assertEquals(1, Regex("""locationTrackingMode = MapInitialLocationTrackingMode""").findAll(screen).count())
    }

    private class FailingDataStore : DataStore<Preferences> {
        override val data: Flow<Preferences> = flow { throw IOException("unreadable") }
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            throw IOException("unwritable")
    }
}
