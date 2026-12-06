package com.ScienceFiction.DronePassAndroid.feature.settings

import com.ScienceFiction.DronePassAndroid.R
import com.ScienceFiction.DronePassAndroid.core.location.SavedAlarmCenter
import com.ScienceFiction.DronePassAndroid.feature.weather.WeatherError
import com.ScienceFiction.DronePassAndroid.feature.weather.WeatherLocationBasis
import com.ScienceFiction.DronePassAndroid.feature.weather.displayedWeatherBasis
import com.ScienceFiction.DronePassAndroid.feature.weather.weatherOverlayTimeDescription
import com.ScienceFiction.DronePassAndroid.service.SunAlarmBasis
import com.ScienceFiction.DronePassAndroid.service.sunAlarmBasisSuffixRes
import com.ScienceFiction.DronePassAndroid.service.sunAlarmNotificationBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * D-119: 3.6.8 확정 문구(v2, 4-2~4-5)를 글자 그대로 넣었는지와, 상태에 따라 고르는 규칙을 고정한다.
 * 아래 표는 확정본에서 기계적으로 옮긴 글자다. 글자를 바꾸려면 새 확정본이 있어야 한다.
 * 설정 설명과 철회 창(4-2·4-4)은 D-130 개조식으로 옮겨 [D130LocationBulletsTest]가 고정한다.
 */
class D119LocationCopyTest {

    private val confirmed: Map<String, Pair<String, String>> = mapOf(
        "weather_basis_map_center" to ("기준: 지도에서 보는 곳" to "Based on: the area you’re viewing on the map"),
        "weather_basis_device_location" to ("기준: 기기의 실제 위치 · 지도를 옮겨도 바뀌지 않음" to "Based on: your device’s actual location · doesn’t change when you move the map"),
        "settings_sun_alarm_basis_device" to ("알림 기준: 기기의 실제 위치" to "Alerts based on: your device’s actual location"),
        "settings_sun_alarm_basis_map" to ("알림 기준: 마지막으로 지도를 옮긴 곳" to "Alerts based on: the last place you moved the map to"),
        "settings_sun_alarm_basis_map_none_saved" to ("알림 기준: 마지막으로 지도를 옮긴 곳 · 아직 없어 예약되지 않음" to "Alerts based on: the last place you moved the map to · none saved yet, so none are scheduled"),
        "settings_sun_alarm_no_saved_center_notice" to ("지도를 손으로 옮기거나 저장한 도형으로 옮기면 그 위치의 새 시각을 받아 알림 예약을 시도합니다." to "Move the map by hand or to a saved shape, and we’ll try to get new times for that location and schedule alerts."),
        "weather_error_no_location_for_weather" to ("날씨를 표시할 위치가 없습니다." to "There’s no location to use for weather."),
        "weather_error_device_location_not_received" to ("기기의 실제 위치를 아직 받지 못해 날씨를 표시할 수 없습니다." to "Weather can’t be shown yet because we haven’t received your device’s actual location."),
        "app_info_feature_sunrise_sunset_desc" to ("지도에서 보는 곳이나 기기의 실제 위치를 기준으로 한 일출/일몰 시간과 알림" to "Sunrise/sunset times and notifications for the area you’re viewing on the map or your device’s actual location"),
        "location_current_location_button" to ("내 위치" to "My Location"),
        "notification_sun_basis_device" to ("(기기의 실제 위치 기준)" to "(based on your device’s actual location)"),
        "notification_sun_basis_map" to ("(마지막으로 지도를 옮긴 곳 기준)" to "(based on the last place you moved the map to)"),
        "weather_error_load_failed" to ("날씨를 불러오지 못했습니다." to "We couldn’t load the weather."),
    )

    private val resRoot: File = listOf("src/main/res", "app/src/main/res")
        .map { File(File(requireNotNull(System.getProperty("user.dir"))), it) }
        .first { it.isDirectory }

    private fun strings(dir: String): Map<String, String> {
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File(resRoot, "$dir/strings.xml"))
        val nodes = document.getElementsByTagName("string")
        return (0 until nodes.length).associate { index ->
            val node = nodes.item(index)
            node.attributes.getNamedItem("name").nodeValue to node.textContent
                .replace("\\n", "\n").replace("\\'", "'").replace("\\\"", "\"")
        }
    }

    @Test
    fun `every confirmed string matches the copy letter for letter`() {
        val ko = strings("values")
        val en = strings("values-en")
        confirmed.forEach { (key, value) ->
            assertEquals("ko $key", value.first, ko[key])
            assertEquals("en $key", value.second, en[key])
        }
    }

    @Test
    fun `old wording is gone from code and resources`() {
        val main = resRoot.parentFile
        val hits = main.walkTopDown()
            .filter { it.isFile && (it.extension == "kt" || it.extension == "xml") }
            .filter { file ->
                val text = file.readText()
                listOf("지도 중심 기준", "현재 위치 기준", "location_consent_required", "LocationConsentRequiredButton")
                    .any { text.contains(it) }
            }
            .map { it.name }
            .toList()
        assertEquals(emptyList<String>(), hits)
        // 옛 D-113 설명 키와 D-119 문단 키는 D-130 줄 배열로 바뀌었다.
        listOf(
            "settings_location_desc_map",
            "settings_location_desc_weather",
            "settings_location_desc_map_switch_off",
            "settings_location_desc_map_switch_on",
            "settings_location_desc_weather_switch_off",
            "settings_location_desc_weather_switch_on",
            "settings_location_withdraw_message_map",
            "settings_location_withdraw_message_weather",
            "settings_location_withdraw_weather_change_switch_off",
            "settings_location_withdraw_weather_change_switch_on",
        ).forEach { key -> assertNull(key, strings("values")[key]) }
    }

    @Test
    fun `settings alert basis label has three states`() {
        assertEquals(SunAlarmBasisLabel.DEVICE, sunAlarmBasisLabelFor(true, true, SavedAlarmCenter.NONE))
        assertEquals(SunAlarmBasisLabel.DEVICE, sunAlarmBasisLabelFor(true, true, null))
        assertEquals(SunAlarmBasisLabel.MAP, sunAlarmBasisLabelFor(true, false, SavedAlarmCenter.SAVED))
        assertEquals(SunAlarmBasisLabel.MAP, sunAlarmBasisLabelFor(false, true, SavedAlarmCenter.SAVED))
        assertEquals(SunAlarmBasisLabel.MAP_NONE_SAVED, sunAlarmBasisLabelFor(false, false, SavedAlarmCenter.NONE))
        // 읽지 못했으면 '없음'이라고 단정하지 않는다.
        assertEquals(SunAlarmBasisLabel.MAP, sunAlarmBasisLabelFor(false, false, SavedAlarmCenter.UNREADABLE))
        // 확인 전에는 숨긴다.
        assertNull(sunAlarmBasisLabelFor(false, false, null))
        assertEquals(R.string.settings_sun_alarm_basis_map_none_saved, SunAlarmBasisLabel.MAP_NONE_SAVED.labelRes)
    }

    @Test
    fun `no saved center notice comes with the common sentence only when alerts are on`() {
        val common = R.string.settings_sun_alarm_pending_notice
        assertEquals(emptyList<Int>(), sunAlarmNoticeRes(false, SunAlarmBasisLabel.MAP_NONE_SAVED))
        assertEquals(
            listOf(R.string.settings_sun_alarm_no_saved_center_notice, common),
            sunAlarmNoticeRes(true, SunAlarmBasisLabel.MAP_NONE_SAVED),
        )
        assertEquals(listOf(common), sunAlarmNoticeRes(true, SunAlarmBasisLabel.MAP))
        assertEquals(listOf(common), sunAlarmNoticeRes(true, SunAlarmBasisLabel.DEVICE))
        assertEquals(listOf(common), sunAlarmNoticeRes(true, null))
    }

    @Test
    fun `alert body keeps its text and ends with the basis at scheduling time`() {
        assertEquals(R.string.notification_sun_basis_device, sunAlarmBasisSuffixRes(SunAlarmBasis.DEVICE))
        assertEquals(R.string.notification_sun_basis_map, sunAlarmBasisSuffixRes(SunAlarmBasis.MAP_CENTER))
        val ko = strings("values")
        assertEquals(
            "일출까지 30분 남았습니다. (기기의 실제 위치 기준)",
            sunAlarmNotificationBody(ko.getValue("notification_sunrise_30min_body"), ko.getValue("notification_sun_basis_device")),
        )
        val en = strings("values-en")
        assertEquals(
            "10 minutes until sunset. (based on the last place you moved the map to)",
            sunAlarmNotificationBody(en.getValue("notification_sunset_10min_body"), en.getValue("notification_sun_basis_map")),
        )
    }

    @Test
    fun `weather label hides while waiting or after a failure`() {
        assertEquals(WeatherLocationBasis.MAP_CENTER, displayedWeatherBasis(WeatherLocationBasis.MAP_CENTER, true, null))
        assertNull(displayedWeatherBasis(WeatherLocationBasis.MAP_CENTER, false, null))
        assertNull(displayedWeatherBasis(WeatherLocationBasis.DEVICE, true, WeatherError.DeviceLocationNotReceived))
        assertNull(displayedWeatherBasis(null, true, null))
        assertEquals(R.string.weather_basis_map_center, WeatherLocationBasis.MAP_CENTER.labelRes)
        assertEquals(R.string.weather_basis_device_location, WeatherLocationBasis.DEVICE.labelRes)
        assertEquals(R.string.weather_error_device_location_not_received, WeatherError.DeviceLocationNotReceived.messageRes)
    }

    @Test
    fun `waiting for the device location shows E-1`() {
        val source = File(resRoot.parentFile, "java/com/ScienceFiction/DronePassAndroid/feature/weather/WeatherViewModel.kt").readText()
        val branch = source.substringAfter("WeatherLocationSource.UNAVAILABLE -> {").substringBefore("return")
        assertTrue(branch.contains("failWeatherLocation(WeatherError.DeviceLocationNotReceived)"))
    }

    @Test
    fun `map card draws nothing for the basis and TalkBack reads the label at the end`() {
        val card = File(resRoot.parentFile, "java/com/ScienceFiction/DronePassAndroid/feature/weather/WeatherOverlayCard.kt").readText()
        // D-132: 카드 모양은 3.6.7 그대로다(날씨·바람·일출/일몰 아이콘 3개, 글자 2개). 기준 아이콘·글자를 더하지 않는다.
        assertEquals(3, Regex("""\bIcon\(""").findAll(card).count())
        assertEquals(2, Regex("""\bText\(""").findAll(card).count())
        listOf("Icons.Default.Map", "Icons.Default.MyLocation", "filled.Map", "filled.MyLocation").forEach {
            assertTrue(it, !card.contains(it))
        }
        assertTrue(card.contains("basisLabel = basis?.let { stringResource(it.labelRes) }"))
        assertTrue(card.contains("Modifier.semantics { contentDescription = timeDescription }"))
        assertEquals("6시간 59분 기준: 기기의 실제 위치", weatherOverlayTimeDescription("6시간 59분", "기준: 기기의 실제 위치"))
        assertNull(weatherOverlayTimeDescription("--:--", null))
        // 날씨 시트는 글자 라벨을 유지한다.
        val sheet = File(resRoot.parentFile, "java/com/ScienceFiction/DronePassAndroid/feature/weather/WeatherForecastScreen.kt").readText()
        assertTrue(sheet.contains("text = stringResource(basis.labelRes)"))
    }
}
