package com.ScienceFiction.DronePassAndroid.core.data.remote.weather

import com.ScienceFiction.DronePassAndroid.core.data.repository.WeatherRepository
import com.ScienceFiction.DronePassAndroid.core.location.CountingDeviceLocationSource
import com.ScienceFiction.DronePassAndroid.core.location.DeviceLocation
import com.ScienceFiction.DronePassAndroid.core.location.DeviceLocationReader
import com.ScienceFiction.DronePassAndroid.core.location.DeviceLocationResult
import com.ScienceFiction.DronePassAndroid.core.location.LocationConsentRepository
import com.ScienceFiction.DronePassAndroid.core.location.LocationPurpose
import com.ScienceFiction.DronePassAndroid.core.location.LocationRecipient
import com.ScienceFiction.DronePassAndroid.core.location.LocationUsage
import com.ScienceFiction.DronePassAndroid.core.location.LocationUsagePurpose
import com.ScienceFiction.DronePassAndroid.core.location.WeatherRequestSource
import com.ScienceFiction.DronePassAndroid.core.location.testPreferencesDataStore
import com.ScienceFiction.DronePassAndroid.feature.weather.WeatherLocationSource
import com.ScienceFiction.DronePassAndroid.feature.weather.resolveWeatherLocationSource
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.Collections

/**
 * 3.6.7: 날씨 요청은 App Check 토큰을 기다린 뒤 다시 확인하고, 확인이 끝나면 바로 `execute()` 로 보낸다.
 * 실제 [FirebaseWeatherKitDataSource] 와 OkHttp 호출을 쓰고, 네트워크 대신 OkHttp 가로채기가 응답한다.
 * 가로채기는 `execute()` 안에서만 불리므로, 가로채기가 받은 요청 수가 실제로 보내려 한 요청 수다.
 */
class WeatherRequestSendTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val moshi = Moshi.Builder().add(KotlinJsonAdapterFactory()).build()
    private val events: MutableList<String> = Collections.synchronizedList(mutableListOf())

    private fun callableResponseBody(): String {
        val json = requireNotNull(javaClass.classLoader?.getResource("weatherkit/android-weather-response.json")).readText()
        return """{"result": $json}"""
    }

    /** `execute()` 가 불리면 기록하고, 네트워크에 나가지 않고 callable 응답을 돌려준다. */
    private val client = OkHttpClient.Builder()
        .addInterceptor(
            Interceptor { chain ->
                events += "execute"
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(callableResponseBody().toResponseBody("application/json".toMediaType()))
                    .build()
            },
        )
        .build()

    private val appCheck = object : AppCheckTokenSource {
        override suspend fun token(): String {
            events += "token"
            return "test-token"
        }
    }

    private val dataSource = FirebaseWeatherKitDataSource(
        client = client,
        url = "https://weather.invalid/getAndroidWeather",
        appCheck = appCheck,
        moshi = moshi,
    )

    private fun executeCount(): Int = events.count { it == "execute" }

    @Test
    fun `the check runs after the App Check token and execute follows right after it`() = runBlocking {
        val response = dataSource.fetch(37.0, 127.0, "Asia/Seoul", beforeSend = {
            events += "check"
            true
        })

        assertEquals(listOf("token", "check", "execute"), events.toList())
        assertNotNull(response.currentWeather)
    }

    @Test
    fun `a blocked check sends nothing`() = runBlocking {
        val failure = runCatching {
            dataSource.fetch(37.0, 127.0, "Asia/Seoul", beforeSend = {
                events += "check"
                false
            })
        }.exceptionOrNull()

        assertTrue(failure is WeatherRequestBlockedException)
        assertEquals(listOf("token", "check"), events.toList())
        assertEquals(0, executeCount())
    }

    @Test
    fun `a consent withdrawn while waiting for the token is caught before execute`() = runBlocking {
        var allowed = true
        val withdrawingAppCheck = object : AppCheckTokenSource {
            override suspend fun token(): String {
                events += "token"
                allowed = false // 토큰을 기다리는 동안 철회됐다.
                return "test-token"
            }
        }
        val source = FirebaseWeatherKitDataSource(client, "https://weather.invalid/getAndroidWeather", withdrawingAppCheck, moshi)

        val failure = runCatching { source.fetch(37.0, 127.0, "Asia/Seoul", beforeSend = { allowed }) }.exceptionOrNull()

        assertTrue(failure is WeatherRequestBlockedException)
        assertEquals(0, executeCount())
    }

    @Test
    fun `the repository passes the check to the data source and a blocked request is not sent`() = runBlocking {
        val repository = WeatherRepository(dataSource)

        val blocked = repository.fetchWeather(
            latitude = 37.0,
            longitude = 127.0,
            source = WeatherRequestSource.DEVICE,
            beforeSend = { false },
        )
        assertTrue(blocked.exceptionOrNull() is WeatherRequestBlockedException)
        assertEquals(0, executeCount())

        val sent = repository.fetchWeather(
            latitude = 37.0,
            longitude = 127.0,
            source = WeatherRequestSource.DEVICE,
            beforeSend = { true },
        )
        assertTrue(sent.isSuccess)
        assertEquals(1, executeCount())
    }

    @Test
    fun `a location whose usage was skipped never reaches execute`() = runBlocking {
        val consent = LocationConsentRepository(testPreferencesDataStore(folder.root))
        consent.submitConsent(setOf(LocationPurpose.WEATHER_AND_SUN), ageConfirmed = true)
        val location = DeviceLocation(latitude = 36.0, longitude = 127.0, accuracyMeters = 10f)
        // 위치를 읽는 동안 철회돼 기록을 건너뛴다.
        val reader = DeviceLocationReader(
            consent,
            CountingDeviceLocationSource {
                runBlocking { consent.withdraw(LocationPurpose.WEATHER_AND_SUN) }
                location
            },
        )
        val repository = WeatherRepository(dataSource)

        val result = reader.read(
            LocationUsage(LocationUsagePurpose.WEATHER, LocationRecipient.WEATHERKIT_VIA_SERVER),
            LocationUsage(LocationUsagePurpose.SUNRISE_SUNSET, LocationRecipient.WEATHERKIT_VIA_SERVER),
        )
        // 날씨 화면과 같은 판단: 기기 위치일 때만 그 좌표로 요청한다. 위치를 받지 못하면 요청하지 않는다.
        if (resolveWeatherLocationSource(result) == WeatherLocationSource.DEVICE) {
            val available = result as DeviceLocationResult.Available
            repository.fetchWeather(available.location.latitude, available.location.longitude, source = WeatherRequestSource.DEVICE)
        }

        assertEquals(DeviceLocationResult.Unavailable, result)
        assertEquals(WeatherLocationSource.UNAVAILABLE, resolveWeatherLocationSource(result))
        assertEquals(0, executeCount())
    }

    @Test
    fun `the weather screen and the alarm restorer route every request through the check`() {
        val root = listOf("src/main/java", "app/src/main/java")
            .map { java.io.File(java.io.File(requireNotNull(System.getProperty("user.dir"))), it) }
            .first { it.isDirectory }
        val base = "com/ScienceFiction/DronePassAndroid"
        listOf("feature/weather/WeatherViewModel.kt", "service/NotificationScheduleRestorer.kt").forEach { path ->
            val text = java.io.File(root, "$base/$path").readText()
            val calls = Regex("""weatherRepository\.fetchWeather\(""").findAll(text).count()
            // 화면은 버튼 출처 중심일 때 P2 기록을 함께 확인한다(`&& (recordBeforeSend ...)`). 확인은 늘 requestGuard 가 먼저다.
            val guarded = Regex("""beforeSend = \{ requestGuard\.allows\(source\)( \}| && )""").findAll(text).count()
            assertTrue(path, calls > 0)
            assertEquals(path, calls, guarded)
        }
        // 설정의 알림 켜기도 복구 담당을 거친다(직접 요청하지 않는다).
        val settings = java.io.File(root, "$base/feature/settings/SettingsViewModel.kt").readText()
        assertEquals(0, Regex("""fetchWeather\(""").findAll(settings).count())
        // 데이터 소스는 확인 바로 다음에 execute 를 부른다.
        val source = java.io.File(root, "$base/core/data/remote/weather/WeatherKitDataSource.kt").readText()
        val check = source.indexOf("if (!beforeSend()) throw WeatherRequestBlockedException()")
        val execute = source.indexOf(".execute()")
        assertTrue(check in 0 until execute)
        assertTrue(source.substring(check, execute).lines().size <= 3)
    }
}
