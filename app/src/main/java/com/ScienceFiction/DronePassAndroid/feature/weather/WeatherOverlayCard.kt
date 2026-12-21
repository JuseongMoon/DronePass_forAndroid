package com.ScienceFiction.DronePassAndroid.feature.weather

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.res.stringResource
import androidx.compose.runtime.remember
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowUpward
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ScienceFiction.DronePassAndroid.core.util.WeatherCodeMapper
import com.ScienceFiction.DronePassAndroid.domain.model.WeatherCondition
import com.ScienceFiction.DronePassAndroid.core.util.interpolateTemperatureColor
import com.ScienceFiction.DronePassAndroid.core.util.nextSunEvent
import com.ScienceFiction.DronePassAndroid.domain.model.CurrentWeatherData
import com.ScienceFiction.DronePassAndroid.feature.timemachine.TimeMachineCardValues
import androidx.compose.ui.draw.alpha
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
 *
 * [timeMachine] 이 있으면 그 시각의 값을 보인다(D-59). 풍향이 없으면 화살표는 자리만 남긴다.
 * null 이면 지금 동작 그대로다.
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
    /** 칸마다 바뀌는 값이라 이 카드 안에서만 읽는다. */
    timeMachineCards: () -> TimeMachineCardValues? = { null },
    basis: WeatherLocationBasis? = null,
) {
    val timeMachine = timeMachineCards()
    val now = rememberSunEventNow(utcOffsetSeconds, sunriseTimes, sunsetTimes)
    // 타임머신 값이 있으면 지금의 해 이벤트는 계산하지 않는다(칸마다 일출·일몰 문자열을 다시 읽지 않게)
    val currentSunEvent = if (timeMachine == null) {
        nextSunEvent(
            sunriseIsoList = sunriseTimes,
            sunsetIsoList = sunsetTimes,
            now = now,
        )
    } else {
        null
    }
    val isNextSunset = timeMachine?.sunToSunset ?: currentSunEvent?.isNextSunset ?: false
    val sunText = timeMachine?.sunText ?: currentSunEvent?.timeUntilFormatted.orEmpty()
    val temperature = if (timeMachine != null) timeMachine.temperature else currentWeather?.temperature
    val windDirection = if (timeMachine != null) timeMachine.windDirection else currentWeather?.windDirection
    val condition = if (timeMachine != null) timeMachine.condition else currentWeather?.condition
    val precipitation = if (timeMachine != null) timeMachine.precipitation else currentWeather?.precipitation
    val showsWindArrow = timeMachine == null || timeMachine.windDirection != null
    val temperatureText = weatherOverlayTemperatureText(temperature)
    val windRotationDegrees = weatherOverlayWindRotationDegrees(windDirection)
    val temperatureColor = interpolateTemperatureColor(temperature)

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
                        condition = condition,
                        precipitation = precipitation,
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
                        .alpha(if (showsWindArrow) 1f else 0f)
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
                            isSunrise = resolveSunEventOverlayIcon(isNextSunset) ==
                                SunEventOverlayIcon.Sunrise,
                        ),
                    ),
                    contentDescription = null,
                    tint = SunEventColor,
                    modifier = Modifier.size(WeatherOverlayCardIconSize),
                )
                // 기준(D-119)은 카드에 그리지 않는다(D-132, 3.6.7 카드 모양 그대로). TalkBack 만 카드 끝에서 날씨 시트의
                // 라벨 글자를 읽는다. 날씨 값이 없거나 오류가 있으면(basis == null) 읽지 않는다.
                val timeDescription = weatherOverlayTimeDescription(
                    timeText = sunText,
                    basisLabel = basis?.let { stringResource(it.labelRes) },
                )
                Text(
                    text = sunText,
                    fontSize = WeatherOverlayCardTextSize,
                    fontWeight = FontWeight.Bold,
                    color = SunEventColor,
                    modifier = if (timeDescription != null) {
                        Modifier.semantics { contentDescription = timeDescription }
                    } else {
                        Modifier
                    },
                )
            }
        }
    }
}

/** 카드 마지막 글자의 TalkBack 설명: 남은 시간 뒤에 기준 라벨을 붙인다. 기준이 없으면 글자 그대로 읽는다. */
internal fun weatherOverlayTimeDescription(timeText: String, basisLabel: String?): String? =
    basisLabel?.let { "$timeText $it" }
