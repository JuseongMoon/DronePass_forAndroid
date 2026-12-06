package com.ScienceFiction.DronePassAndroid.core.location

import android.annotation.SuppressLint
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

data class DeviceLocation(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float?,
)

/** 기기 위치 원천. 테스트에서는 호출 수를 세는 가짜로 바꾼다. */
interface DeviceLocationSource {
    /** 현재 위치, 없으면 마지막으로 알려진 위치. 권한이 없으면 [SecurityException]. */
    suspend fun currentOrLastKnown(): DeviceLocation?
}

@Singleton
class FusedDeviceLocationSource @Inject constructor(
    private val fusedLocationClient: FusedLocationProviderClient,
) : DeviceLocationSource {

    @SuppressLint("MissingPermission")
    override suspend fun currentOrLastKnown(): DeviceLocation? {
        val cancellation = CancellationTokenSource()
        return try {
            currentOrLastKnownWithin(
                timeoutMillis = DEVICE_LOCATION_TIMEOUT_MS,
                current = {
                    fusedLocationClient.getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, cancellation.token)
                        .await()?.toDeviceLocation()
                },
                lastKnown = { fusedLocationClient.lastLocation.await()?.toDeviceLocation() },
            )
        } finally {
            // 제한 시간을 넘겨 늦게 오는 응답은 쓰지 않는다(요청을 취소한다).
            cancellation.cancel()
        }
    }
}

private fun android.location.Location.toDeviceLocation() = DeviceLocation(
    latitude = latitude,
    longitude = longitude,
    accuracyMeters = if (hasAccuracy()) accuracy else null,
)

/** 현재 위치를 기다리는 최대 시간. 넘으면 마지막으로 알려진 위치를 쓴다(D-118 후속, 총괄 12/6). */
internal const val DEVICE_LOCATION_TIMEOUT_MS = 10_000L

/**
 * 현재 위치를 [timeoutMillis] 까지 기다리고, 받지 못하거나(null) 시간을 넘기면 마지막으로 알려진 위치를 쓴다.
 * 둘 다 없으면 null(위치를 확인할 수 없음). 시간을 넘긴 현재 위치 요청은 취소되어, 늦게 와도 쓰이지 않는다.
 */
internal suspend fun currentOrLastKnownWithin(
    timeoutMillis: Long,
    current: suspend () -> DeviceLocation?,
    lastKnown: suspend () -> DeviceLocation?,
): DeviceLocation? = withTimeoutOrNull(timeoutMillis) { current() } ?: lastKnown()

sealed interface DeviceLocationResult {
    data class Available(val location: DeviceLocation) : DeviceLocationResult
    /** 그 목적의 위치 동의가 없어 위치 API 를 부르지 않았다. */
    data object NotAllowed : DeviceLocationResult
    data object PermissionDenied : DeviceLocationResult
    data object Unavailable : DeviceLocationResult
}

/**
 * 기기 위치를 읽는 유일한 길. 목적별 동의 게이트를 먼저 확인하고, 실제로 위치를 읽었을 때만
 * 확인자료(시간·목적·제공받는 자)를 남긴다.
 */
@Singleton
class DeviceLocationReader @Inject constructor(
    private val consentRepository: LocationConsentRepository,
    private val source: DeviceLocationSource,
) {
    /** [usages] 는 모두 같은 동의 목적이어야 한다(예: 날씨 조회와 일출·일몰 계산은 둘 다 P2). */
    suspend fun read(vararg usages: LocationUsage): DeviceLocationResult {
        val purposes = usages.map { it.purpose.consentPurpose }.toSet()
        require(purposes.size == 1) { "Location usages must share one consent purpose" }
        if (!consentRepository.isAllowed(purposes.single())) return DeviceLocationResult.NotAllowed
        val location = try {
            source.currentOrLastKnown()
        } catch (e: SecurityException) {
            return DeviceLocationResult.PermissionDenied
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return DeviceLocationResult.Unavailable
        } ?: return DeviceLocationResult.Unavailable
        // 읽는 도중 철회돼 기록하지 못했으면 그 위치는 쓰지 않는다(기록 없는 이용이 되지 않게). 위치를 받지 못한 것으로 본다.
        val recorded = usages.map { consentRepository.recordUsage(it) }
        if (!recorded.all { it }) return DeviceLocationResult.Unavailable
        return DeviceLocationResult.Available(location)
    }
}
