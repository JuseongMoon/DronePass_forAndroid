package com.ScienceFiction.DronePassAndroid.feature.settings

import com.ScienceFiction.DronePassAndroid.R
import com.ScienceFiction.DronePassAndroid.core.location.LocationPurpose
import com.ScienceFiction.DronePassAndroid.ui.component.BulletLine
import com.ScienceFiction.DronePassAndroid.ui.component.bulletLinesOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * D-130: 3.6.7 위치정보 설정 개편. 아래 표는 regulatory 검토본(COPY_LocationSettings_Bullets v2 2절·4절)에서
 * 기계적으로 뽑은 글자다(ko·en). 대표가 화면을 보고 확정하면 이 표와 strings.xml 의 item 을 함께 바꾼다.
 */
class D130LocationBulletsTest {

    private val koArrays: Map<String, List<String>> = mapOf(
        "settings_location_map_lines" to listOf(
            "켜면 지도에 현재 위치를 표시하고, 앱을 열 때 지도를 현재 위치로 옮깁니다.",
            "끄면 표시하지 않습니다.",
            "이 버전에서는 이 항목이 켜져 있으면 기기의 위치 권한과 관계없이:",
            "- 지도에서 보는 곳의 날씨·일출/일몰을 표시하지 않습니다.",
            "- 그곳 기준의 일출·일몰 알림도 예약하지 않습니다.",
            "끈 뒤에도 앱을 다시 시작할 때까지는 같습니다.",
        ),
        "settings_location_weather_on_lines" to listOf(
            "기기의 현재 위치로 날씨·일출/일몰을 표시하고 일출·일몰 알림을 예약합니다.",
        ),
        "settings_location_weather_off_lines" to listOf(
            "현재 위치를 쓰지 않고, 지도에서 보는 곳을 기준으로 날씨·일출/일몰을 표시합니다.",
            "이 버전에서는 '지도에 현재 위치 표시'가 켜져 있으면 표시하지 않습니다.",
            "일출·일몰 알림은 새로 예약될 때까지 오지 않을 수 있습니다.",
        ),
        "settings_location_withdraw_lines_map" to listOf(
            "지도에서 현재 위치 표시를 끕니다.",
            "앱의 위치정보 이용 기록에서 이 기능의 항목을 삭제합니다.",
            "이용 기록이 회사 서버에 업로드된 것을 앱에서 확인한 적이 있으면, 이 기능의 서버 기록 삭제도 요청합니다.",
        ),
        "settings_location_withdraw_lines_weather" to listOf(
            "날씨와 일출·일몰이 지도 중심 기준으로 바뀌거나 표시되지 않을 수 있습니다.",
            "일출·일몰 알림은 새로 예약될 때까지 오지 않을 수 있습니다.",
            "이 기능에 쓰려고 저장한 내 위치를 삭제합니다.",
            "앱의 위치정보 이용 기록에서 이 기능의 항목을 삭제합니다.",
            "이용 기록이 회사 서버에 업로드된 것을 앱에서 확인한 적이 있으면, 이 기능의 서버 기록 삭제도 요청합니다.",
        ),
        "location_consent_info_lines" to listOf(
            "현재 위치는 이 기능을 제공하는 데만 씁니다.",
            "회사는 위치를 이용자를 식별할 수 있는 정보와 함께 저장하지 않습니다.",
            "날씨를 받기 위해 약 1km 단위로 반올림한 위치를 회사 서버를 거쳐 Apple 날씨(WeatherKit)로 보냅니다.",
            "일출·일몰 알림을 켜면 앱이 닫혀 있어도 마지막 위치로 알림 시각을 다시 계산합니다.",
        ),
        "location_consent_optional_lines" to listOf(
            "동의하지 않아도 지도, 비행 구역 저장 등 다른 기능은 그대로 이용할 수 있습니다.",
            "동의는 설정에서 언제든 철회할 수 있습니다.",
        ),
        "settings_location_permission_lines" to listOf(
            "기기 설정에서 위치 권한도 끌 수 있습니다.",
        ),
    )

    private val koStrings: Map<String, String> = mapOf(
        "settings_location_weather_heading_on" to "켜면",
        "settings_location_weather_heading_off" to "끄거나 기기의 위치 권한이 꺼져 있으면",
        "settings_location_withdraw_title_map" to "지도 현재 위치 표시 동의를 철회할까요?",
        "settings_location_withdraw_title_weather" to "현재 위치 날씨·일출/일몰 동의를 철회할까요?",
        "location_consent_title" to "위치정보 이용 동의 (선택)",
        "location_consent_body_intro" to "DronePass는 아래 기능에 기기의 현재 위치를 사용합니다.",
        "settings_section_location" to "위치정보",
        "settings_location_permission_header" to "기기 위치 권한",
        "location_consent_item_map" to "지도에 현재 위치 표시",
        "location_consent_item_weather" to "현재 위치의 날씨·일출/일몰 정보와 알림",
        "settings_location_history" to "위치정보 이용 기록",
    )

    private val enArrays: Map<String, List<String>> = mapOf(
        "settings_location_map_lines" to listOf(
            "When on, your current location is shown on the map, and the map moves to it when you open the app.",
            "When off, it isn’t shown.",
            "In this version, while this is on, even if location access is off on your device:",
            "- Weather and sunrise/sunset for the area you’re viewing on the map aren’t shown.",
            "- Sunrise/sunset alerts for that area aren’t scheduled.",
            "This continues after you turn it off until the app restarts.",
        ),
        "settings_location_weather_on_lines" to listOf(
            "Weather and sunrise/sunset are shown for your device’s current location, and sunrise/sunset alerts are scheduled for it.",
        ),
        "settings_location_weather_off_lines" to listOf(
            "Your current location isn’t used, and weather and sunrise/sunset are shown for the area you’re viewing on the map.",
            "In this version, they aren’t shown while ‘Show my current location on the map’ is on.",
            "Sunrise/sunset alerts may not arrive until new ones are scheduled.",
        ),
        "settings_location_withdraw_lines_map" to listOf(
            "We’ll turn off the display of your current location on the map.",
            "We’ll delete this feature’s entries from Location Usage History in the app.",
            "If the app has ever confirmed that usage history was uploaded to the Company’s server, we’ll also request deletion of this feature’s records there.",
        ),
        "settings_location_withdraw_lines_weather" to listOf(
            "Weather and sunrise/sunset may switch to the map center or not appear.",
            "You may not receive sunrise/sunset alerts until new ones are scheduled.",
            "We’ll delete your location saved for this feature.",
            "We’ll delete this feature’s entries from Location Usage History in the app.",
            "If the app has ever confirmed that usage history was uploaded to the Company’s server, we’ll also request deletion of this feature’s records there.",
        ),
        "location_consent_info_lines" to listOf(
            "Your location is used only to provide these features.",
            "The Company never stores it together with information that identifies you.",
            "To get weather, your location rounded to about 1 km is sent to Apple Weather (WeatherKit) through the Company’s server.",
            "If sunrise/sunset alerts are on, alert times are recalculated from your last location even when the app is closed.",
        ),
        "location_consent_optional_lines" to listOf(
            "You can use all other features, such as the map and saved flight areas, without consenting.",
            "You can withdraw consent anytime in Settings.",
        ),
        "settings_location_permission_lines" to listOf(
            "You can also turn off location permission in your device settings.",
        ),
    )

    private val enStrings: Map<String, String> = mapOf(
        "settings_location_weather_heading_on" to "When on",
        "settings_location_weather_heading_off" to "When off, or when location access is off on your device",
        "settings_location_withdraw_title_map" to "Withdraw consent to show your current location on the map?",
        "settings_location_withdraw_title_weather" to "Withdraw consent to weather and sunrise/sunset for your current location?",
        "location_consent_title" to "Location Data Consent (Optional)",
        "location_consent_body_intro" to "DronePass uses your device’s current location for:",
        "settings_section_location" to "Location Data",
        "settings_location_permission_header" to "Device location permission",
        "location_consent_item_map" to "Show my current location on the map",
        "location_consent_item_weather" to "Weather, sunrise/sunset information and alerts for my current location",
        "settings_location_history" to "Location Usage History",
    )


    /** 줄 배열로 바뀌어 더는 쓰지 않는 긴 문단 키. */
    private val removedKeys = listOf(
        "settings_location_desc_map",
        "settings_location_desc_weather",
        "settings_location_withdraw_message_map",
        "settings_location_withdraw_message_weather",
        "location_consent_body_storage",
        "location_consent_body_transfer",
        "location_consent_body_optional",
        "settings_location_os_hint",
    )

    private val resRoot: File = listOf("src/main/res", "app/src/main/res")
        .map { File(File(requireNotNull(System.getProperty("user.dir"))), it) }
        .first { it.isDirectory }

    private fun unescape(value: String) = value.replace("\\n", "\n").replace("\\'", "'").replace("\\\"", "\"")

    private fun parse(dir: String) = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        .parse(File(resRoot, "$dir/strings.xml"))

    private fun strings(dir: String): Map<String, String> {
        val nodes = parse(dir).getElementsByTagName("string")
        return (0 until nodes.length).associate { index ->
            val node = nodes.item(index)
            node.attributes.getNamedItem("name").nodeValue to unescape(node.textContent)
        }
    }

    private fun arrays(dir: String): Map<String, List<String>> {
        val nodes = parse(dir).getElementsByTagName("string-array")
        return (0 until nodes.length).associate { index ->
            val element = nodes.item(index) as Element
            val items = element.getElementsByTagName("item")
            element.getAttribute("name") to (0 until items.length).map { unescape(items.item(it).textContent) }
        }
    }

    @Test
    fun `lines and titles match the v2 copy in both languages`() {
        listOf("values" to (koArrays to koStrings), "values-en" to (enArrays to enStrings)).forEach { (dir, expected) ->
            val actualArrays = arrays(dir)
            val actualStrings = strings(dir)
            expected.first.forEach { (key, lines) -> assertEquals("$dir $key", lines, actualArrays[key]) }
            expected.second.forEach { (key, text) -> assertEquals("$dir $key", text, actualStrings[key]) }
        }
    }

    @Test
    fun `lines carry no bullet glyph of their own`() {
        listOf("values", "values-en").forEach { dir ->
            arrays(dir).filterKeys { it in koArrays }.forEach { (key, lines) ->
                lines.forEach { line -> assertFalse("$dir $key: $line", line.startsWith("•") || line.startsWith("·")) }
            }
        }
    }

    @Test
    fun `settings row shows only a neutral count of switches that are on`() {
        assertEquals(0, locationConsentOnCount(currentLocationAllowed = false, weatherAndSunAllowed = false))
        assertEquals(1, locationConsentOnCount(currentLocationAllowed = false, weatherAndSunAllowed = true))
        assertEquals(2, locationConsentOnCount(currentLocationAllowed = true, weatherAndSunAllowed = true))
        assertEquals("켜짐 %2\$d개 중 %1\$d개", strings("values")["settings_location_summary"])
        assertEquals("%1\$d of %2\$d on", strings("values-en")["settings_location_summary"])
    }

    @Test
    fun `old paragraph keys are gone from both languages`() {
        listOf("values", "values-en").forEach { dir ->
            val names = strings(dir).keys
            removedKeys.forEach { key -> assertFalse("$dir $key", key in names) }
        }
    }

    @Test
    fun `sub line prefix makes an indented line`() {
        assertEquals(
            listOf(BulletLine("위", isSub = false), BulletLine("아래", isSub = true)),
            bulletLinesOf(listOf("위", "- 아래")),
        )
    }

    @Test
    fun `withdraw dialog picks the title and lines of the purpose`() {
        assertEquals(R.string.settings_location_withdraw_title_map, locationWithdrawCopyFor(LocationPurpose.CURRENT_LOCATION).title)
        assertEquals(R.array.settings_location_withdraw_lines_map, locationWithdrawCopyFor(LocationPurpose.CURRENT_LOCATION).lines)
        assertEquals(R.string.settings_location_withdraw_title_weather, locationWithdrawCopyFor(LocationPurpose.WEATHER_AND_SUN).title)
        assertEquals(R.array.settings_location_withdraw_lines_weather, locationWithdrawCopyFor(LocationPurpose.WEATHER_AND_SUN).lines)
    }

    @Test
    fun `weather description shows the on block before the off block`() {
        assertEquals(
            listOf(R.string.settings_location_weather_heading_on, R.string.settings_location_weather_heading_off),
            LocationWeatherDescriptionBlocks.map { it.heading },
        )
        assertEquals(listOf<Int?>(null), LocationMapDescriptionBlocks.map { it.heading })
    }

    @Test
    fun `location row sits in a Privacy group after Map Display and before App`() {
        val source = File(resRoot.parentFile, "java/com/ScienceFiction/DronePassAndroid/feature/settings/SettingsScreen.kt").readText()
        val order = listOf(
            "header = stringResource(R.string.settings_section_map_display)",
            "header = stringResource(R.string.settings_section_privacy)",
            "title = stringResource(R.string.settings_section_location)",
            "header = stringResource(R.string.settings_section_app_info)",
        ).map { token -> source.indexOf(token).also { assertTrue(token, it >= 0) } }
        assertEquals(order.sorted(), order)
        assertEquals("개인정보", strings("values")["settings_section_privacy"])
        assertEquals("Privacy", strings("values-en")["settings_section_privacy"])
    }
}
