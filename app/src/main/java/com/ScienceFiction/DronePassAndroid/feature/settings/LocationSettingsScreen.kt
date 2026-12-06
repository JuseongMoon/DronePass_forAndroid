package com.ScienceFiction.DronePassAndroid.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ScienceFiction.DronePassAndroid.R
import com.ScienceFiction.DronePassAndroid.core.location.LocationPurpose
import com.ScienceFiction.DronePassAndroid.ui.component.BulletBlockRes
import com.ScienceFiction.DronePassAndroid.ui.component.BulletBlocks
import com.ScienceFiction.DronePassAndroid.ui.component.InsetGroupedDivider
import com.ScienceFiction.DronePassAndroid.ui.component.InsetGroupedRow
import com.ScienceFiction.DronePassAndroid.ui.component.InsetGroupedRowHorizontalPadding
import com.ScienceFiction.DronePassAndroid.ui.component.InsetGroupedSection
import com.ScienceFiction.DronePassAndroid.ui.component.InsetGroupedSectionSpacing
import com.ScienceFiction.DronePassAndroid.ui.component.InsetGroupedToggleRow
import com.ScienceFiction.DronePassAndroid.ui.component.SheetLargeTitleContentGap
import com.ScienceFiction.DronePassAndroid.ui.component.SheetLargeTitleHeader
import com.ScienceFiction.DronePassAndroid.ui.theme.IosSystemGroupedBackground

/** 위치정보 화면의 스위치 수. 설정 첫 화면에는 '켜짐 2개 중 n개'처럼 켜진 개수만 보인다. */
internal const val LocationConsentToggleCount = 2

internal fun locationConsentOnCount(currentLocationAllowed: Boolean, weatherAndSunAllowed: Boolean): Int =
    listOf(currentLocationAllowed, weatherAndSunAllowed).count { it }

/** 철회 확인 창: 제목 한 줄 + 글머리 줄. */
internal data class LocationWithdrawCopy(val title: Int, val lines: Int)

internal fun locationWithdrawCopyFor(purpose: LocationPurpose, copy: LocationCopyRes): LocationWithdrawCopy = when (purpose) {
    LocationPurpose.CURRENT_LOCATION -> LocationWithdrawCopy(
        R.string.settings_location_withdraw_title_map,
        R.array.settings_location_withdraw_lines_map,
    )
    // P2 철회 창의 줄은 설명과 같은 원격 스위치 값으로 고른다(v2 3-4A·3-4B).
    LocationPurpose.WEATHER_AND_SUN -> LocationWithdrawCopy(
        R.string.settings_location_withdraw_title_weather,
        copy.weatherWithdrawLines,
    )
}

/**
 * 설정 → 위치정보(한 단계 안쪽, D-130). 설명은 원격 스위치로 고른 A본 또는 B본([copy])이다. 스위치 두 개와 각 개조식 설명, 기기 권한 안내, 이용 기록.
 * 켜기는 동의 화면에서만 저장하고, 끄기는 확인 창을 거쳐 그 목적만 철회한다(설정 화면이 처리한다).
 */
@Composable
internal fun LocationSettingsScreen(
    copy: LocationCopyRes,
    currentLocationAllowed: Boolean,
    weatherAndSunAllowed: Boolean,
    onToggle: (purpose: LocationPurpose, turnOn: Boolean) -> Unit,
    onOpenUsageHistory: () -> Unit,
    onOpenDeviceSettings: () -> Unit,
    onClose: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(IosSystemGroupedBackground),
    ) {
        SheetLargeTitleHeader(
            title = stringResource(R.string.settings_section_location),
            closeText = stringResource(R.string.common_close),
            onClose = onClose,
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(top = SheetLargeTitleContentGap, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(InsetGroupedSectionSpacing),
        ) {
            InsetGroupedSection {
                InsetGroupedToggleRow(
                    title = stringResource(R.string.location_consent_item_map),
                    checked = currentLocationAllowed,
                    onCheckedChange = { onToggle(LocationPurpose.CURRENT_LOCATION, it) },
                )
                InsetGroupedDivider()
                DescriptionBlocks(copy.mapDescription)
            }
            InsetGroupedSection {
                InsetGroupedToggleRow(
                    title = stringResource(R.string.location_consent_item_weather),
                    checked = weatherAndSunAllowed,
                    onCheckedChange = { onToggle(LocationPurpose.WEATHER_AND_SUN, it) },
                )
                InsetGroupedDivider()
                DescriptionBlocks(copy.weatherDescription)
            }
            InsetGroupedSection(header = stringResource(R.string.settings_location_permission_header)) {
                DescriptionLines(R.array.settings_location_permission_lines)
                InsetGroupedDivider()
                InsetGroupedRow(
                    title = stringResource(R.string.settings_location_open_settings),
                    titleColor = MaterialTheme.colorScheme.primary,
                    onClick = onOpenDeviceSettings,
                )
            }
            InsetGroupedSection {
                InsetGroupedRow(
                    title = stringResource(R.string.settings_location_history),
                    showChevron = true,
                    onClick = onOpenUsageHistory,
                )
            }
        }
    }
}

@Composable
private fun DescriptionBlocks(blocks: List<BulletBlockRes>) {
    BulletBlocks(
        blocks = blocks,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = InsetGroupedRowHorizontalPadding, vertical = 10.dp),
    )
}

@Composable
private fun DescriptionLines(lines: Int) {
    DescriptionBlocks(listOf(BulletBlockRes(heading = null, lines = lines)))
}
