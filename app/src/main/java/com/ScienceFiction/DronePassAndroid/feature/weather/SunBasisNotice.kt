package com.ScienceFiction.DronePassAndroid.feature.weather

import android.content.Context
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ScienceFiction.DronePassAndroid.R
import com.ScienceFiction.DronePassAndroid.core.location.LocationConsentRepository
import com.ScienceFiction.DronePassAndroid.core.location.LocationPurpose
import com.ScienceFiction.DronePassAndroid.core.location.hasLocationPermission
import com.ScienceFiction.DronePassAndroid.subscription.RemoteFeatureFlags
import com.ScienceFiction.DronePassAndroid.ui.component.BulletLines
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

/** 3.6.8 의 '날씨·일출/일몰 기준 안내'를 이 기기에서 한 번 띄웠는지(D-134). */
internal val SunBasisNoticeShownKey = booleanPreferencesKey("sun_basis_notice_368_shown")

/**
 * 처음 한 번만 띄우는 기준 안내(D-134, 3.6.8). P2 동의와 기기 위치 권한이 있고 원격 스위치가 꺼진 기기에만 띄운다.
 * 원격 설정을 받기 전에는 꺼짐인지 알 수 없으므로 띄우지 않는다.
 */
internal fun shouldShowSunBasisNotice(
    weatherAndSunAllowed: Boolean,
    locationPermissionGranted: Boolean,
    remoteConfigLoaded: Boolean,
    p2ScreenMapBasisEnabled: Boolean,
    alreadyShown: Boolean,
): Boolean = weatherAndSunAllowed &&
    locationPermissionGranted &&
    remoteConfigLoaded &&
    !p2ScreenMapBasisEnabled &&
    !alreadyShown

/** 시작 안내 창을 띄워도 되는 조용한 때: 다른 시작 창·권한 요청·창이 모두 끝났다. */
internal fun canShowLaunchNotice(
    termsNoticeVisible: Boolean,
    locationConsentVisible: Boolean,
    locationRequestSettled: Boolean,
    notificationRequestSettled: Boolean,
    otherDialogVisible: Boolean,
): Boolean = !termsNoticeVisible &&
    !locationConsentVisible &&
    locationRequestSettled &&
    notificationRequestSettled &&
    !otherDialogVisible

/**
 * 앱을 켤 때 한 번만 띄울지 정한다. 쓰는 중에 조건이 맞아져도 그 자리에서 띄우지 않고(설정 시트 위에 겹치지 않게)
 * 다음 실행에서 띄운다. 확인을 누르거나 창을 닫으면 다시 띄우지 않는다.
 */
@HiltViewModel
class SunBasisNoticeViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val consentRepository: LocationConsentRepository,
    private val dataStore: DataStore<Preferences>,
) : ViewModel() {
    private val _visible = MutableStateFlow(false)
    val visible: StateFlow<Boolean> = _visible.asStateFlow()

    private var decided = false

    /** 시작 창·권한 요청이 모두 끝난 뒤 한 번 부른다. */
    fun decideOnce() {
        if (decided) return
        decided = true
        viewModelScope.launch {
            RemoteFeatureFlags.configLoaded.first { it }
            val show = runCatching {
                shouldShowSunBasisNotice(
                    weatherAndSunAllowed = consentRepository.isAllowed(LocationPurpose.WEATHER_AND_SUN),
                    locationPermissionGranted = hasLocationPermission(appContext),
                    remoteConfigLoaded = RemoteFeatureFlags.configLoaded.value,
                    p2ScreenMapBasisEnabled = RemoteFeatureFlags.p2ScreenMapBasisEnabled.value,
                    alreadyShown = dataStore.data.first()[SunBasisNoticeShownKey] == true,
                )
            }.getOrDefault(false) // 설정을 읽지 못하면 띄우지 않는다.
            _visible.value = show
        }
    }

    fun confirm() {
        _visible.value = false
        viewModelScope.launch {
            runCatching { dataStore.edit { it[SunBasisNoticeShownKey] = true } }
        }
    }
}

/** 제목 한 줄 + 글머리 줄 + [확인]. 동의·권한 권유나 설정 링크, 강조 색은 쓰지 않는다. */
@Composable
internal fun SunBasisNoticeDialog(onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onConfirm,
        title = { Text(stringResource(R.string.sun_basis_notice_title)) },
        text = {
            BulletLines(
                lines = stringArrayResource(R.array.sun_basis_notice_lines).toList(),
                fontSize = 15.sp,
                lineHeight = 21.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineSpacing = 6.dp,
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(stringResource(R.string.common_confirm)) }
        },
    )
}
