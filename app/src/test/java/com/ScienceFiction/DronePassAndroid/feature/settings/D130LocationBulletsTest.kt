package com.ScienceFiction.DronePassAndroid.feature.settings

import com.ScienceFiction.DronePassAndroid.R
import com.ScienceFiction.DronePassAndroid.core.location.LocationPurpose
import com.ScienceFiction.DronePassAndroid.ui.component.BulletBlockRes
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
 * D-130: 3.6.8 위치정보 설정 개편. 아래 표는 regulatory 검토본(COPY_LocationSettings_Bullets v2 3절·4절, A·B본)에서
 * 기계적으로 뽑은 글자다(ko·en). 대표가 화면을 보고 확정하면 이 표와 strings.xml 의 item 을 함께 바꾼다.
 */
class D130LocationBulletsTest {

    private val koArrays: Map<String, List<String>> = mapOf(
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
        "settings_location_map_lines_switch_off" to listOf(
            "켜면 지도에 기기의 실제 위치(현재 위치)를 점으로 표시합니다. 끄면 표시하지 않습니다.",
            "앱이 스스로 지도를 옮기거나 따라가지 않습니다.",
            "'내 위치' 버튼",
            "- '현재 위치의 날씨·일출/일몰 정보와 알림'도 켜고 기기의 위치 권한을 허용한 경우에만 보입니다.",
            "- 누르면 지도를 기기의 실제 위치로 한 번 옮깁니다.",
            "지도를 옮긴 곳('내 위치' 버튼으로 옮긴 곳 포함)은 다음에 앱을 열 때의 시작 위치로 기기에 저장됩니다.",
            "화면의 날씨·일출/일몰과 일출·일몰 알림의 기준은 이 항목과 관계없이 '현재 위치의 날씨·일출/일몰 정보와 알림'의 설명을 따릅니다.",
        ),
        "settings_location_map_lines_switch_on" to listOf(
            "켜면 지도에 기기의 실제 위치(현재 위치)를 점으로 표시합니다. 끄면 표시하지 않습니다.",
            "앱이 스스로 지도를 옮기거나 따라가지 않습니다.",
            "'내 위치' 버튼",
            "- '현재 위치의 날씨·일출/일몰 정보와 알림'도 켜고 기기의 위치 권한을 허용한 경우에만 보입니다.",
            "- 이 버튼으로 옮긴 곳은 날씨·일출/일몰의 기준이 되어 기기의 실제 위치를 날씨 조회에 쓰기 때문입니다.",
            "화면의 날씨·일출/일몰은 이 항목과 관계없이 지도에서 보는 곳이 기준입니다.",
            "지도를 옮기면 그곳이 새 기준이 되고, 다음에 앱을 열 때의 시작 위치로 기기에 저장됩니다. '내 위치' 버튼으로 옮기면 그때의 기기 위치가 기준이 되며 같은 방식으로 저장됩니다.",
            "일출·일몰 알림의 기준은 '현재 위치의 날씨·일출/일몰 정보와 알림'의 설명을 따릅니다.",
        ),
        "settings_location_weather_switch_off_allowed_lines" to listOf(
            "화면의 날씨·일출/일몰: 기기의 실제 위치(현재 위치) 기준. 지도를 옮겨도 바뀌지 않습니다.",
            "일출·일몰 알림: 기기의 실제 위치 기준",
        ),
        "settings_location_weather_switch_off_off_lines" to listOf(
            "화면의 날씨·일출/일몰: 지도에서 보는 곳 기준",
            "일출·일몰 알림: 마지막으로 지도를 옮긴 곳 기준. 저장된 곳이 없으면 예약되지 않습니다.",
            "기준이 바뀐 뒤에는 새로 예약될 때까지 알림이 오지 않을 수 있습니다.",
            "'내 위치' 버튼이 보이지 않습니다.",
        ),
        "settings_location_weather_saved_lines" to listOf(
            "이 항목을 끄면 '내 위치' 버튼으로 옮겨 저장된 위치를 지웁니다.",
            "위치 권한만 꺼져 있는 동안에는 지우지 않지만 시작 위치나 알림 기준으로 쓰지 않습니다. 권한을 다시 허용하면 다시 씁니다.",
        ),
        "settings_location_weather_switch_on_top_lines" to listOf(
            "화면의 날씨·일출/일몰은 이 항목과 관계없이 지도에서 보는 곳 기준입니다.",
        ),
        "settings_location_weather_switch_on_allowed_lines" to listOf(
            "일출·일몰 알림: 기기의 실제 위치(현재 위치) 기준",
        ),
        "settings_location_weather_switch_on_off_lines" to listOf(
            "일출·일몰 알림: 마지막으로 지도를 옮긴 곳 기준. 저장된 곳이 없으면 예약되지 않습니다.",
            "기준이 바뀐 뒤에는 새로 예약될 때까지 알림이 오지 않을 수 있습니다.",
            "'내 위치' 버튼이 보이지 않습니다.",
        ),
        "settings_location_withdraw_lines_map" to listOf(
            "지도에서 기기의 실제 위치 표시와 '내 위치' 버튼을 끕니다.",
            "'내 위치' 버튼으로 옮겨 저장한 위치를 삭제합니다.",
            "앱의 위치정보 이용 기록에서 이 기능의 항목을 삭제합니다.",
            "이용 기록이 회사 서버에 업로드된 것을 앱에서 확인한 적이 있으면, 이 기능의 서버 기록 삭제도 요청합니다.",
        ),
        "settings_location_withdraw_lines_weather_switch_off" to listOf(
            "화면의 날씨·일출/일몰은 지도에서 보는 곳 기준으로 바뀝니다.",
            "일출·일몰 알림은 마지막으로 지도를 옮긴 곳 기준으로 바뀝니다. 새로 예약될 때까지 오지 않을 수 있습니다.",
            "'내 위치' 버튼이 사라집니다.",
            "이 기능에 쓰려고 저장한 기기의 위치('내 위치' 버튼으로 옮겨 저장한 위치 포함)를 삭제합니다.",
            "앱의 위치정보 이용 기록에서 이 기능의 항목을 삭제합니다.",
            "이용 기록이 회사 서버에 업로드된 것을 앱에서 확인한 적이 있으면, 이 기능의 서버 기록 삭제도 요청합니다.",
        ),
        "settings_location_withdraw_lines_weather_switch_on" to listOf(
            "일출·일몰 알림은 마지막으로 지도를 옮긴 곳 기준으로 바뀝니다. 새로 예약될 때까지 오지 않을 수 있습니다.",
            "'내 위치' 버튼이 사라집니다.",
            "이 기능에 쓰려고 저장한 기기의 위치('내 위치' 버튼으로 옮겨 저장한 위치 포함)를 삭제합니다.",
            "앱의 위치정보 이용 기록에서 이 기능의 항목을 삭제합니다.",
            "이용 기록이 회사 서버에 업로드된 것을 앱에서 확인한 적이 있으면, 이 기능의 서버 기록 삭제도 요청합니다.",
        ),
    )

    private val koStrings: Map<String, String> = mapOf(
        "location_consent_title" to "위치정보 이용 동의 (선택)",
        "location_consent_body_intro" to "DronePass는 아래 기능에 기기의 현재 위치를 사용합니다.",
        "settings_section_location" to "위치정보",
        "settings_location_permission_header" to "기기 위치 권한",
        "location_consent_item_map" to "지도에 현재 위치 표시",
        "location_consent_item_weather" to "현재 위치의 날씨·일출/일몰 정보와 알림",
        "settings_location_history" to "위치정보 이용 기록",
        "settings_location_weather_heading_allowed" to "켜고 기기의 위치 권한을 허용하면",
        "settings_location_weather_heading_off" to "끄거나 기기의 위치 권한이 꺼져 있으면",
        "settings_location_weather_heading_saved" to "저장된 위치",
        "settings_location_withdraw_title_map" to "지도 현재 위치 표시 동의를 철회할까요?",
        "settings_location_withdraw_title_weather" to "현재 위치 날씨·일출/일몰 동의를 철회할까요?",
    )

    private val enArrays: Map<String, List<String>> = mapOf(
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
        "settings_location_map_lines_switch_off" to listOf(
            "When on, your device’s actual location (current location) is shown as a dot on the map. When off, it isn’t shown.",
            "The app doesn’t move the map or follow your location on its own.",
            "My Location button",
            "- Appears only when ‘Weather, sunrise/sunset information and alerts for my current location’ is also on and location access is allowed on your device.",
            "- Tapping it moves the map to your device’s actual location once.",
            "When you move the map (including with the My Location button), that area is saved on your device as the starting point for the next time you open the app.",
            "Regardless of this setting, what on-screen weather, sunrise/sunset, and sunrise/sunset alerts are based on follows the description of ‘Weather, sunrise/sunset information and alerts for my current location’.",
        ),
        "settings_location_map_lines_switch_on" to listOf(
            "When on, your device’s actual location (current location) is shown as a dot on the map. When off, it isn’t shown.",
            "The app doesn’t move the map or follow your location on its own.",
            "My Location button",
            "- Appears only when ‘Weather, sunrise/sunset information and alerts for my current location’ is also on and location access is allowed on your device.",
            "- This is because the place you move the map to with it becomes the basis for weather and sunrise/sunset, which uses your device’s actual location for weather lookups.",
            "Regardless of this setting, on-screen weather and sunrise/sunset are based on the area you’re viewing on the map.",
            "When you move the map, that area becomes the new basis and is saved on your device as the starting point for the next time you open the app. If you move it with the My Location button, your device’s location at that moment becomes the basis and is saved the same way.",
            "Sunrise/sunset alerts follow the description of ‘Weather, sunrise/sunset information and alerts for my current location’.",
        ),
        "settings_location_weather_switch_off_allowed_lines" to listOf(
            "On-screen weather and sunrise/sunset: based on your device’s actual location (current location). Moving the map doesn’t change this.",
            "Sunrise/sunset alerts: based on your device’s actual location.",
        ),
        "settings_location_weather_switch_off_off_lines" to listOf(
            "On-screen weather and sunrise/sunset: based on the area you’re viewing on the map.",
            "Sunrise/sunset alerts: based on the last place you moved the map to. If no such place is saved, alerts aren’t scheduled.",
            "After the basis changes, alerts may not arrive until new ones are scheduled.",
            "The My Location button isn’t shown.",
        ),
        "settings_location_weather_saved_lines" to listOf(
            "Turning this off deletes the location saved by moving the map with the My Location button.",
            "While only location access is off, that location isn’t deleted, but it isn’t used as the starting point or for alerts. It’s used again once access is allowed.",
        ),
        "settings_location_weather_switch_on_top_lines" to listOf(
            "Regardless of this setting, on-screen weather and sunrise/sunset are based on the area you’re viewing on the map.",
        ),
        "settings_location_weather_switch_on_allowed_lines" to listOf(
            "Sunrise/sunset alerts: based on your device’s actual location (current location).",
        ),
        "settings_location_weather_switch_on_off_lines" to listOf(
            "Sunrise/sunset alerts: based on the last place you moved the map to. If no such place is saved, alerts aren’t scheduled.",
            "After the basis changes, alerts may not arrive until new ones are scheduled.",
            "The My Location button isn’t shown.",
        ),
        "settings_location_withdraw_lines_map" to listOf(
            "We’ll turn off the display of your device’s actual location and the My Location button.",
            "We’ll delete the location saved by moving the map with the My Location button.",
            "We’ll delete this feature’s entries from Location Usage History in the app.",
            "If the app has ever confirmed that usage history was uploaded to the Company’s server, we’ll also request deletion of this feature’s records there.",
        ),
        "settings_location_withdraw_lines_weather_switch_off" to listOf(
            "On-screen weather and sunrise/sunset will switch to the area you’re viewing on the map.",
            "Sunrise/sunset alerts will switch to the last place you moved the map to. You may not receive them until new ones are scheduled.",
            "The My Location button will disappear.",
            "We’ll delete your device location saved for this feature (including the location saved by moving the map with the My Location button).",
            "We’ll delete this feature’s entries from Location Usage History in the app.",
            "If the app has ever confirmed that usage history was uploaded to the Company’s server, we’ll also request deletion of this feature’s records there.",
        ),
        "settings_location_withdraw_lines_weather_switch_on" to listOf(
            "Sunrise/sunset alerts will switch to the last place you moved the map to. You may not receive them until new ones are scheduled.",
            "The My Location button will disappear.",
            "We’ll delete your device location saved for this feature (including the location saved by moving the map with the My Location button).",
            "We’ll delete this feature’s entries from Location Usage History in the app.",
            "If the app has ever confirmed that usage history was uploaded to the Company’s server, we’ll also request deletion of this feature’s records there.",
        ),
    )

    private val enStrings: Map<String, String> = mapOf(
        "location_consent_title" to "Location Data Consent (Optional)",
        "location_consent_body_intro" to "DronePass uses your device’s current location for:",
        "settings_section_location" to "Location Data",
        "settings_location_permission_header" to "Device location permission",
        "location_consent_item_map" to "Show my current location on the map",
        "location_consent_item_weather" to "Weather, sunrise/sunset information and alerts for my current location",
        "settings_location_history" to "Location Usage History",
        "settings_location_weather_heading_allowed" to "When on and location access is allowed on your device",
        "settings_location_weather_heading_off" to "When off, or when location access is off on your device",
        "settings_location_weather_heading_saved" to "Saved location",
        "settings_location_withdraw_title_map" to "Withdraw consent to show your current location on the map?",
        "settings_location_withdraw_title_weather" to "Withdraw consent to weather and sunrise/sunset for your current location?",
    )


    /** 줄 배열로 바뀌어 더는 쓰지 않는 긴 문단 키. */
    private val removedKeys = listOf(
        "settings_location_desc_map_switch_off",
        "settings_location_desc_map_switch_on",
        "settings_location_desc_weather_switch_off",
        "settings_location_desc_weather_switch_on",
        "settings_location_withdraw_message_map",
        "settings_location_withdraw_message_weather",
        "settings_location_withdraw_weather_change_switch_off",
        "settings_location_withdraw_weather_change_switch_on",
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
    fun `withdraw dialog picks the title and lines of the purpose and switch`() {
        val off = locationCopyFor(p2ScreenMapBasisEnabled = false)
        val on = locationCopyFor(p2ScreenMapBasisEnabled = true)
        listOf(off, on).forEach { copy ->
            assertEquals(R.string.settings_location_withdraw_title_map, locationWithdrawCopyFor(LocationPurpose.CURRENT_LOCATION, copy).title)
            assertEquals(R.array.settings_location_withdraw_lines_map, locationWithdrawCopyFor(LocationPurpose.CURRENT_LOCATION, copy).lines)
            assertEquals(R.string.settings_location_withdraw_title_weather, locationWithdrawCopyFor(LocationPurpose.WEATHER_AND_SUN, copy).title)
        }
        assertEquals(R.array.settings_location_withdraw_lines_weather_switch_off, locationWithdrawCopyFor(LocationPurpose.WEATHER_AND_SUN, off).lines)
        assertEquals(R.array.settings_location_withdraw_lines_weather_switch_on, locationWithdrawCopyFor(LocationPurpose.WEATHER_AND_SUN, on).lines)
    }

    @Test
    fun `switch off and on pick their own description blocks`() {
        assertEquals(
            LocationCopyRes(
                mapDescription = listOf(BulletBlockRes(null, R.array.settings_location_map_lines_switch_off)),
                weatherDescription = listOf(
                    BulletBlockRes(R.string.settings_location_weather_heading_allowed, R.array.settings_location_weather_switch_off_allowed_lines),
                    BulletBlockRes(R.string.settings_location_weather_heading_off, R.array.settings_location_weather_switch_off_off_lines),
                    BulletBlockRes(R.string.settings_location_weather_heading_saved, R.array.settings_location_weather_saved_lines),
                ),
                weatherWithdrawLines = R.array.settings_location_withdraw_lines_weather_switch_off,
            ),
            locationCopyFor(p2ScreenMapBasisEnabled = false),
        )
        assertEquals(
            LocationCopyRes(
                mapDescription = listOf(BulletBlockRes(null, R.array.settings_location_map_lines_switch_on)),
                weatherDescription = listOf(
                    BulletBlockRes(null, R.array.settings_location_weather_switch_on_top_lines),
                    BulletBlockRes(R.string.settings_location_weather_heading_allowed, R.array.settings_location_weather_switch_on_allowed_lines),
                    BulletBlockRes(R.string.settings_location_weather_heading_off, R.array.settings_location_weather_switch_on_off_lines),
                    BulletBlockRes(R.string.settings_location_weather_heading_saved, R.array.settings_location_weather_saved_lines),
                ),
                weatherWithdrawLines = R.array.settings_location_withdraw_lines_weather_switch_on,
            ),
            locationCopyFor(p2ScreenMapBasisEnabled = true),
        )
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
