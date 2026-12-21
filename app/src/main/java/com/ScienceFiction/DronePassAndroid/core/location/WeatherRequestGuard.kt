package com.ScienceFiction.DronePassAndroid.core.location

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/** OS 위치 권한(정확한 위치나 대략적인 위치 중 하나). */
internal fun hasLocationPermission(context: Context): Boolean =
    listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION).any {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }

/** 날씨 요청에 쓰는 좌표가 어디서 왔는지. */
enum class WeatherRequestSource {
    /** 날씨·일출/일몰 동의(P2)와 OS 권한으로 읽은 기기 위치 */
    DEVICE,

    /** 막히지 않은 지도 중심 */
    MAP_CENTER,
}

/**
 * 날씨 요청을 보내기 직전의 확인. 요청을 기다리는 동안 철회하거나 권한을 끄거나 지도 중심이 막히면 보내지 않는다.
 * 확인하지 못해도 보내지 않는다.
 */
@Singleton
class WeatherRequestGuard @Inject constructor(
    private val consentRepository: LocationConsentRepository,
    private val mapCenterStore: MapCenterStore,
    @ApplicationContext private val context: Context,
) {
    suspend fun allows(source: WeatherRequestSource): Boolean = try {
        when (source) {
            WeatherRequestSource.DEVICE ->
                consentRepository.isAllowed(LocationPurpose.WEATHER_AND_SUN) && hasLocationPermission(context)
            WeatherRequestSource.MAP_CENTER -> mapCenterStore.isUsable()
        }
    } catch (e: IOException) {
        false
    }
}
