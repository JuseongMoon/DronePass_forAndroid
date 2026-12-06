package com.ScienceFiction.DronePassAndroid.core.location

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 기기 위치 읽기 제한 시간(총괄 12/6). 현재 위치를 약 10초까지 기다리고, 넘거나 받지 못하면 마지막 위치를 쓴다.
 * 둘 다 없으면 위치를 확인할 수 없음(E-1)으로 끝낸다. 시간을 넘긴 현재 위치는 늦게 와도 쓰지 않는다.
 */
class DeviceLocationTimeoutTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val current = DeviceLocation(latitude = 35.1796, longitude = 129.0756, accuracyMeters = 5f)
    private val last = DeviceLocation(latitude = 33.4996, longitude = 126.5312, accuracyMeters = 30f)

    @Test
    fun `a current location in time is used`() = runBlocking {
        val result = currentOrLastKnownWithin(200, current = { current }, lastKnown = { last })
        assertEquals(current, result)
    }

    @Test
    fun `a slow current location falls back to the last known one and its late answer is dropped`() = runBlocking {
        var lateAnswerDelivered = false
        val result = currentOrLastKnownWithin(
            timeoutMillis = 50,
            current = {
                delay(2_000)
                lateAnswerDelivered = true
                current
            },
            lastKnown = { last },
        )
        assertEquals(last, result)
        // 제한 시간을 넘긴 요청은 취소되어, 그 뒤로 응답이 돌아오지 않는다.
        delay(100)
        assertFalse(lateAnswerDelivered)
    }

    @Test
    fun `no current location falls back to the last known one`() = runBlocking {
        assertEquals(last, currentOrLastKnownWithin(200, current = { null }, lastKnown = { last }))
    }

    @Test
    fun `neither location ends as unavailable`() = runBlocking {
        assertNull(currentOrLastKnownWithin(50, current = { delay(2_000); current }, lastKnown = { null }))

        // 리더에서는 Unavailable 이 되고, 날씨 화면은 위치를 확인할 수 없음(E-1)으로 끝낸다(기록도 남기지 않는다).
        val repository = LocationConsentRepository(testPreferencesDataStore(folder.root))
        repository.submitConsent(setOf(LocationPurpose.WEATHER_AND_SUN), ageConfirmed = true)
        val reader = DeviceLocationReader(repository, CountingDeviceLocationSource { null })
        val result = reader.read(LocationUsage(LocationUsagePurpose.WEATHER, LocationRecipient.WEATHERKIT_VIA_SERVER))
        assertEquals(DeviceLocationResult.Unavailable, result)
        assertTrue(repository.usageRecords.first().isEmpty())
    }

    @Test
    fun `the fused source waits about ten seconds and cancels the request afterwards`() {
        assertEquals(10_000L, DEVICE_LOCATION_TIMEOUT_MS)
        val root = listOf("src/main/java", "app/src/main/java")
            .map { File(File(requireNotNull(System.getProperty("user.dir"))), it) }
            .first { it.isDirectory }
        val source = File(root, "com/ScienceFiction/DronePassAndroid/core/location/DeviceLocationReader.kt").readText()
        val fused = source.substringAfter("override suspend fun currentOrLastKnown()").substringBefore("\n    }\n")
        assertTrue(fused.contains("currentOrLastKnownWithin("))
        assertTrue(fused.contains("timeoutMillis = DEVICE_LOCATION_TIMEOUT_MS"))
        assertTrue(fused.contains("cancellation.token"))
        assertTrue(fused.substringAfter("} finally {").contains("cancellation.cancel()"))
    }
}
