package com.ScienceFiction.DronePassAndroid.feature.settings

import com.ScienceFiction.DronePassAndroid.R
import com.ScienceFiction.DronePassAndroid.core.location.SavedAlarmCenter
import com.ScienceFiction.DronePassAndroid.feature.weather.WeatherError
import com.ScienceFiction.DronePassAndroid.feature.weather.WeatherLocationBasis
import com.ScienceFiction.DronePassAndroid.feature.weather.displayedWeatherBasis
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
 */
class D119LocationCopyTest {

    private val confirmed: Map<String, Pair<String, String>> = mapOf(
        "settings_location_desc_map_switch_off" to ("켜면 지도에 기기의 실제 위치(현재 위치)를 점으로 표시합니다. 앱이 스스로 지도를 옮기거나 따라가지 않습니다. 끄면 표시하지 않습니다. '내 위치' 버튼은 '현재 위치의 날씨·일출/일몰 정보와 알림'도 켜고 기기의 위치 권한을 허용한 경우에만 보이며, 누르면 지도를 기기의 실제 위치로 한 번 옮깁니다.\n지도를 옮기면('내 위치' 버튼으로 옮긴 경우 포함) 그곳이 다음에 앱을 열 때의 시작 위치로 기기에 저장됩니다. 화면의 날씨·일출/일몰과 일출·일몰 알림의 기준은 이 항목과 관계없이 '현재 위치의 날씨·일출/일몰 정보와 알림'의 설명을 따릅니다." to "When on, your device’s actual location (current location) is shown as a dot on the map. The app doesn’t move the map or follow your location on its own. When off, it isn’t shown. The My Location button appears only when ‘Weather, sunrise/sunset information and alerts for my current location’ is also on and location access is allowed on your device, and tapping it moves the map to your device’s actual location once.\nWhen you move the map (including with the My Location button), that area is saved on your device as the starting point for the next time you open the app. Regardless of this setting, what on-screen weather, sunrise/sunset, and sunrise/sunset alerts are based on follows the description of ‘Weather, sunrise/sunset information and alerts for my current location’."),
        "settings_location_desc_weather_switch_off" to ("켜고 기기의 위치 권한을 허용하면 기기의 실제 위치(현재 위치)를 기준으로 화면의 날씨·일출/일몰을 표시하고 일출·일몰 알림을 예약합니다. 지도를 옮겨도 이 기준은 바뀌지 않습니다.\n끄거나 기기의 위치 권한이 꺼져 있으면 화면의 날씨·일출/일몰은 지도에서 보는 곳을, 일출·일몰 알림은 마지막으로 지도를 옮긴 곳을 기준으로 합니다. 지도를 옮긴 곳이 저장돼 있지 않으면 알림은 예약되지 않으며, 기준이 바뀐 뒤에는 새로 예약될 때까지 알림이 오지 않을 수 있습니다.\n끄거나 위치 권한이 꺼져 있으면 '내 위치' 버튼은 보이지 않습니다. 끄면 버튼으로 옮겨 저장된 위치를 지웁니다. 위치 권한만 꺼져 있는 동안에는 그 위치를 지우지 않지만 시작 위치나 알림 기준으로 쓰지 않으며, 권한을 다시 허용하면 다시 씁니다." to "When this is on and location access is allowed on your device, on-screen weather and sunrise/sunset are shown for your device’s actual location (current location), and sunrise/sunset alerts are scheduled for it. Moving the map doesn’t change this.\nWhen off, or when location access is off on your device, on-screen weather and sunrise/sunset are based on the area you’re viewing on the map, and sunrise/sunset alerts on the last place you moved the map to. If no such place is saved, alerts aren’t scheduled, and after the basis changes, they may not arrive until new ones are scheduled.\nWhen this is off, or location access is off, the My Location button isn’t shown. Turning this off deletes the location saved by moving the map with the button. While only location access is off, that location isn’t deleted, but it isn’t used as the starting point or for alerts; it’s used again once access is allowed."),
        "settings_location_desc_map_switch_on" to ("켜면 지도에 기기의 실제 위치(현재 위치)를 점으로 표시합니다. 앱이 스스로 지도를 옮기거나 따라가지 않습니다. 끄면 표시하지 않습니다. '내 위치' 버튼은 '현재 위치의 날씨·일출/일몰 정보와 알림'도 켜고 기기의 위치 권한을 허용한 경우에만 보입니다. 이 버튼으로 옮긴 곳은 날씨·일출/일몰의 기준이 되어 기기의 실제 위치를 날씨 조회에 쓰기 때문입니다.\n화면의 날씨·일출/일몰은 이 항목과 관계없이 지도에서 보는 곳을 기준으로 합니다. 지도를 옮기면 그곳이 새 기준이 되고, 다음에 앱을 열 때의 시작 위치로 기기에 저장됩니다. '내 위치' 버튼으로 옮기면 그때의 기기 위치가 기준이 되며 같은 방식으로 저장됩니다. 일출·일몰 알림의 기준은 '현재 위치의 날씨·일출/일몰 정보와 알림'의 설명을 따릅니다." to "When on, your device’s actual location (current location) is shown as a dot on the map. The app doesn’t move the map or follow your location on its own. When off, it isn’t shown. The My Location button appears only when ‘Weather, sunrise/sunset information and alerts for my current location’ is also on and location access is allowed on your device, because the place you move the map to with it becomes the basis for weather and sunrise/sunset, which uses your device’s actual location for weather lookups.\nRegardless of this setting, on-screen weather and sunrise/sunset are based on the area you’re viewing on the map. When you move the map, that area becomes the new basis and is saved on your device as the starting point for the next time you open the app. If you move it with the My Location button, your device’s location at that moment becomes the basis and is saved the same way. Sunrise/sunset alerts follow the description of ‘Weather, sunrise/sunset information and alerts for my current location’."),
        "settings_location_desc_weather_switch_on" to ("켜고 기기의 위치 권한을 허용하면 기기의 실제 위치(현재 위치)를 기준으로 일출·일몰 알림을 예약합니다. 화면의 날씨·일출/일몰은 이 항목과 관계없이 지도에서 보는 곳을 기준으로 합니다.\n끄거나 기기의 위치 권한이 꺼져 있으면 일출·일몰 알림은 마지막으로 지도를 옮긴 곳을 기준으로 예약합니다. 지도를 옮긴 곳이 저장돼 있지 않으면 알림은 예약되지 않으며, 기준이 바뀐 뒤에는 새로 예약될 때까지 알림이 오지 않을 수 있습니다.\n끄거나 위치 권한이 꺼져 있으면 '내 위치' 버튼은 보이지 않습니다. 끄면 버튼으로 옮겨 저장된 위치를 지웁니다. 위치 권한만 꺼져 있는 동안에는 그 위치를 지우지 않지만 시작 위치나 알림 기준으로 쓰지 않으며, 권한을 다시 허용하면 다시 씁니다." to "When this is on and location access is allowed on your device, sunrise/sunset alerts are scheduled for your device’s actual location (current location). On-screen weather and sunrise/sunset are based on the area you’re viewing on the map regardless of this setting.\nWhen off, or when location access is off on your device, sunrise/sunset alerts are scheduled for the last place you moved the map to. If no such place is saved, alerts aren’t scheduled, and after the basis changes, they may not arrive until new ones are scheduled.\nWhen this is off, or location access is off, the My Location button isn’t shown. Turning this off deletes the location saved by moving the map with the button. While only location access is off, that location isn’t deleted, but it isn’t used as the starting point or for alerts; it’s used again once access is allowed."),
        "weather_basis_map_center" to ("기준: 지도에서 보는 곳" to "Based on: the area you’re viewing on the map"),
        "weather_basis_device_location" to ("기준: 기기의 실제 위치 · 지도를 옮겨도 바뀌지 않음" to "Based on: your device’s actual location · doesn’t change when you move the map"),
        "settings_sun_alarm_basis_device" to ("알림 기준: 기기의 실제 위치" to "Alerts based on: your device’s actual location"),
        "settings_sun_alarm_basis_map" to ("알림 기준: 마지막으로 지도를 옮긴 곳" to "Alerts based on: the last place you moved the map to"),
        "settings_sun_alarm_basis_map_none_saved" to ("알림 기준: 마지막으로 지도를 옮긴 곳 · 아직 없어 예약되지 않음" to "Alerts based on: the last place you moved the map to · none saved yet, so none are scheduled"),
        "settings_location_withdraw_message_map" to ("지도 현재 위치 표시 동의를 철회할까요? 지도에서 기기의 실제 위치 표시와 '내 위치' 버튼을 끄고, 버튼으로 옮겨 저장한 위치와 앱의 위치정보 이용 기록에 있는 이 기능의 항목을 삭제합니다. 이용 기록이 회사 서버에 업로드된 것을 앱에서 확인한 적이 있으면, 이 기능의 서버 기록 삭제도 요청합니다." to "Withdraw consent to show your current location on the map? We’ll turn off the display of your device’s actual location and the My Location button, and delete the location saved by moving the map with the button and this feature’s entries from Location Usage History in the app. If the app has ever confirmed that usage history was uploaded to the Company’s server, we’ll also request deletion of this feature’s records there."),
        "settings_location_withdraw_message_weather" to ("현재 위치 날씨·일출/일몰 동의를 철회할까요? %1\$s 일출·일몰 알림은 새로 예약될 때까지 오지 않을 수 있습니다. '내 위치' 버튼이 사라지고, 이 기능에 쓰려고 저장한 기기의 위치('내 위치' 버튼으로 옮겨 저장한 위치 포함)와 앱의 위치정보 이용 기록에 있는 이 기능의 항목을 삭제합니다. 이용 기록이 회사 서버에 업로드된 것을 앱에서 확인한 적이 있으면, 이 기능의 서버 기록 삭제도 요청합니다." to "Withdraw consent to weather and sunrise/sunset for your current location? %1\$s You may not receive sunrise/sunset alerts until new ones are scheduled. The My Location button will disappear, and we’ll delete your device location saved for this feature (including the location saved by moving the map with the My Location button) and this feature’s entries from Location Usage History in the app. If the app has ever confirmed that usage history was uploaded to the Company’s server, we’ll also request deletion of this feature’s records there."),
        "settings_location_withdraw_weather_change_switch_off" to ("화면의 날씨·일출/일몰은 지도에서 보는 곳 기준으로, 일출·일몰 알림은 마지막으로 지도를 옮긴 곳 기준으로 바뀝니다." to "On-screen weather and sunrise/sunset will switch to the area you’re viewing on the map, and sunrise/sunset alerts to the last place you moved the map to."),
        "settings_location_withdraw_weather_change_switch_on" to ("일출·일몰 알림이 마지막으로 지도를 옮긴 곳 기준으로 바뀝니다." to "Sunrise/sunset alerts will switch to the last place you moved the map to."),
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
        // 옛 D-113 설명 키는 A본·B본으로 나뉘었다.
        assertNull(strings("values")["settings_location_desc_map"])
        assertNull(strings("values")["settings_location_desc_weather"])
    }

    @Test
    fun `settings description and withdraw change follow one switch value`() {
        assertEquals(
            LocationCopyRes(
                R.string.settings_location_desc_map_switch_off,
                R.string.settings_location_desc_weather_switch_off,
                R.string.settings_location_withdraw_weather_change_switch_off,
            ),
            locationCopyFor(p2ScreenMapBasisEnabled = false),
        )
        assertEquals(
            LocationCopyRes(
                R.string.settings_location_desc_map_switch_on,
                R.string.settings_location_desc_weather_switch_on,
                R.string.settings_location_withdraw_weather_change_switch_on,
            ),
            locationCopyFor(p2ScreenMapBasisEnabled = true),
        )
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
    fun `map card shows the basis as an icon that TalkBack reads with the label text`() {
        val card = File(resRoot.parentFile, "java/com/ScienceFiction/DronePassAndroid/feature/weather/WeatherOverlayCard.kt").readText()
        val basisBlock = card.substringAfter("if (basis != null) {").substringBefore("\n            }\n")
        assertTrue(basisBlock.contains("contentDescription = stringResource(basis.labelRes)"))
        assertTrue(!basisBlock.contains("Text("))
        assertEquals(1, Regex("""basis\.labelRes""").findAll(card).count())
        // 날씨 시트는 글자 라벨을 유지한다.
        val sheet = File(resRoot.parentFile, "java/com/ScienceFiction/DronePassAndroid/feature/weather/WeatherForecastScreen.kt").readText()
        assertTrue(sheet.contains("text = stringResource(basis.labelRes)"))
    }
}
