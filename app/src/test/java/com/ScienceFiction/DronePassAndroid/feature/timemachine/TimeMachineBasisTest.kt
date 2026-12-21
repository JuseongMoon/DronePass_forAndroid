package com.ScienceFiction.DronePassAndroid.feature.timemachine

import com.ScienceFiction.DronePassAndroid.core.data.remote.weather.WeatherKitDataSource
import com.ScienceFiction.DronePassAndroid.core.data.remote.weather.WeatherKitResponse
import com.ScienceFiction.DronePassAndroid.core.data.remote.weather.WeatherRequestBlockedException
import com.ScienceFiction.DronePassAndroid.core.data.repository.WeatherRepository
import java.io.File
import java.time.LocalDateTime
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * D-149: 타임머신 예보와 카드의 해 기준은 화면 날씨가 실제로 받은 기준(좌표·출처)과 같다.
 * 그래서 화면 기준 스위치(D-118) 켬·끔, 동의·권한, 지도 중심 규칙(3.6.7·3.6.8)을 그대로 따른다.
 * 위치를 따로 읽지 않고, 지도 카메라 중심으로 대신하지 않으며, 기준의 종류가 바뀌면(철회·권한 끔 포함) 예보를 바로 버린다.
 */
class TimeMachineBasisTest {

    private val main: File = listOf("src/main/java", "app/src/main/java")
        .map { File(File(requireNotNull(System.getProperty("user.dir"))), it) }
        .first { it.isDirectory }
        .resolve("com/ScienceFiction/DronePassAndroid")

    private val weather = File(main, "feature/weather/WeatherViewModel.kt").readText()

    private fun body(source: String, start: String): String = source.substringAfter(start).substringBefore("\n    }\n")

    // --- 저장소: 버리기와 보내기 직전 확인 ---

    @Test
    fun `clearing drops the forecast and a response that was already on its way`() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        var calls = 0
        val repository = WeatherRepository(
            object : WeatherKitDataSource {
                override suspend fun fetch(
                    latitude: Double,
                    longitude: Double,
                    timezone: String,
                    beforeSend: suspend () -> Boolean,
                ): WeatherKitResponse = WeatherKitResponse()

                override suspend fun fetchTimeMachine(
                    latitude: Double,
                    longitude: Double,
                    timezone: String,
                    beforeSend: suspend () -> Boolean,
                ): WeatherKitResponse {
                    calls += 1
                    // 두 번째 요청(버리기 전에 떠난 요청)만 붙잡아 둔다
                    if (calls == 2) {
                        entered.complete(Unit)
                        gate.await()
                    }
                    return WeatherKitResponse()
                }
            },
        )
        val now = 1_000_000L

        // 받은 예보는 버리면 없어지고, 같은 격자·1시간 안이어도 다시 묻는다
        repository.fetchTimeMachineWeather(37.0, 127.0, nowMillis = { now }).getOrThrow()
        assertTrue(repository.timeMachineWeather.value != null)
        repository.clearTimeMachineWeather()
        assertNull(repository.timeMachineWeather.value)
        assertTrue(repository.needsTimeMachineWeather(37.0, 127.0, now))

        // 버리기 전에 떠난 요청의 응답은 남지 않는다(철회 직전에 보낸 기기 좌표 예보)
        val late = async(Dispatchers.Default) {
            repository.fetchTimeMachineWeather(37.0, 127.0, nowMillis = { now })
        }
        entered.await()
        repository.clearTimeMachineWeather()
        gate.complete(Unit)
        late.await().getOrThrow()
        assertNull(repository.timeMachineWeather.value)
    }

    @Test
    fun `a blocked time machine request is not sent and is asked again as soon as the basis allows`() = runBlocking {
        var sent = 0
        val repository = WeatherRepository(
            object : WeatherKitDataSource {
                override suspend fun fetch(
                    latitude: Double,
                    longitude: Double,
                    timezone: String,
                    beforeSend: suspend () -> Boolean,
                ): WeatherKitResponse = WeatherKitResponse()

                override suspend fun fetchTimeMachine(
                    latitude: Double,
                    longitude: Double,
                    timezone: String,
                    beforeSend: suspend () -> Boolean,
                ): WeatherKitResponse {
                    if (!beforeSend()) throw WeatherRequestBlockedException()
                    sent += 1
                    return WeatherKitResponse()
                }
            },
        )
        val now = 1_000_000L

        val failure = repository.fetchTimeMachineWeather(37.0, 127.0, beforeSend = { false }, nowMillis = { now })
            .exceptionOrNull()
        assertTrue(failure is WeatherRequestBlockedException)
        assertEquals(0, sent)
        assertNull(repository.timeMachineWeather.value)
        // 막힌 요청은 1시간 캐시를 잡지 않는다
        assertTrue(repository.needsTimeMachineWeather(37.0, 127.0, now))
        repository.fetchTimeMachineWeather(37.0, 127.0, nowMillis = { now }).getOrThrow()
        assertEquals(1, sent)
    }

    // --- 카드의 해: 기준이 없으면 '--:--' ---

    @Test
    fun `without a screen weather basis the card sun is blank instead of using the map`() {
        val day = LocalDateTime.of(2026, 12, 21, 0, 0).atZone(TimeMachineZone).toInstant().toEpochMilli()
        // 낮 12:00 칸
        val noon = TimeMachineSelection(TimeMachineSlot.dayStart(day), (12 * 60 / TimeMachineSlot.MINUTES).toInt())
        val blank = timeMachineCardValues(noon, null, KpSeries.Empty, KpSeries.Empty, null, null)
        assertEquals("--:--", blank.sunText)
        val seoul = timeMachineCardValues(noon, null, KpSeries.Empty, KpSeries.Empty, 37.5665, 126.978)
        assertNotEquals("--:--", seoul.sunText)
        assertTrue(seoul.sunToSunset)
    }

    @Test
    fun `the map screen never falls back to the camera center for the card sun`() {
        val layers = File(main, "feature/map/MapScreenLayers.kt").readText()
        val cards = layers.substringAfter("val timeMachineCardsState = remember {").substringBefore("val timeMachineCards:")
        assertTrue(cards.contains("val basis = cardSunBasis.value\n"))
        assertFalse(cards.contains("mapCenter()"))
        assertTrue(layers.contains("weatherViewModel.weatherBasisCoordinate()"))
    }

    /** J-10 필수 2, iOS TimeMachineSunSlots: 슬라이더의 일출·일몰 칸도 카드 기준이고 기준이 없으면 비운다(카메라 중심 금지). */
    @Test
    fun `the slider sun slots use the card basis and stay empty without it`() {
        val layers = File(main, "feature/map/MapScreenLayers.kt").readText()
        assertTrue(layers.contains("sunCenter = { cardSunBasis.value },"))
        assertFalse(layers.contains("sunCenter = mapCenter"))
        val views = File(main, "feature/timemachine/TimeMachineViews.kt").readText()
        val slider = views.substringAfter("private fun TimeMachineSlider(").substringBefore("val nowAt")
        assertTrue(slider.contains("sunCenter: () -> Pair<Double, Double>?,"))
        assertTrue(slider.contains("if (center == null) {\n                null to null"))
        // 기준이 바뀌면 다시 계산한다(날짜에만 묶어 두지 않는다)
        assertTrue(slider.contains("val sun by remember {\n        derivedStateOf {"))
    }

    // --- ViewModel: 화면 날씨와 같은 기준 ---

    @Test
    fun `the time machine forecast uses only the basis the screen weather received`() {
        val ensure = body(weather, "fun ensureTimeMachineWeather()")
        assertTrue(ensure.contains("val basis = screenWeatherBasis ?: return"))
        // 위치를 따로 읽거나 지도 중심을 다시 고르지 않는다
        listOf("deviceLocationReader", "mapCenterStore.weatherBasis", "weatherRepository.lastRequested").forEach {
            assertFalse(it, ensure.contains(it))
        }
        // 보내기 직전: 기준이 그대로인지 → 화면 날씨와 같은 확인 → (기기 위치면) 이용 기록
        val send = ensure.substringAfter("beforeSend = {")
        val same = send.indexOf("screenWeatherBasis == basis")
        val guard = send.indexOf("requestGuard.allows(basis.source)")
        val record = send.indexOf("recordTimeMachineUsage(basis)")
        assertTrue(same in 0 until guard && guard < record)

        // 해 기준도 같은 값이다
        assertTrue(weather.contains("fun weatherBasisCoordinate(): Pair<Double, Double>? = screenWeatherBasis?.let"))
    }

    @Test
    fun `the basis is the one the screen request used, for both switch states`() {
        // 스위치 끔 + P2·권한: 기기 위치(출처 DEVICE), 그 밖(스위치 켬 포함): 지도 화면 위치(출처 MAP_CENTER)
        val fetch = body(weather, "private suspend fun fetchCurrentLocationAndWeather")
        assertTrue(fetch.contains("if (!RemoteFeatureFlags.p2ScreenMapBasisEnabled.value && requestGuard.allows(WeatherRequestSource.DEVICE)) {"))
        assertTrue(body(weather, "private suspend fun fetchWeatherForUserLocation").contains("source = WeatherRequestSource.DEVICE,"))
        val mapCenter = body(weather, "private suspend fun fetchWeatherForMapCenter")
        assertTrue(mapCenter.contains("source = WeatherRequestSource.MAP_CENTER,"))
        assertTrue(mapCenter.contains("fromLocationButton = basis.fromLocationButton,"))

        // 기준은 이번 종류의 요청이 성공했을 때만, 그 요청의 좌표·출처로 정한다
        val internal = weather.substringAfter("private suspend fun fetchWeatherInternal(").substringBefore("\n}\n")
        assertEquals(1, Regex("""screenWeatherBasis = ScreenWeatherBasis\(""").findAll(weather).count())
        val generationCheck = internal.indexOf("if (generation != basisGeneration) return")
        val assign = internal.indexOf("screenWeatherBasis = ScreenWeatherBasis(latitude, longitude, source, fromLocationButton)")
        assertTrue(generationCheck in 0 until assign)

        // 스위치가 바뀌면 화면 기준을 다시 정한다(종류가 바뀌면 아래 규칙으로 예보를 버린다)
        val switchWatch = weather.substringAfter("RemoteFeatureFlags.p2ScreenMapBasisEnabled.drop(1).collect {").substringBefore("}")
        assertTrue(switchWatch.contains("fetchCurrentLocationAndWeather()"))
    }

    @Test
    fun `a basis kind change drops the time machine basis and forecast at once`() {
        val apply = body(weather, "private fun applyBasisKind(kind: WeatherBasisKind)")
        assertTrue(apply.contains("screenWeatherBasis = null"))
        assertTrue(apply.contains("weatherRepository.clearTimeMachineWeather()"))
        // 비우기는 종류가 같으면 건너뛰는 확인 뒤, 날씨 값을 비우는 것과 같은 자리에서 한다
        assertTrue(apply.indexOf("if (basisKind == kind) return") < apply.indexOf("screenWeatherBasis = null"))
        // 동의가 바뀌면(철회 포함) 화면 기준을 다시 정한다
        val consentWatch = weather.substringAfter("locationConsentRepository.allowed(LocationPurpose.WEATHER_AND_SUN).drop(1).collect {")
            .substringBefore("}")
        assertTrue(consentWatch.contains("fetchCurrentLocationAndWeather()"))
    }
}
