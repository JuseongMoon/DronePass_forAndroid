package com.ScienceFiction.DronePassAndroid.subscription

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 원격 설정(`limits.json`)의 기능 플래그. 구독 설정과 같은 파일·같은 캐시에서 읽는다([SubscriptionManager]).
 * 파일이 없거나 값이 없으면 모두 꺼진 상태다.
 */
object RemoteFeatureFlags {
    private val _locationAuditUploadEnabled = MutableStateFlow(false)

    /** 위치정보 이용사실 확인자료의 서버 업로드(사양 v2 B-6). 서버 함수가 배포된 뒤에 켠다. */
    val locationAuditUploadEnabled: StateFlow<Boolean> = _locationAuditUploadEnabled.asStateFlow()

    private val _p2ScreenMapBasisEnabled = MutableStateFlow(false)

    /**
     * P2 동의자의 화면 날씨·일출/일몰을 지도 화면 위치 기준으로 바꾸는 스위치(D-118). 30일 공지 뒤 웹이 켠다.
     * 받기 전·없음·읽기 실패는 false(기준은 기기의 실제 위치)다.
     */
    val p2ScreenMapBasisEnabled: StateFlow<Boolean> = _p2ScreenMapBasisEnabled.asStateFlow()

    private val _configLoaded = MutableStateFlow(false)

    /** 원격 설정을 캐시나 서버에서 한 번이라도 받았는지. 받기 전의 false 와 '꺼짐'을 나눌 때 쓴다(D-134). */
    val configLoaded: StateFlow<Boolean> = _configLoaded.asStateFlow()

    /** 저장본이나 이번 실행에서 받은 설정의 플래그. */
    internal fun update(config: RemoteSubscriptionConfig) {
        _locationAuditUploadEnabled.value = config.locationAuditUploadEnabled
        _p2ScreenMapBasisEnabled.value = config.p2ScreenMapBasisEnabled
        _configLoaded.value = true
    }
}
