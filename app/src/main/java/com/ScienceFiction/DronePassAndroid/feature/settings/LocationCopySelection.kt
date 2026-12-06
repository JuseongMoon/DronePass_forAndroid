package com.ScienceFiction.DronePassAndroid.feature.settings

import androidx.annotation.StringRes
import com.ScienceFiction.DronePassAndroid.R
import com.ScienceFiction.DronePassAndroid.core.location.SavedAlarmCenter
import com.ScienceFiction.DronePassAndroid.service.SunAlarmBasis
import com.ScienceFiction.DronePassAndroid.service.sunAlarmBasisFor

/**
 * 설정의 위치정보 설명과 P2 철회 창의 {바뀌는 것}(D-119 4-2·4-4 A-2).
 * 원격 스위치 `features.p2ScreenMapBasis.enabled` 한 값으로 고르므로 A본과 B본이 섞이지 않는다.
 */
internal data class LocationCopyRes(
    @StringRes val mapDescription: Int,
    @StringRes val weatherDescription: Int,
    @StringRes val weatherWithdrawChange: Int,
)

internal fun locationCopyFor(p2ScreenMapBasisEnabled: Boolean): LocationCopyRes = if (p2ScreenMapBasisEnabled) {
    LocationCopyRes(
        mapDescription = R.string.settings_location_desc_map_switch_on,
        weatherDescription = R.string.settings_location_desc_weather_switch_on,
        weatherWithdrawChange = R.string.settings_location_withdraw_weather_change_switch_on,
    )
} else {
    LocationCopyRes(
        mapDescription = R.string.settings_location_desc_map_switch_off,
        weatherDescription = R.string.settings_location_desc_weather_switch_off,
        weatherWithdrawChange = R.string.settings_location_withdraw_weather_change_switch_off,
    )
}

/** 설정의 일출·일몰 알림 기준 라벨(D-119 4-3, 세 가지). */
internal enum class SunAlarmBasisLabel(@StringRes val labelRes: Int) {
    /** P2 동의와 권한이 있다. */
    DEVICE(R.string.settings_sun_alarm_basis_device),

    /** 그 밖이고 이용자가 옮겨 저장한 지도 위치가 있다(또는 설정을 읽지 못해 있는지 모른다). */
    MAP(R.string.settings_sun_alarm_basis_map),

    /** 그 밖이고 저장된 곳이 없어 예약되지 않는다. */
    MAP_NONE_SAVED(R.string.settings_sun_alarm_basis_map_none_saved),
}

/**
 * 알림 복구 담당과 같은 규칙([sunAlarmBasisFor])으로 기준을 고른다. 저장된 위치를 아직 확인하지 못했으면(null)
 * 지도 기준 라벨을 숨긴다.
 */
internal fun sunAlarmBasisLabelFor(
    weatherAllowed: Boolean,
    permissionGranted: Boolean,
    savedCenter: SavedAlarmCenter?,
): SunAlarmBasisLabel? {
    if (sunAlarmBasisFor(weatherAllowed, permissionGranted, mapCenterAvailable = true) == SunAlarmBasis.DEVICE) {
        return SunAlarmBasisLabel.DEVICE
    }
    return when (savedCenter) {
        null -> null
        SavedAlarmCenter.NONE -> SunAlarmBasisLabel.MAP_NONE_SAVED
        SavedAlarmCenter.SAVED, SavedAlarmCenter.UNREADABLE -> SunAlarmBasisLabel.MAP
    }
}

/**
 * 알림 섹션 아래 안내(D-119 4-4 B). 일출·일몰 알림이 켜져 있으면 공통 문장을 늘 보이고,
 * '저장된 중심이 없음'이면 그 앞 문장을 함께 보인다. 설정을 읽지 못한 경우에는 지도를 옮기라고 하지 않는다.
 */
internal fun sunAlarmNoticeRes(alarmsEnabled: Boolean, label: SunAlarmBasisLabel?): List<Int> = when {
    !alarmsEnabled -> emptyList()
    label == SunAlarmBasisLabel.MAP_NONE_SAVED -> listOf(
        R.string.settings_sun_alarm_no_saved_center_notice,
        R.string.settings_sun_alarm_pending_notice,
    )
    else -> listOf(R.string.settings_sun_alarm_pending_notice)
}
