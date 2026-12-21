package com.ScienceFiction.DronePassAndroid

import com.ScienceFiction.DronePassAndroid.core.util.launchCatchingStorageErrors
import com.ScienceFiction.DronePassAndroid.core.util.StorageErrorBus
import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.ScienceFiction.DronePassAndroid.app.LaunchPermissionSequence
import com.ScienceFiction.DronePassAndroid.feature.weather.SunBasisNoticeDialog
import com.ScienceFiction.DronePassAndroid.feature.weather.SunBasisNoticeViewModel
import com.ScienceFiction.DronePassAndroid.feature.weather.canShowLaunchNotice
import com.ScienceFiction.DronePassAndroid.feature.legal.LegalLaunchViewModel
import com.ScienceFiction.DronePassAndroid.feature.legal.LocationConsentScreen
import com.ScienceFiction.DronePassAndroid.feature.legal.TermsNoticeDialog
import com.ScienceFiction.DronePassAndroid.core.data.NotificationPreferenceKeys
import com.ScienceFiction.DronePassAndroid.core.data.storedLaunchNotificationPermissionRequested
import com.ScienceFiction.DronePassAndroid.core.analytics.UserActivityTracker
import com.ScienceFiction.DronePassAndroid.feature.settings.localizedAppLanguageContext
import com.ScienceFiction.DronePassAndroid.feature.settings.storedKeepScreenAwake
import com.ScienceFiction.DronePassAndroid.service.AppForegroundState
import com.ScienceFiction.DronePassAndroid.subscription.PaywallRequest
import com.ScienceFiction.DronePassAndroid.subscription.SubscriptionManager
import com.ScienceFiction.DronePassAndroid.subscription.SubscriptionContractScreen
import com.ScienceFiction.DronePassAndroid.subscription.SubscriptionPaywall
import com.ScienceFiction.DronePassAndroid.ui.component.DronePassModalBottomSheet
import com.ScienceFiction.DronePassAndroid.ui.theme.IosSystemGroupedBackground
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberModalBottomSheetState
import com.ScienceFiction.DronePassAndroid.service.ForegroundNotification
import com.ScienceFiction.DronePassAndroid.service.extractForegroundNotification
import com.ScienceFiction.DronePassAndroid.service.extractNotificationShapeId
import com.ScienceFiction.DronePassAndroid.ui.navigation.MainScreen
import com.ScienceFiction.DronePassAndroid.ui.theme.DronePassAndroidTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject

internal const val LaunchNotificationPermissionRequestCode = 7301

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var dataStore: DataStore<Preferences>
    @Inject lateinit var userActivityTracker: UserActivityTracker
    @Inject lateinit var subscriptionManager: SubscriptionManager

    private val initialFocusShapeId = mutableStateOf<String?>(null)
    private val notificationForPopup = mutableStateOf<ForegroundNotification?>(null)

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(localizedAppLanguageContext(newBase))
    }

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(R.style.Theme_DronePassAndroid)
        super.onCreate(savedInstanceState)
        initialFocusShapeId.value = resolveNotificationLaunchFocusShapeId(
            notificationShapeId = extractNotificationShapeId(intent),
        )
        notificationForPopup.value = extractForegroundNotification(intent)
        enableEdgeToEdge()
        observeKeepScreenAwakeSetting()
        requestLaunchNotificationPermissionIfNeeded()
        subscriptionManager.start()
        setContent {
            var paywallRequest by remember { mutableStateOf<PaywallRequest?>(null) }
            var subscriptionMessage by remember { mutableStateOf<String?>(null) }
            LaunchedEffect(subscriptionManager) {
                subscriptionManager.paywallRequests.collect { paywallRequest = it }
            }
            LaunchedEffect(subscriptionManager) {
                subscriptionManager.messages.collect { subscriptionMessage = it }
            }
            var showStorageError by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) {
                StorageErrorBus.events.collect { showStorageError = true }
            }
            // 구매 직후 계약 내용을 시트로 보여 준다(사양 v2 C-5).
            var showPurchaseContract by remember { mutableStateOf(false) }
            LaunchedEffect(subscriptionManager) {
                subscriptionManager.purchaseCompleted.collect { showPurchaseContract = true }
            }
            DronePassAndroidTheme {
                MainScreen(
                    initialFocusShapeId = initialFocusShapeId.value,
                    initialForegroundNotification = notificationForPopup.value,
                    onInitialFocusShapeConsumed = {
                        initialFocusShapeId.value = null
                    },
                    onInitialForegroundNotificationConsumed = {
                        notificationForPopup.value = null
                    },
                )
                paywallRequest?.let { request ->
                    SubscriptionPaywall(subscriptionManager, request, this, onDismiss = { paywallRequest = null })
                }
                if (showPurchaseContract) {
                    DronePassModalBottomSheet(
                        onDismissRequest = { showPurchaseContract = false },
                        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                        containerColor = IosSystemGroupedBackground,
                        dragHandle = null,
                    ) {
                        SubscriptionContractScreen(subscriptionManager, onClose = { showPurchaseContract = false })
                    }
                }
                // 첫 실행: 약관 개정 안내(기존 설치) → 위치정보 이용 동의. 설정·지도에서 다시 연 동의 화면도 여기서 띄운다.
                val legalLaunchViewModel: LegalLaunchViewModel = hiltViewModel()
                val showTermsNotice by legalLaunchViewModel.showTermsNotice.collectAsStateWithLifecycle()
                val showLocationConsent by legalLaunchViewModel.showLocationConsent.collectAsStateWithLifecycle()
                if (showTermsNotice) {
                    TermsNoticeDialog(onConfirm = legalLaunchViewModel::confirmTermsNotice)
                } else if (showLocationConsent) {
                    LocationConsentScreen(
                        onAgree = legalLaunchViewModel::agreeLocationConsent,
                        onDecline = legalLaunchViewModel::declineLocationConsent,
                    )
                }
                // 3.6.8 처음 한 번 기준 안내(D-134). 약관 안내·위치 동의·위치/알림 권한 요청과 다른 창이 모두 끝난 뒤에만
                // 띄워 겹치지 않게 한다.
                val sunBasisNoticeViewModel: SunBasisNoticeViewModel = hiltViewModel()
                val locationRequestSettled by LaunchPermissionSequence.locationRequestSettled.collectAsStateWithLifecycle()
                val notificationRequestSettled by LaunchPermissionSequence.notificationRequestSettled.collectAsStateWithLifecycle()
                val launchQuiet = canShowLaunchNotice(
                    termsNoticeVisible = showTermsNotice,
                    locationConsentVisible = showLocationConsent,
                    locationRequestSettled = locationRequestSettled,
                    notificationRequestSettled = notificationRequestSettled,
                    otherDialogVisible = showStorageError || subscriptionMessage != null || paywallRequest != null ||
                        showPurchaseContract || notificationForPopup.value != null,
                )
                LaunchedEffect(launchQuiet) {
                    if (launchQuiet) sunBasisNoticeViewModel.decideOnce()
                }
                val showSunBasisNotice by sunBasisNoticeViewModel.visible.collectAsStateWithLifecycle()
                if (showSunBasisNotice && launchQuiet) {
                    SunBasisNoticeDialog(onConfirm = sunBasisNoticeViewModel::confirm)
                }
                if (showStorageError) {
                    AlertDialog(
                        onDismissRequest = { showStorageError = false },
                        text = { Text(getString(R.string.storage_error_message)) },
                        confirmButton = { TextButton(onClick = { showStorageError = false }) { Text(getString(R.string.common_confirm)) } },
                    )
                }
                subscriptionMessage?.let { message ->
                    AlertDialog(
                        onDismissRequest = { subscriptionMessage = null },
                        text = { Text(message) },
                        confirmButton = { TextButton(onClick = { subscriptionMessage = null }) { Text(getString(R.string.common_confirm)) } },
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        initialFocusShapeId.value = resolveNotificationLaunchFocusShapeId(
            notificationShapeId = extractNotificationShapeId(intent),
        )
        notificationForPopup.value = extractForegroundNotification(intent)
    }

    override fun onStart() {
        super.onStart()
        AppForegroundState.onActivityStarted()
        lifecycleScope.launch {
            userActivityTracker.recordIfNeeded()
        }
    }

    override fun onResume() {
        super.onResume()
        subscriptionManager.onForeground()
    }

    override fun onStop() {
        AppForegroundState.onActivityStopped()
        super.onStop()
    }

    private fun requestLaunchNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            LaunchPermissionSequence.markNotificationRequestSettled()
            return
        }

        lifecycleScope.launchCatchingStorageErrors {
            // 지도 화면의 위치 권한 요청이 끝난 뒤에 묻는다. 동시에 요청하면 이 요청이 버려진다.
            LaunchPermissionSequence.locationRequestSettled.first { it }
            val alreadyRequested = dataStore.data
                .map(::storedLaunchNotificationPermissionRequested)
                .first()
            val permissionGranted = checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED

            if (
                shouldRequestLaunchNotificationPermission(
                    sdkInt = Build.VERSION.SDK_INT,
                    permissionGranted = permissionGranted,
                    alreadyRequested = alreadyRequested,
                )
            ) {
                dataStore.edit { preferences ->
                    preferences[NotificationPreferenceKeys.LAUNCH_NOTIFICATION_PERMISSION_REQUESTED] = true
                }
                requestPermissions(
                    arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                    LaunchNotificationPermissionRequestCode,
                )
            } else {
                LaunchPermissionSequence.markNotificationRequestSettled()
            }
        }
    }

    @Deprecated("ComponentActivity.requestPermissions 결과를 받는다.")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == LaunchNotificationPermissionRequestCode) {
            LaunchPermissionSequence.markNotificationRequestSettled()
        }
    }

    private fun observeKeepScreenAwakeSetting() {
        lifecycleScope.launch {
            dataStore.data
                .map { preferences -> storedKeepScreenAwake(preferences) }
                .distinctUntilChanged()
                .collect { keepScreenAwake ->
                    when (resolveKeepScreenAwakeFlagUpdate(keepScreenAwake)) {
                        KeepScreenAwakeFlagUpdate.ADD -> {
                            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        }
                        KeepScreenAwakeFlagUpdate.CLEAR -> {
                            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        }
                    }
                }
        }
    }
}

internal fun shouldRequestLaunchNotificationPermission(
    sdkInt: Int,
    permissionGranted: Boolean,
    alreadyRequested: Boolean,
): Boolean {
    return sdkInt >= Build.VERSION_CODES.TIRAMISU && !permissionGranted && !alreadyRequested
}

@Suppress("UNUSED_PARAMETER")
internal fun resolveNotificationLaunchFocusShapeId(
    notificationShapeId: String?,
): String? {
    // iOS PushNotificationManager.didReceive only restores the title/body popup.
    // Shape map focus remains limited to in-app saved-list and overlay taps.
    return null
}

internal enum class KeepScreenAwakeFlagUpdate {
    ADD,
    CLEAR,
}

internal fun resolveKeepScreenAwakeFlagUpdate(
    keepScreenAwake: Boolean,
): KeepScreenAwakeFlagUpdate {
    return if (keepScreenAwake) {
        KeepScreenAwakeFlagUpdate.ADD
    } else {
        KeepScreenAwakeFlagUpdate.CLEAR
    }
}
