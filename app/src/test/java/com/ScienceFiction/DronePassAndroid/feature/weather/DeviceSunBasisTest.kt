package com.ScienceFiction.DronePassAndroid.feature.weather

import com.ScienceFiction.DronePassAndroid.core.location.LocationConsentRepository
import com.ScienceFiction.DronePassAndroid.core.location.LocationPurpose
import com.ScienceFiction.DronePassAndroid.core.location.testPreferencesDataStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** D-100: 동의를 철회하면 카드의 해 계산에 기기 위치를 쓰지 않는다. */
class DeviceSunBasisTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val p2 = LocationPurpose.WEATHER_AND_SUN
    private val now = 1_800_000_000_000L

    private fun consent() = LocationConsentRepository(testPreferencesDataStore(folder.root))

    private suspend fun LocationConsentRepository.agree(at: Long) =
        submitConsent(setOf(p2), ageConfirmed = true, nowMillis = at)

    @Test
    fun `device basis needs the same consent and the location permission`() {
        val basis = DeviceSunBasis(51.5, -0.1, consentAtMillis = 10L)
        assertTrue(canUseDeviceBasis(basis, currentConsentAtMillis = 10L, hasLocationPermission = true))
        assertFalse(canUseDeviceBasis(basis, currentConsentAtMillis = 10L, hasLocationPermission = false))
        assertFalse(canUseDeviceBasis(basis, currentConsentAtMillis = null, hasLocationPermission = true))
        assertFalse(canUseDeviceBasis(basis, currentConsentAtMillis = 11L, hasLocationPermission = true))
    }

    @Test
    fun `withdrawing stops using the saved basis without a new weather response`() = runBlocking {
        val consent = consent()
        val holder = DeviceSunBasisHolder { consent.agreedAtNow(p2) }
        consent.agree(now)
        assertTrue(holder.save(51.5, -0.1, holder.consentBeforeRead()!!))
        val saved = holder.basis.value!!
        assertTrue(canUseDeviceBasis(saved, consent.agreedAtNow(p2), hasLocationPermission = true))

        consent.withdraw(p2, nowMillis = now + 1)

        assertFalse(canUseDeviceBasis(saved, consent.agreedAtNow(p2), hasLocationPermission = true))
        holder.clear()
        assertNull(holder.basis.value)
    }

    @Test
    fun `a request started before withdrawal is not saved even after agreeing again`() = runBlocking {
        val consent = consent()
        val holder = DeviceSunBasisHolder { consent.agreedAtNow(p2) }
        consent.agree(now)
        val started = holder.consentBeforeRead()!!

        consent.withdraw(p2, nowMillis = now + 1)
        assertFalse(holder.isCurrent(started))
        assertFalse(holder.save(51.5, -0.1, started))

        consent.agree(now + 2)
        assertFalse(holder.isCurrent(started))
        assertFalse(holder.save(51.5, -0.1, started))
        assertNull(holder.basis.value)

        // 다시 동의한 뒤에 시작한 요청은 쓴다
        assertTrue(holder.save(37.5, 127.0, holder.consentBeforeRead()!!))
        assertEquals(DeviceSunBasis(37.5, 127.0, now + 2), holder.basis.value)
    }

    @Test
    fun `no consent before the read never counts as current`() = runBlocking {
        val consent = consent()
        val holder = DeviceSunBasisHolder { consent.agreedAtNow(p2) }
        assertNull(holder.consentBeforeRead())
        assertFalse(holder.isCurrent(null))
        consent.agree(now)
        assertFalse(holder.isCurrent(null))
    }

    @Test
    fun `clearing coordinates does not add location reads for the time machine forecast`() {
        // 지운 뒤 날씨를 다시 받을 때까지는 위치를 확인하지 않는다
        assertFalse(shouldPrepareTimeMachineWeather(null, awaitsWeatherAfterClear = true) { _, _ -> true })
        // 처음 쓸 때와 좌표가 있을 때는 기존과 같다
        assertTrue(shouldPrepareTimeMachineWeather(null, awaitsWeatherAfterClear = false) { _, _ -> false })
        assertFalse(shouldPrepareTimeMachineWeather(37.5 to 127.0, awaitsWeatherAfterClear = false) { _, _ -> false })
        assertTrue(shouldPrepareTimeMachineWeather(37.5 to 127.0, awaitsWeatherAfterClear = true) { _, _ -> true })
    }
}
