package com.ScienceFiction.DronePassAndroid.feature.settings
import com.ScienceFiction.DronePassAndroid.core.location.hasLocationPermission
import com.ScienceFiction.DronePassAndroid.subscription.RemoteFeatureFlags
import com.ScienceFiction.DronePassAndroid.subscription.restoreResultMessageRes
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.foundation.lazy.rememberLazyListState
import com.ScienceFiction.DronePassAndroid.ui.component.IosMenuDivider
import com.ScienceFiction.DronePassAndroid.ui.component.IosDropdownMenu
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import com.ScienceFiction.DronePassAndroid.subscription.EntitlementState
import com.ScienceFiction.DronePassAndroid.subscription.LegacyKind
import com.ScienceFiction.DronePassAndroid.subscription.SubscriptionManageScreen
import com.ScienceFiction.DronePassAndroid.ui.theme.IosSystemOrange
import com.ScienceFiction.DronePassAndroid.ui.component.InsetGroupedRowHorizontalPadding
import com.ScienceFiction.DronePassAndroid.subscription.EarlyAccessBadge
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.ScienceFiction.DronePassAndroid.R
import com.ScienceFiction.DronePassAndroid.feature.auth.AuthState
import com.ScienceFiction.DronePassAndroid.feature.auth.LoginScreen
import com.ScienceFiction.DronePassAndroid.feature.drone.DroneListScreen
import com.ScienceFiction.DronePassAndroid.feature.tag.TagListScreen
import com.ScienceFiction.DronePassAndroid.feature.kp.KpForecastContent
import com.ScienceFiction.DronePassAndroid.feature.profile.ProfileScreen
import com.ScienceFiction.DronePassAndroid.feature.kp.KpSheetHeader
import com.ScienceFiction.DronePassAndroid.feature.kp.KpViewModel
import com.ScienceFiction.DronePassAndroid.core.location.LocationPurpose
import com.ScienceFiction.DronePassAndroid.ui.component.BulletLines
import com.ScienceFiction.DronePassAndroid.feature.legal.BusinessInfoScreen
import com.ScienceFiction.DronePassAndroid.feature.legal.LocationConsentSettingsViewModel
import com.ScienceFiction.DronePassAndroid.feature.legal.LocationUsageHistoryScreen
import com.ScienceFiction.DronePassAndroid.feature.weather.WeatherForecastContent
import com.ScienceFiction.DronePassAndroid.feature.weather.WeatherInfoTopic
import com.ScienceFiction.DronePassAndroid.feature.weather.WeatherSheetHeader
import com.ScienceFiction.DronePassAndroid.feature.weather.WeatherViewModel
import com.ScienceFiction.DronePassAndroid.ui.component.DronePassModalBottomSheet
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material.icons.filled.UnfoldMore
import com.ScienceFiction.DronePassAndroid.ui.component.InsetGroupedDivider
import com.ScienceFiction.DronePassAndroid.ui.component.InsetGroupedRow
import com.ScienceFiction.DronePassAndroid.ui.component.InsetGroupedSection
import com.ScienceFiction.DronePassAndroid.ui.component.InsetGroupedSectionSpacing
import com.ScienceFiction.DronePassAndroid.ui.component.InsetGroupedToggleRow
import com.ScienceFiction.DronePassAndroid.ui.theme.IosSecondaryLabel
import com.ScienceFiction.DronePassAndroid.ui.theme.IosSystemGroupedBackground
import com.ScienceFiction.DronePassAndroid.ui.theme.IosSystemGreen

internal data class LanguageSelectionAction(
    val languageToApply: AppLanguage?,
    val showRestartAlert: Boolean,
)

internal const val SettingsLoginSheetShowSkipLogin = false

internal fun resolveLanguageSelectionAction(
    selectedLanguage: AppLanguage,
    currentLanguage: AppLanguage,
): LanguageSelectionAction {
    return if (selectedLanguage == currentLanguage) {
        LanguageSelectionAction(languageToApply = null, showRestartAlert = false)
    } else {
        LanguageSelectionAction(languageToApply = selectedLanguage, showRestartAlert = true)
    }
}

/**
 * 설정 화면.
 *
 * iOS `SettingView` 와 동일하게 드론 관리, 앱 정보, 패치노트는 설정 목록을 push 하지 않고
 * 각각 sheet 로 표시한다. 약관/개인정보는 ProfileView 시트 안의 두 번째
 * ModalBottomSheet 에서 처리한다.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settingsViewModel: SettingsViewModel = hiltViewModel(),
    onAccountSessionEnded: () -> Unit = {},
) {
    var showDroneListSheet by remember { mutableStateOf(false) }
    var showTagListSheet by remember { mutableStateOf(false) }
    var showAppInfoSheet by remember { mutableStateOf(false) }
    var showPatchNotesSheet by remember { mutableStateOf(false) }

    SettingsMainContent(
        settingsViewModel = settingsViewModel,
        onNavigateToDroneList = { showDroneListSheet = true },
        onNavigateToTagList = { showTagListSheet = true },
        onNavigateToAppInfo = { showAppInfoSheet = true },
        onNavigateToPatchNotes = { showPatchNotesSheet = true },
        onAccountSessionEnded = onAccountSessionEnded,
    )

    if (showDroneListSheet) {
        DronePassModalBottomSheet(
            onDismissRequest = { showDroneListSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = IosSystemGroupedBackground,
            // iOS NavigationView large 제목 시트에는 그래버가 없다. 헤더가 내비게이션 바 높이를 비운다.
            dragHandle = null,
        ) {
            DroneListScreen()
        }
    }

    if (showTagListSheet) {
        DronePassModalBottomSheet(
            onDismissRequest = { showTagListSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = IosSystemGroupedBackground,
            // iOS NavigationView large 제목 시트에는 그래버가 없다. 헤더가 내비게이션 바 높이를 비운다.
            dragHandle = null,
        ) {
            TagListScreen()
        }
    }

    if (showAppInfoSheet) {
        DronePassModalBottomSheet(
            onDismissRequest = { showAppInfoSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = IosSystemGroupedBackground,
            // iOS NavigationView large 제목 시트에는 그래버가 없다. 헤더가 내비게이션 바 높이를 비운다.
            dragHandle = null,
        ) {
            AppInfoScreen(onBack = { showAppInfoSheet = false })
        }
    }

    if (showPatchNotesSheet) {
        DronePassModalBottomSheet(
            onDismissRequest = { showPatchNotesSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = IosSystemGroupedBackground,
            // iOS NavigationView large 제목 시트에는 그래버가 없다. 헤더가 내비게이션 바 높이를 비운다.
            dragHandle = null,
        ) {
            PatchNotesScreen(onBack = { showPatchNotesSheet = false })
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsMainContent(
    settingsViewModel: SettingsViewModel,
    onNavigateToDroneList: () -> Unit,
    onNavigateToTagList: () -> Unit,
    onNavigateToAppInfo: () -> Unit,
    onNavigateToPatchNotes: () -> Unit,
    onAccountSessionEnded: () -> Unit,
) {
    val hideExpiredShapes by settingsViewModel.hideExpiredShapes.collectAsStateWithLifecycle()
    val hideNotStartedShapes by settingsViewModel.hideNotStartedShapes.collectAsStateWithLifecycle()
    val keepScreenAwake by settingsViewModel.keepScreenAwake.collectAsStateWithLifecycle()
    val sunriseAlarmEnabled by settingsViewModel.sunriseAlarmEnabled.collectAsStateWithLifecycle()
    val sunsetAlarmEnabled by settingsViewModel.sunsetAlarmEnabled.collectAsStateWithLifecycle()
    val endDateAlarmEnabled by settingsViewModel.endDateAlarmEnabled.collectAsStateWithLifecycle()
    val currentKpString by settingsViewModel.currentKpString.collectAsStateWithLifecycle()
    val authState by settingsViewModel.authState.collectAsStateWithLifecycle()
    val plan by settingsViewModel.subscriptionManager.status.collectAsStateWithLifecycle()
    val quotaLimits by settingsViewModel.subscriptionManager.limits.collectAsStateWithLifecycle()
    val quotaUsage by settingsViewModel.subscriptionManager.usage.collectAsStateWithLifecycle()
    var isRestoringPurchases by remember { mutableStateOf(false) }
    var restoreResultRes by remember { mutableStateOf<Int?>(null) }
    val context = LocalContext.current

    val currentLanguage by settingsViewModel.currentLanguage.collectAsStateWithLifecycle()
    val koreaFeaturesEnabled by settingsViewModel.koreaFeaturesEnabled.collectAsStateWithLifecycle()
    val isLoggedIn = authState is AuthState.LoggedIn

    var showDeleteExpiredDialog by remember { mutableStateOf(false) }
    var showProfileSheet by remember { mutableStateOf(false) }
    // 다른 곳에서 로그아웃되면(다른 기기 탈퇴 정리, 세션 만료 등) 열려 있던 프로필 시트를 닫는다.
    LaunchedEffect(isLoggedIn) {
        if (!isLoggedIn) showProfileSheet = false
    }
    var showLoginSheet by remember { mutableStateOf(false) }
    var showKpForecastSheet by remember { mutableStateOf(false) }
    var showWeatherSheet by remember { mutableStateOf(false) }
    var showKpInfoSheet by remember { mutableStateOf(false) }
    var showWeatherInfoSheet by remember { mutableStateOf(false) }
    var selectedWeatherInfoTopic by remember { mutableStateOf<WeatherInfoTopic?>(null) }
    var showLanguageMenu by remember { mutableStateOf(false) }
    var showLanguageChangeAlert by rememberSaveable { mutableStateOf(false) }
    var koreaFeaturesAlertOn by remember { mutableStateOf<Boolean?>(null) }
    val locationConsentViewModel: LocationConsentSettingsViewModel = hiltViewModel()
    val currentLocationConsent by locationConsentViewModel.currentLocationAllowed.collectAsStateWithLifecycle()
    val weatherAndSunConsent by locationConsentViewModel.weatherAndSunAllowed.collectAsStateWithLifecycle()
    // OS 위치 권한. 설정 앱에서 바꾸고 돌아올 수 있어 화면이 다시 보일 때마다 확인한다(알림 기준 표시용).
    val settingsContext = LocalContext.current
    val settingsLifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    var locationPermissionGranted by remember { mutableStateOf(hasLocationPermission(settingsContext)) }
    DisposableEffect(settingsLifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                locationPermissionGranted = hasLocationPermission(settingsContext)
            }
        }
        settingsLifecycleOwner.lifecycle.addObserver(observer)
        onDispose { settingsLifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(locationPermissionGranted) { locationConsentViewModel.onLocationPermissionChecked(locationPermissionGranted) }
    val savedAlarmCenter by locationConsentViewModel.savedAlarmCenter.collectAsStateWithLifecycle()
    // 원격 스위치(features.p2ScreenMapBasis.enabled) 한 값으로 A본·B본을 고른다(D-119 4-2).
    val p2ScreenMapBasisEnabled by RemoteFeatureFlags.p2ScreenMapBasisEnabled.collectAsStateWithLifecycle()
    val locationCopy = locationCopyFor(p2ScreenMapBasisEnabled)
    val sunAlarmBasisLabel = sunAlarmBasisLabelFor(weatherAndSunConsent, locationPermissionGranted, savedAlarmCenter)
    val locationUsageRecords by locationConsentViewModel.usageRecords.collectAsStateWithLifecycle()
    val locationInstallId by locationConsentViewModel.installId.collectAsStateWithLifecycle()
    var locationPurposeToWithdraw by remember { mutableStateOf<LocationPurpose?>(null) }
    var showLocationUsageHistory by remember { mutableStateOf(false) }
    var showLocationSettings by remember { mutableStateOf(false) }
    var showBusinessInfo by remember { mutableStateOf(false) }
    var showSubscriptionManage by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(top = 8.dp),
            verticalArrangement = Arrangement.spacedBy(InsetGroupedSectionSpacing),
        ) {
            // ===== 1. 내 정보 (iOS: 내 프로필 / 로그인 + 내 드론 관리하기, 셰브런 없는 버튼 행) =====
            InsetGroupedSection(header = stringResource(R.string.settings_section_my_info)) {
                InsetGroupedRow(
                    title = if (isLoggedIn) {
                        stringResource(R.string.settings_profile_my)
                    } else {
                        stringResource(R.string.settings_profile_login)
                    },
                    onClick = {
                        if (isLoggedIn) showProfileSheet = true else showLoginSheet = true
                    },
                )
                InsetGroupedDivider()
                InsetGroupedRow(
                    title = stringResource(R.string.settings_drone_manage),
                    onClick = onNavigateToDroneList,
                )
                InsetGroupedDivider()
                InsetGroupedRow(
                    title = stringResource(R.string.settings_tag_manage),
                    onClick = onNavigateToTagList,
                )
            }

            // ===== 2. 구독 (iOS SettingView.subscriptionSection) =====
            // 플랜 / 사용량 / 결제 문제·평생 무료 안내 / 구독 관리 / 알아보기·혜택 / 구매 복원
            val isPro = plan.entitlement == EntitlementState.PRO
            val isConfirmedFree = plan.entitlement == EntitlementState.FREE
            InsetGroupedSection(
                header = stringResource(R.string.subscription_settings_section),
                footer = stringResource(R.string.subscription_cross_platform_notice),
            ) {
                InsetGroupedRow(
                    title = stringResource(R.string.subscription_plan),
                    // iOS SettingView.planTitle: 평생 무료 대상은 결제 여부와 관계없이 그 이름을 먼저 보여 준다.
                    value = when (plan.legacyKind) {
                        LegacyKind.EARLY_ACCESS -> stringResource(R.string.subscription_plan_early_access)
                        LegacyKind.ORIGINAL_DOWNLOAD -> stringResource(R.string.subscription_plan_legacy)
                        null -> when (plan.entitlement) {
                            EntitlementState.PRO -> stringResource(R.string.subscription_pro)
                            EntitlementState.FREE -> stringResource(R.string.subscription_free)
                            EntitlementState.UNKNOWN -> stringResource(R.string.subscription_plan_checking)
                        }
                    },
                    valueColor = if (isPro) IosSystemGreen else IosSecondaryLabel,
                    valueAccessory = if (plan.legacyKind == LegacyKind.EARLY_ACCESS) {
                        { EarlyAccessBadge() }
                    } else {
                        null
                    },
                )
                // iOS usageRow: 사용량은 항상 보이고, 한도는 무료 플랜으로 확정됐을 때만 함께 보인다.
                SubscriptionUsageRow(
                    title = stringResource(R.string.subscription_settings_shapes),
                    used = quotaUsage.shapes,
                    limit = quotaLimits.freeShapes.takeIf { isConfirmedFree },
                )
                SubscriptionUsageRow(
                    title = stringResource(R.string.subscription_settings_sketches),
                    used = quotaUsage.sketches,
                    limit = quotaLimits.freeSketches.takeIf { isConfirmedFree },
                )
                SubscriptionUsageRow(
                    title = stringResource(R.string.subscription_settings_drones),
                    used = quotaUsage.drones,
                    limit = quotaLimits.freeDrones.takeIf { isConfirmedFree },
                )
                SubscriptionUsageRow(
                    title = stringResource(R.string.subscription_settings_tags),
                    used = quotaUsage.tags,
                    limit = quotaLimits.freeTags.takeIf { isConfirmedFree },
                )
                // iOS: 무료 플랜의 결제 재시도(billing retry) 상태에서만 안내한다.
                if (plan.paymentIssue && isConfirmedFree) {
                    SubscriptionCaptionRow(
                        text = stringResource(R.string.subscription_billing_retry_message),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                when (plan.legacyKind) {
                    LegacyKind.EARLY_ACCESS -> SubscriptionCaptionRow(stringResource(R.string.subscription_settings_early_access_desc))
                    LegacyKind.ORIGINAL_DOWNLOAD -> SubscriptionCaptionRow(stringResource(R.string.subscription_settings_legacy_desc))
                    null -> Unit
                }
                if (plan.isPaidSubscriber && plan.legacyKind != null) {
                    SubscriptionCaptionRow(
                        text = stringResource(R.string.subscription_legacy_subscribed),
                        color = IosSystemOrange,
                    )
                }
                // "평생 무료"가 나오는 플랜 이름·설명과 같은 화면에 조건 문장을 함께 둔다(사양 §5).
                if (plan.legacyKind != null) {
                    SubscriptionCaptionRow(stringResource(R.string.subscription_lifetime_condition))
                }
                if (plan.isPaidSubscriber || plan.paymentIssue) {
                    InsetGroupedDivider()
                    // 계약 내용, 해지·환불 요청, Google Play 구독 관리(사양 v2 C-5·C-6)
                    InsetGroupedRow(
                        title = stringResource(R.string.subscription_manage),
                        titleColor = MaterialTheme.colorScheme.primary,
                        onClick = { showSubscriptionManage = true },
                    )
                }
                InsetGroupedDivider()
                InsetGroupedRow(
                    title = if (isPro) {
                        stringResource(R.string.subscription_benefits)
                    } else {
                        stringResource(R.string.subscription_learn_more)
                    },
                    titleColor = MaterialTheme.colorScheme.primary,
                    onClick = { settingsViewModel.subscriptionManager.showPaywall("settings") },
                )
                // iOS 는 Pro 가 아닐 때만 구매 복원을 보여 주고, 복원 중에는 스피너와 함께 비활성화한다.
                if (!isPro) {
                    InsetGroupedDivider()
                    InsetGroupedRow(
                        title = stringResource(R.string.subscription_restore),
                        titleColor = MaterialTheme.colorScheme.primary,
                        enabled = !isRestoringPurchases,
                        onClick = {
                            isRestoringPurchases = true
                            settingsViewModel.subscriptionManager.restore { result ->
                                isRestoringPurchases = false
                                restoreResultRes = restoreResultMessageRes(result)
                            }
                        },
                        trailing = if (isRestoringPurchases) {
                            {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                )
                            }
                        } else {
                            null
                        },
                    )
                }
            }

            // ===== 3. 비행 환경 =====
            InsetGroupedSection(header = stringResource(R.string.settings_section_flight_environment)) {
                InsetGroupedRow(
                    title = stringResource(R.string.settings_kp_index_current, currentKpString),
                    showChevron = true,
                    onClick = { showKpForecastSheet = true },
                )
                InsetGroupedDivider()
                InsetGroupedRow(
                    title = stringResource(R.string.settings_weather_current),
                    showChevron = true,
                    onClick = { showWeatherSheet = true },
                )
            }

            // ===== 4. 알림 =====
            // 3.6.7: 기준이 바뀌거나 업데이트한 뒤에는 새로 예약될 때까지 일출·일몰 알림이 빠질 수 있다.
            // 일출·일몰 알림이 하나라도 켜져 있으면 공통 문장을 늘 보이고, 저장된 중심이 없으면 그 앞 문장을 더한다(D-119 4-4 B).
            val sunAlarmNotice = sunAlarmNoticeRes(sunriseAlarmEnabled || sunsetAlarmEnabled, sunAlarmBasisLabel)
                .map { stringResource(it) }
            InsetGroupedSection(
                header = stringResource(R.string.settings_section_notifications),
                footer = sunAlarmNotice.takeIf { it.isNotEmpty() }?.joinToString(" "),
            ) {
                    // POST_NOTIFICATIONS (Android 13+) + SCHEDULE_EXACT_ALARM (Android 12+)
                    // 권한이 없을 때만 섹션 첫 행에 안내를 표시한다.
                    NotificationPermissionRequest()
                    InsetGroupedToggleRow(
                        title = stringResource(R.string.settings_end_date_alarm),
                        subtitle = stringResource(R.string.settings_end_date_alarm_subtitle),
                        checked = endDateAlarmEnabled,
                        onCheckedChange = { settingsViewModel.toggleEndDateAlarm(it) },
                    )
                    InsetGroupedDivider()
                    InsetGroupedToggleRow(
                        title = stringResource(R.string.settings_sunrise_alarm),
                        subtitle = stringResource(R.string.settings_sunrise_alarm_subtitle),
                        checked = sunriseAlarmEnabled,
                        onCheckedChange = { settingsViewModel.toggleSunriseAlarm(it) },
                    )
                    InsetGroupedDivider()
                    InsetGroupedToggleRow(
                        title = stringResource(R.string.settings_sunset_alarm),
                        subtitle = stringResource(R.string.settings_sunset_alarm_subtitle),
                        checked = sunsetAlarmEnabled,
                        onCheckedChange = { settingsViewModel.toggleSunsetAlarm(it) },
                    )
                    // 일출·일몰 알림의 기준(D-119 4-3 라벨): P2 동의와 권한이 있으면 기기의 실제 위치,
                    // 아니면 마지막으로 지도를 옮긴 곳(저장된 곳이 없으면 예약되지 않음). 알림 복구 담당과 같은 규칙으로 고른다.
                    sunAlarmBasisLabel?.let { SubscriptionCaptionRow(stringResource(it.labelRes)) }
            }

            // ===== 5. 지도 표시 =====
            InsetGroupedSection(header = stringResource(R.string.settings_section_map_display)) {
                InsetGroupedToggleRow(
                    title = stringResource(R.string.settings_keep_screen_awake),
                    subtitle = stringResource(R.string.settings_keep_screen_awake_subtitle),
                    checked = keepScreenAwake,
                    onCheckedChange = { settingsViewModel.toggleKeepScreenAwake(it) },
                )
                InsetGroupedDivider()
                InsetGroupedToggleRow(
                    title = stringResource(R.string.settings_hide_not_started),
                    subtitle = stringResource(R.string.settings_hide_not_started_subtitle),
                    checked = hideNotStartedShapes,
                    onCheckedChange = { settingsViewModel.toggleHideNotStartedShapes(it) },
                )
                InsetGroupedDivider()
                InsetGroupedToggleRow(
                    title = stringResource(R.string.settings_hide_expired),
                    subtitle = stringResource(R.string.settings_hide_expired_subtitle),
                    checked = hideExpiredShapes,
                    onCheckedChange = { settingsViewModel.toggleHideExpiredShapes(it) },
                )
                InsetGroupedDivider()
                // destructive — iOS settings.shape.deleteExpired Role.destructive 정합
                InsetGroupedRow(
                    title = stringResource(R.string.settings_delete_expired_shapes),
                    titleColor = MaterialTheme.colorScheme.error,
                    onClick = { showDeleteExpiredDialog = true },
                )
            }

            // ===== 6. 개인정보: 위치정보 (위치정보법 제19조·제24조: 선택 동의, 언제든 철회, 이용 기록 열람) =====
            // D-130: 스위치와 개조식 설명은 한 단계 안쪽 화면에 둔다. D-135: '지도 표시' 다음, '앱' 앞의 개인정보 묶음.
            InsetGroupedSection(header = stringResource(R.string.settings_section_privacy)) {
                // 켜진 개수만 중립으로 보인다. 경고 색·배지·'필요'·'권장'은 쓰지 않는다(regulatory, D-130 v2).
                InsetGroupedRow(
                    title = stringResource(R.string.settings_section_location),
                    value = stringResource(
                        R.string.settings_location_summary,
                        locationConsentOnCount(currentLocationConsent, weatherAndSunConsent),
                        LocationConsentToggleCount,
                    ),
                    showChevron = true,
                    onClick = { showLocationSettings = true },
                )
            }

            // ===== 7. 앱 =====
            InsetGroupedSection(header = stringResource(R.string.settings_section_app_info)) {
                // 언어 (iOS Picker 메뉴 정합 — Material DropdownMenu)
                Box {
                    InsetGroupedRow(
                        title = stringResource(R.string.settings_language),
                        value = stringResource(currentLanguage.displayNameRes),
                        onClick = { showLanguageMenu = true },
                        trailing = {
                            Icon(
                                imageVector = Icons.Default.UnfoldMore,
                                contentDescription = null,
                                tint = IosSecondaryLabel,
                                // SF chevron.up.chevron.down 글리프 ≈ Material 20dp
                                modifier = Modifier.size(20.dp),
                            )
                        },
                    )
                    IosDropdownMenu(
                        expanded = showLanguageMenu,
                        onDismissRequest = { showLanguageMenu = false },
                        modifier = Modifier.align(Alignment.TopEnd),
                    ) {
                        AppLanguage.entries.forEachIndexed { index, lang ->
                            if (index > 0) IosMenuDivider()
                            DropdownMenuItem(
                                text = { Text(stringResource(lang.displayNameRes)) },
                                // iOS Picker 메뉴: 선택 표시가 왼쪽에 오고, 다른 항목도 그 자리를 비워 글자를 맞춘다.
                                leadingIcon = {
                                    if (lang == currentLanguage) {
                                        Icon(
                                            imageVector = Icons.Default.Check,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurface,
                                        )
                                    } else {
                                        Spacer(modifier = Modifier.size(24.dp))
                                    }
                                },
                                onClick = {
                                    showLanguageMenu = false
                                    val action = resolveLanguageSelectionAction(
                                        selectedLanguage = lang,
                                        currentLanguage = currentLanguage,
                                    )
                                    action.languageToApply?.let { language ->
                                        showLanguageChangeAlert = action.showRestartAlert
                                        settingsViewModel.setLanguage(language)
                                    }
                                },
                            )
                        }
                    }
                }
                InsetGroupedDivider()
                InsetGroupedToggleRow(
                    title = stringResource(R.string.settings_korea_features),
                    checked = koreaFeaturesEnabled,
                    onCheckedChange = { newValue ->
                        settingsViewModel.toggleKoreaFeatures(newValue)
                        koreaFeaturesAlertOn = newValue
                    },
                )
                InsetGroupedDivider()
                InsetGroupedRow(
                    title = stringResource(R.string.settings_app_intro),
                    titleColor = MaterialTheme.colorScheme.primary,
                    onClick = onNavigateToAppInfo,
                )
                InsetGroupedDivider()
                InsetGroupedRow(
                    title = stringResource(R.string.settings_patch_notes),
                    titleColor = MaterialTheme.colorScheme.primary,
                    onClick = onNavigateToPatchNotes,
                )
                InsetGroupedDivider()
                // 전자상거래법 제10조: 사업자 정보는 설정 첫 단계에서 연다.
                InsetGroupedRow(
                    title = stringResource(R.string.business_info_title),
                    titleColor = MaterialTheme.colorScheme.primary,
                    onClick = { showBusinessInfo = true },
                )
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }

    // 프로필 시트 (iOS ProfileView 정합)
    if (showProfileSheet) {
        DronePassModalBottomSheet(
            onDismissRequest = {
                showProfileSheet = false
                settingsViewModel.checkAuthState()
            },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = IosSystemGroupedBackground,
            // iOS NavigationView large 제목 시트에는 그래버가 없다. 헤더가 내비게이션 바 높이를 비운다.
            dragHandle = null,
        ) {
            ProfileScreen(
                onDismiss = {
                    showProfileSheet = false
                    settingsViewModel.checkAuthState()
                },
                onAccountSessionEnded = onAccountSessionEnded,
            )
        }
    }

    // 로그인 시트 (iOS SettingView: 비로그인 시 LoginView sheet)
    if (showLoginSheet) {
        DronePassModalBottomSheet(
            onDismissRequest = {
                showLoginSheet = false
                settingsViewModel.checkAuthState()
            },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            LoginScreen(
                onLoginSuccess = {
                    showLoginSheet = false
                    settingsViewModel.checkAuthState()
                },
                onSkipLogin = {
                    showLoginSheet = false
                    settingsViewModel.checkAuthState()
                },
                showSkipLogin = SettingsLoginSheetShowSkipLogin,
            )
        }
    }

    // 언어 변경 안내 다이얼로그 (iOS settings.language onChange showLanguageChangeAlert 정합)
    if (showLanguageChangeAlert) {
        AlertDialog(
            onDismissRequest = { showLanguageChangeAlert = false },
            title = { Text(stringResource(R.string.settings_language_restart_title)) },
            text = { Text(stringResource(R.string.settings_language_restart_message)) },
            confirmButton = {
                TextButton(onClick = {
                    showLanguageChangeAlert = false
                }) {
                    Text(stringResource(R.string.common_confirm))
                }
            },
        )
    }

    // 한국 특화 기능 ON/OFF 안내 다이얼로그 (iOS showKoreaFeaturesOnAlert / OffAlert 정합)
    koreaFeaturesAlertOn?.let { isOn ->
        AlertDialog(
            onDismissRequest = { koreaFeaturesAlertOn = null },
            title = {
                Text(
                    stringResource(
                        if (isOn) R.string.settings_korea_features_on_title
                        else R.string.settings_korea_features_off_title
                    )
                )
            },
            text = {
                Text(
                    stringResource(
                        if (isOn) R.string.settings_korea_features_on_message
                        else R.string.settings_korea_features_off_message
                    )
                )
            },
            confirmButton = {
                TextButton(onClick = { koreaFeaturesAlertOn = null }) {
                    Text(stringResource(R.string.common_confirm))
                }
            },
        )
    }

    // KP 예보 시트 (iOS .sheet showKPForecastSheet 정합)
    if (showKpForecastSheet) {
        val kpViewModel: KpViewModel = hiltViewModel()
        val kpIsLoading by kpViewModel.isLoading.collectAsStateWithLifecycle()
        // 설정은 NavHost 밖이라 이 ViewModel 은 Activity 범위다. 시트를 닫아도 자동 갱신이 앱 종료까지 돌지 않게 멈춘다.
        DisposableEffect(kpViewModel) { onDispose { kpViewModel.stopAutoRefresh() } }
        DronePassModalBottomSheet(
            onDismissRequest = { showKpForecastSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            val kpListState = rememberLazyListState()
            Column(modifier = Modifier.fillMaxWidth()) {
                KpSheetHeader(
                    isLoading = kpIsLoading,
                    onRefresh = { kpViewModel.loadKpData() },
                    onInfo = { showKpInfoSheet = true },
                    showDivider = kpListState.canScrollBackward,
                )
                KpForecastContent(
                    viewModel = kpViewModel,
                    modifier = Modifier.padding(bottom = 16.dp),
                    listState = kpListState,
                )
            }
        }
    }

    // iOS 구매 복원 결과 알림
    restoreResultRes?.let { messageRes ->
        AlertDialog(
            onDismissRequest = { restoreResultRes = null },
            // iOS 복원 결과 알림 제목
            title = { Text(stringResource(R.string.subscription_pro)) },
            text = { Text(stringResource(messageRes)) },
            confirmButton = {
                TextButton(onClick = { restoreResultRes = null }) {
                    Text(stringResource(R.string.common_confirm))
                }
            },
        )
    }

    // 날씨 예보 시트 (iOS .sheet showWeatherInfoSheet 정합)
    if (showWeatherSheet) {
        val weatherViewModel: WeatherViewModel = hiltViewModel()
        val weatherIsLoading by weatherViewModel.isLoading.collectAsStateWithLifecycle()
        // KP 시트와 같다. 멈추지 않으면 백그라운드에서도 3분마다 위치를 읽고 날씨를 조회한다.
        DisposableEffect(weatherViewModel) { onDispose { weatherViewModel.stopAutoRefresh() } }
        DronePassModalBottomSheet(
            onDismissRequest = { showWeatherSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            val weatherListState = rememberLazyListState()
            Column(modifier = Modifier.fillMaxWidth()) {
                WeatherSheetHeader(
                    isLoading = weatherIsLoading,
                    onRefresh = { weatherViewModel.refreshWeather() },
                    onInfo = {
                        selectedWeatherInfoTopic = null
                        showWeatherInfoSheet = true
                    },
                    showDivider = weatherListState.canScrollBackward,
                )
                WeatherForecastContent(
                    viewModel = weatherViewModel,
                    modifier = Modifier.padding(bottom = 16.dp),
                    listState = weatherListState,
                    onWeatherInfoRequested = { topic ->
                        selectedWeatherInfoTopic = topic
                        showWeatherInfoSheet = true
                    },
                )
            }
        }
    }

    // KP 정보 가이드 (iOS KPInfoView 정합)
    if (showKpInfoSheet) {
        DronePassModalBottomSheet(
            onDismissRequest = { showKpInfoSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            KpInfoGuideSheet(onDismiss = { showKpInfoSheet = false })
        }
    }

    // 날씨 정보 가이드 (iOS WeatherInfoView 정합)
    if (showWeatherInfoSheet) {
        val weatherViewModel: WeatherViewModel = hiltViewModel()
        val selectedCategory by weatherViewModel.selectedCategory.collectAsStateWithLifecycle()
        val isUsingGps by weatherViewModel.isUsingGps.collectAsStateWithLifecycle()
        val locationAccuracyMeters by weatherViewModel.locationAccuracyMeters.collectAsStateWithLifecycle()
        DronePassModalBottomSheet(
            onDismissRequest = { showWeatherInfoSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            WeatherInfoGuideSheet(
                onDismiss = { showWeatherInfoSheet = false },
                initialTopic = selectedWeatherInfoTopic,
                category = selectedCategory,
                onCategoryChanged = { weatherViewModel.setCategory(it, refreshWeather = false) },
                isUsingGps = isUsingGps,
                locationAccuracyMeters = locationAccuracyMeters,
            )
        }
    }

    locationPurposeToWithdraw?.let { purpose ->
        AlertDialog(
            onDismissRequest = { locationPurposeToWithdraw = null },
            title = { Text(stringResource(locationWithdrawCopyFor(purpose, locationCopy).title)) },
            text = {
                BulletLines(
                    lines = stringArrayResource(locationWithdrawCopyFor(purpose, locationCopy).lines).toList(),
                    fontSize = 15.sp,
                    lineHeight = 21.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineSpacing = 6.dp,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        locationPurposeToWithdraw = null
                        locationConsentViewModel.withdraw(purpose)
                    },
                ) {
                    Text(
                        text = stringResource(R.string.settings_location_withdraw),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { locationPurposeToWithdraw = null }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }

    if (showLocationSettings) {
        DronePassModalBottomSheet(
            onDismissRequest = { showLocationSettings = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = IosSystemGroupedBackground,
            dragHandle = null,
        ) {
            LocationSettingsScreen(
                copy = locationCopy,
                currentLocationAllowed = currentLocationConsent,
                weatherAndSunAllowed = weatherAndSunConsent,
                onToggle = { purpose, turnOn ->
                    if (turnOn) {
                        locationConsentViewModel.requestConsent()
                    } else {
                        locationPurposeToWithdraw = purpose
                    }
                },
                onOpenUsageHistory = {
                    locationConsentViewModel.loadInstallId()
                    showLocationUsageHistory = true
                },
                onOpenDeviceSettings = { openAppDetailsSettings(context) },
                onClose = { showLocationSettings = false },
            )
        }
    }

    if (showLocationUsageHistory) {
        DronePassModalBottomSheet(
            onDismissRequest = { showLocationUsageHistory = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = IosSystemGroupedBackground,
            dragHandle = null,
        ) {
            LocationUsageHistoryScreen(
                records = locationUsageRecords,
                installId = locationInstallId,
                onClose = { showLocationUsageHistory = false },
            )
        }
    }

    if (showSubscriptionManage) {
        DronePassModalBottomSheet(
            onDismissRequest = { showSubscriptionManage = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = IosSystemGroupedBackground,
            dragHandle = null,
        ) {
            SubscriptionManageScreen(
                manager = settingsViewModel.subscriptionManager,
                onClose = { showSubscriptionManage = false },
            )
        }
    }

    if (showBusinessInfo) {
        DronePassModalBottomSheet(
            onDismissRequest = { showBusinessInfo = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = IosSystemGroupedBackground,
            dragHandle = null,
        ) {
            BusinessInfoScreen(onClose = { showBusinessInfo = false })
        }
    }

    // 만료된 도형 전체 삭제 확인 다이얼로그
    if (showDeleteExpiredDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteExpiredDialog = false },
            title = { Text(stringResource(R.string.settings_delete_expired_alert_title)) },
            text = {
                Text(stringResource(R.string.settings_delete_expired_alert_message))
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteExpiredDialog = false
                        settingsViewModel.deleteAllExpiredShapes()
                    }
                ) {
                    Text(
                        text = stringResource(R.string.common_delete),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteExpiredDialog = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            }
        )
    }
}


/** 사용량 행. iOS 처럼 [limit] 이 있으면(무료 플랜) "n / 한도" 로 쓰고 한도에 도달하면 빨간색으로 표시한다. */
@Composable
private fun SubscriptionUsageRow(title: String, used: Int, limit: Int?) {
    InsetGroupedDivider()
    InsetGroupedRow(
        title = title,
        value = if (limit != null) stringResource(R.string.subscription_usage_value, used, limit) else used.toString(),
        valueColor = if (limit != null && used >= limit) MaterialTheme.colorScheme.error else IosSecondaryLabel,
    )
}

/** 구독 섹션 안의 caption 안내 행(iOS `.font(.caption)`). */
@Composable
private fun SubscriptionCaptionRow(text: String, color: Color = IosSecondaryLabel) {
    InsetGroupedDivider()
    Text(
        text = text,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        color = color,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = InsetGroupedRowHorizontalPadding, vertical = 10.dp),
    )
}

/** 이 앱의 시스템 설정(권한) 화면. */
private fun openAppDetailsSettings(context: android.content.Context) {
    val intent = android.content.Intent(
        android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        android.net.Uri.fromParts("package", context.packageName, null),
    ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
}
