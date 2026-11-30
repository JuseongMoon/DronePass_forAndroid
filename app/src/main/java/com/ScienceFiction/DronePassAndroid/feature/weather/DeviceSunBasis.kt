package com.ScienceFiction.DronePassAndroid.feature.weather

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 타임머신 카드의 해 계산에 쓰는 기기 위치. 메모리에만 둔다.
 * [consentAtMillis] 는 위치를 읽기 전에 확인한 날씨·일출/일몰 목적의 동의 시각이다.
 */
internal data class DeviceSunBasis(
    val latitude: Double,
    val longitude: Double,
    val consentAtMillis: Long,
)

/**
 * 기기 위치를 카드의 기준으로 써도 되는지. 이 판단은 여기에만 둔다.
 * 위치를 읽을 때의 동의가 지금도 그대로이고(철회한 뒤 다시 동의했으면 다른 동의다) OS 위치 권한이 있어야 한다.
 */
internal fun canUseDeviceBasis(
    basis: DeviceSunBasis,
    currentConsentAtMillis: Long?,
    hasLocationPermission: Boolean,
): Boolean = hasLocationPermission && basis.consentAtMillis == currentConsentAtMillis

/**
 * 타임머신 예보를 받으려고 위치를 확인할지. [lastCoordinate] 는 마지막 날씨 요청 좌표다.
 * 동의가 바뀌어 좌표를 지웠으면([awaitsWeatherAfterClear]) 날씨를 다시 받을 때까지 위치를 읽지 않는다.
 * 날씨를 받으면 화면이 다시 확인한다.
 */
internal fun shouldPrepareTimeMachineWeather(
    lastCoordinate: Pair<Double, Double>?,
    awaitsWeatherAfterClear: Boolean,
    needsWeather: (Double, Double) -> Boolean,
): Boolean = if (lastCoordinate == null) {
    !awaitsWeatherAfterClear
} else {
    needsWeather(lastCoordinate.first, lastCoordinate.second)
}

/**
 * 기기 위치 기준을 동의 하나에 묶어 둔다. 동의가 바뀌기 전에 시작한 요청은 늦게 끝나도 저장하지 않는다.
 * [currentConsentAt] 은 지금 동의한 시각이고, 동의가 없으면 null 이다.
 */
internal class DeviceSunBasisHolder(private val currentConsentAt: suspend () -> Long?) {
    private val _basis = MutableStateFlow<DeviceSunBasis?>(null)
    val basis: StateFlow<DeviceSunBasis?> = _basis.asStateFlow()

    /** 위치를 읽기 전에 부른다. 돌려준 값을 [isCurrent]·[save] 에 넘긴다. */
    suspend fun consentBeforeRead(): Long? = currentConsentAt()

    /** 위치를 읽기 전의 동의가 지금도 그대로인지. */
    suspend fun isCurrent(consentAtMillis: Long?): Boolean =
        consentAtMillis != null && currentConsentAt() == consentAtMillis

    /** 동의가 그대로일 때만 저장하고 true 를 돌려준다. */
    suspend fun save(latitude: Double, longitude: Double, consentAtMillis: Long): Boolean {
        if (!isCurrent(consentAtMillis)) return false
        _basis.value = DeviceSunBasis(latitude, longitude, consentAtMillis)
        return true
    }

    fun clear() {
        _basis.value = null
    }
}
