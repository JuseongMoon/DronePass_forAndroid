package com.ScienceFiction.DronePassAndroid.feature.weather

import com.ScienceFiction.DronePassAndroid.ui.theme.IosSecondaryLabel
import androidx.compose.runtime.remember
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ScienceFiction.DronePassAndroid.core.util.WeatherCodeMapper
import com.ScienceFiction.DronePassAndroid.domain.model.WeatherCondition
import com.ScienceFiction.DronePassAndroid.core.util.interpolateTemperatureColor
import com.ScienceFiction.DronePassAndroid.core.util.nextSunEvent
import com.ScienceFiction.DronePassAndroid.domain.model.CurrentWeatherData
import java.util.Locale

// iOS MainFloatingButtonView.weatherWindIconButton 의 색상을 그대로 매핑.
private val WeatherIconColor = Color(0xFF007AFF) // iOS .blue
private val WindArrowColor = Color(0xFF30B0C7) // iOS .teal
private val SunEventColor = Color(0xFFFF9500) // iOS .orange

internal val WeatherOverlayCardHorizontalPadding = 12.dp
internal val WeatherOverlayCardVerticalPadding = 8.dp
internal val WeatherOverlayCardCornerRadius = 12.dp
internal val WeatherOverlayCardShadowElevation = 4.dp
internal val WeatherOverlayCardGroupSpacing = 8.dp
internal val WeatherOverlayCardRowSpacing = 8.dp
// iOS .system(size: 21, weight: .semibold) 글리프는 Material 21dp 아이콘보다 커서 24dp 로 맞춘다.
internal val WeatherOverlayCardIconSize = 24.dp
internal val WeatherOverlayCardTextSize = 16.sp
internal val WeatherOverlayCardBasisTextSize = 10.sp
internal val WeatherOverlayCardBasisIconSize = 11.dp
internal val WeatherOverlayCardBasisSpacing = 3.dp
// 확정 라벨(D-119)은 한 줄로 두면 카드가 화면 밖으로 넓어져 잘린다. 글자는 그대로 두고 이 폭 안에서 줄을 바꾼다.
internal val WeatherOverlayCardBasisMaxWidth = 150.dp
internal val WeatherOverlayCardBasisLineHeight = 12.sp

internal enum class SunEventOverlayIcon {
    Sunset,
    Sunrise,
}

internal fun resolveSunEventOverlayIcon(isNextSunset: Boolean): SunEventOverlayIcon =
    if (isNextSunset) SunEventOverlayIcon.Sunset else SunEventOverlayIcon.Sunrise

internal fun resolveWeatherOverlayWeatherIcon(
    condition: WeatherCondition?,
    precipitation: Double?,
): ImageVector = WeatherCodeMapper.conditionIcon(condition, precipitation)

internal fun weatherOverlayTemperatureText(temperature: Double?): String =
    temperature?.let {
        String.format(Locale.ROOT, "%.0f°", it)
    } ?: "-"

internal fun weatherOverlayWindRotationDegrees(windDirection: Double?): Float =
    ((windDirection ?: 0.0) + 180.0).toFloat()

/**
 * 지도 화면 우측 하단의 날씨/풍향/일출일몰 floating 카드.
 * iOS `MainFloatingButtonView.weatherWindIconButton` 와 1:1 매핑.
 *
 *  - 윗줄: `날씨 아이콘(.blue)` + `풍향 화살표(.teal, windDir+180° 회전)` + `온도(6단계 그라데이션 색)`
 *  - 아랫줄: `다음 sun event 아이콘(.orange)` + `남은 시간 "HH:MM"(.orange)`
 *
 * `currentWeather` 가 null 이어도 카드 자체는 항상 표시되고 값은 "-" / "--:--" 로 폴백한다
 * (iOS WeatherManager 의 nil 처리와 동일).
 */
@Composable
fun WeatherOverlayCard(
    currentWeather: CurrentWeatherData?,
    sunrise: String?,
    sunset: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    sunriseTimes: List<String> = sunrise?.let(::listOf) ?: emptyList(),
    sunsetTimes: List<String> = sunset?.let(::listOf) ?: emptyList(),
    utcOffsetSeconds: Int? = null,
    basis: WeatherLocationBasis? = null,
) {
    val now = rememberSunEventNow(utcOffsetSeconds)
    val sunEvent = nextSunEvent(
        sunriseIsoList = sunriseTimes,
        sunsetIsoList = sunsetTimes,
        now = now,
    )
    val temperatureText = weatherOverlayTemperatureText(currentWeather?.temperature)
    val windRotationDegrees = weatherOverlayWindRotationDegrees(currentWeather?.windDirection)
    val temperatureColor = interpolateTemperatureColor(currentWeather?.temperature)

    // iOS .buttonStyle(.plain): 누름 효과 없음
    Surface(
        modifier = modifier.clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            onClick = onClick,
        ),
        shape = RoundedCornerShape(WeatherOverlayCardCornerRadius),
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = WeatherOverlayCardShadowElevation,
    ) {
        Column(
            modifier = Modifier.padding(
                horizontal = WeatherOverlayCardHorizontalPadding,
                vertical = WeatherOverlayCardVerticalPadding,
            ),
            verticalArrangement = Arrangement.spacedBy(WeatherOverlayCardGroupSpacing),
            // iOS VStack 기본 정렬(.center): 폭이 좁은 아랫줄(일출/일몰 + 남은 시간)을 카드 가운데에 둔다.
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // 윗줄: 날씨 + 풍향 + 온도 — iOS HStack(spacing: 8)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(WeatherOverlayCardRowSpacing),
            ) {
                Icon(
                    imageVector = resolveWeatherOverlayWeatherIcon(
                        condition = currentWeather?.condition,
                        precipitation = currentWeather?.precipitation,
                    ),
                    contentDescription = null,
                    tint = WeatherIconColor,
                    modifier = Modifier.size(WeatherOverlayCardIconSize),
                )
                Icon(
                    imageVector = Icons.Default.ArrowUpward,
                    contentDescription = null,
                    tint = WindArrowColor,
                    modifier = Modifier
                        .size(WeatherOverlayCardIconSize)
                        .rotate(windRotationDegrees),
                )
                Text(
                    text = temperatureText,
                    fontSize = WeatherOverlayCardTextSize,
                    fontWeight = FontWeight.Bold,
                    color = temperatureColor,
                )
            }

            // 아랫줄: 다음 sun event 아이콘 + 남은 시간 — iOS HStack(spacing: 8)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(WeatherOverlayCardRowSpacing),
            ) {
                Icon(
                    painter = painterResource(
                        iosSunEventDrawableRes(
                            isSunrise = resolveSunEventOverlayIcon(sunEvent.isNextSunset) ==
                                SunEventOverlayIcon.Sunrise,
                        ),
                    ),
                    contentDescription = null,
                    tint = SunEventColor,
                    modifier = Modifier.size(WeatherOverlayCardIconSize),
                )
                Text(
                    text = sunEvent.timeUntilFormatted,
                    fontSize = WeatherOverlayCardTextSize,
                    fontWeight = FontWeight.Bold,
                    color = SunEventColor,
                )
            }

            // 기준 라벨: 값 바로 아래에 두고, 날씨 시트와 같은 기준 값으로 표시한다(값과 라벨이 늘 같게).
            // 기준을 아직 모르면(첫 응답 전·위치 없음) 시트처럼 숨긴다.
            if (basis != null) {
                Row(
                    modifier = Modifier.widthIn(max = WeatherOverlayCardBasisMaxWidth),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(WeatherOverlayCardBasisSpacing),
                ) {
                    Icon(
                        imageVector = if (basis == WeatherLocationBasis.DEVICE) Icons.Default.MyLocation else Icons.Default.Map,
                        contentDescription = null,
                        tint = IosSecondaryLabel,
                        modifier = Modifier.size(WeatherOverlayCardBasisIconSize),
                    )
                    Text(
                        text = stringResource(basis.labelRes),
                        fontSize = WeatherOverlayCardBasisTextSize,
                        lineHeight = WeatherOverlayCardBasisLineHeight,
                        color = IosSecondaryLabel,
                    )
                }
            }
        }
    }
}
