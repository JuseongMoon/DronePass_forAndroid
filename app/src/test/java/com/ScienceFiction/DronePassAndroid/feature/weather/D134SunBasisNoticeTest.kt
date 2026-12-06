package com.ScienceFiction.DronePassAndroid.feature.weather

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** D-134: 3.6.8 처음 한 번 기준 안내. 문구는 regulatory 4-15-1 글자다(대표가 이미지를 보고 확정). */
class D134SunBasisNoticeTest {

    @Test
    fun `shows only with consent, permission, a loaded config with the switch off, and not shown before`() {
        assertTrue(shouldShowSunBasisNotice(true, true, true, false, false))
        assertFalse("P2 동의 없음", shouldShowSunBasisNotice(false, true, true, false, false))
        assertFalse("권한 없음", shouldShowSunBasisNotice(true, false, true, false, false))
        assertFalse("원격 설정을 받기 전", shouldShowSunBasisNotice(true, true, false, false, false))
        assertFalse("스위치 켜짐", shouldShowSunBasisNotice(true, true, true, true, false))
        assertFalse("이미 띄움", shouldShowSunBasisNotice(true, true, true, false, true))
    }

    @Test
    fun `waits until every launch dialog and permission request is done`() {
        assertTrue(canShowLaunchNotice(false, false, true, true, false))
        assertFalse(canShowLaunchNotice(true, false, true, true, false))
        assertFalse(canShowLaunchNotice(false, true, true, true, false))
        assertFalse(canShowLaunchNotice(false, false, false, true, false))
        assertFalse(canShowLaunchNotice(false, false, true, false, false))
        assertFalse(canShowLaunchNotice(false, false, true, true, true))
    }

    @Test
    fun `the shown flag has its own key`() {
        assertEquals("sun_basis_notice_368_shown", SunBasisNoticeShownKey.name)
    }

    @Test
    fun `wording matches the regulatory copy`() {
        val expected = mapOf(
            "values" to ("날씨·일출/일몰 기준 안내" to listOf(
                "'현재 위치의 날씨·일출/일몰 정보와 알림'을 켜고 위치 권한을 허용해 두셔서, 지금은 화면의 날씨·일출/일몰이 기기의 실제 위치 기준이며 지도를 옮겨도 바뀌지 않습니다.",
                "12월 7일 공지한 서비스 변경에 따라, 화면 정보가 지도와 맞도록 1월 6일 이후에는 지도에서 보는 곳 기준으로 바뀝니다.",
                "날씨를 누르면 기준을 볼 수 있습니다.",
            )),
            "values-en" to ("What weather and sunrise/sunset are based on" to listOf(
                "Because ‘Weather, sunrise/sunset information and alerts for my current location’ is on and location access is allowed, on-screen weather and sunrise/sunset are currently based on your device’s actual location and don’t change when you move the map.",
                "Under the service change announced on December 7, this will switch to the area you’re viewing on the map on or after January 6, so the information matches the map.",
                "Tap the weather to see what it’s based on.",
            )),
        )
        expected.forEach { (dir, copy) ->
            val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File(resRoot, "$dir/strings.xml"))
            val strings = document.getElementsByTagName("string")
            val title = (0 until strings.length).map { strings.item(it) as Element }
                .first { it.getAttribute("name") == "sun_basis_notice_title" }.textContent
            val arrays = document.getElementsByTagName("string-array")
            val lines = (0 until arrays.length).map { arrays.item(it) as Element }
                .first { it.getAttribute("name") == "sun_basis_notice_lines" }
                .getElementsByTagName("item").let { items -> (0 until items.length).map { items.item(it).textContent } }
            assertEquals(dir, copy.first, title.replace("\\'", "'"))
            assertEquals(dir, copy.second, lines.map { it.replace("\\'", "'") })
        }
    }

    private val resRoot: File = listOf("src/main/res", "app/src/main/res")
        .map { File(File(requireNotNull(System.getProperty("user.dir"))), it) }
        .first { it.isDirectory }
}
