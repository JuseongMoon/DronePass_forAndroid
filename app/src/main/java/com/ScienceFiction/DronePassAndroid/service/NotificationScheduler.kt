package com.ScienceFiction.DronePassAndroid.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.ScienceFiction.DronePassAndroid.R
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton

internal fun calculateEndDateNotificationTime(
    flightEndDate: Long,
    zoneId: ZoneId = ZoneId.systemDefault(),
): LocalDateTime {
    return truncateNotificationTriggerToMinute(
        LocalDateTime.ofInstant(
            java.time.Instant.ofEpochMilli(flightEndDate),
            zoneId,
        ).minusDays(7),
    )
}

internal fun truncateNotificationTriggerToMinute(triggerTime: LocalDateTime): LocalDateTime {
    return triggerTime.withSecond(0).withNano(0)
}

internal fun resolveNotificationSunZone(utcOffsetSeconds: Int?): ZoneId {
    return runCatching {
        utcOffsetSeconds?.let(ZoneOffset::ofTotalSeconds)
    }.getOrNull() ?: ZoneId.systemDefault()
}

internal fun calculateNotificationTriggerAtMillis(
    triggerTime: LocalDateTime,
    zoneId: ZoneId = ZoneId.systemDefault(),
): Long {
    return truncateNotificationTriggerToMinute(triggerTime)
        .atZone(zoneId)
        .toInstant()
        .toEpochMilli()
}

internal fun parseNotificationSunTime(
    timeString: String,
    fallbackDate: LocalDate = LocalDate.now(),
): LocalDateTime? {
    return try {
        LocalDateTime.parse(timeString, DateTimeFormatter.ISO_LOCAL_DATE_TIME)
    } catch (e: Exception) {
        try {
            LocalDateTime.of(fallbackDate, LocalTime.parse(timeString))
        } catch (e2: Exception) {
            null
        }
    }
}

/** 일출·일몰 알림 중 가장 늦은 것(이벤트 10분 전). 이 알림이 울린 뒤 다음 이벤트를 예약한다. */
internal const val SunAlarmLastLeadMinutes = 10L

/**
 * 마지막 알림(이벤트 10분 전)이 아직 남은 가장 가까운 이벤트. 이벤트 자체가 미래인지로 고르면
 * 10분 전 알림이 울린 직후(또는 그 사이 앱이 다시 예약할 때) 오늘 이벤트를 다시 골라 아무것도 예약하지 못했다.
 */
internal fun selectNextSunEventTime(
    timeStrings: List<String>?,
    now: LocalDateTime = LocalDateTime.now(),
): LocalDateTime? {
    return timeStrings
        .orEmpty()
        .mapNotNull { parseNotificationSunTime(it, fallbackDate = now.toLocalDate()) }
        .map(::truncateNotificationTriggerToMinute)
        .filter { it.minusMinutes(SunAlarmLastLeadMinutes).isAfter(now) }
        .minOrNull()
}

/** 새 시각이 없으면(오프라인·조회 실패) 마지막으로 받은 시각으로 예약한다. 날씨 응답은 3일치라 약 이틀 이어진다. */
internal fun resolveSunEventTimes(
    fresh: List<String>?,
    cached: List<String>?,
): List<String>? = fresh?.takeIf { it.isNotEmpty() } ?: cached?.takeIf { it.isNotEmpty() }

internal data class SunAlarmSchedulePlan(
    val shouldCancelExisting: Boolean,
    val nextEventTime: LocalDateTime?,
)

internal fun resolveSunAlarmSchedulePlan(
    timeStrings: List<String>?,
    now: LocalDateTime = LocalDateTime.now(),
): SunAlarmSchedulePlan {
    return SunAlarmSchedulePlan(
        // 시각이 없으면 기존 알림을 지우지 않는다. 지우고 나면 다시 예약할 근거가 없다.
        shouldCancelExisting = !timeStrings.isNullOrEmpty(),
        nextEventTime = selectNextSunEventTime(timeStrings, now),
    )
}

internal data class NotificationContentResourceIds(
    val title: Int,
    val body: Int,
)

internal data class EndDateNotificationBodyResource(
    val body: Int,
    val shapeTitle: String? = null,
)

internal fun endDateNotificationBodyResource(shapeTitle: String?): EndDateNotificationBodyResource {
    return shapeTitle
        ?.let {
            EndDateNotificationBodyResource(
                body = R.string.notification_end_date_body_with_title,
                shapeTitle = it,
            )
        }
        ?: EndDateNotificationBodyResource(body = R.string.notification_end_date_body)
}

internal fun sunriseNotificationContentResources(minutesBefore: Int): NotificationContentResourceIds {
    return when (minutesBefore) {
        30 -> NotificationContentResourceIds(
            title = R.string.notification_sunrise_30min_title,
            body = R.string.notification_sunrise_30min_body,
        )
        10 -> NotificationContentResourceIds(
            title = R.string.notification_sunrise_10min_title,
            body = R.string.notification_sunrise_10min_body,
        )
        else -> NotificationContentResourceIds(
            title = R.string.notification_sunrise_30min_title,
            body = R.string.notification_sunrise_30min_body,
        )
    }
}

internal fun sunsetNotificationContentResources(minutesBefore: Int): NotificationContentResourceIds {
    return when (minutesBefore) {
        30 -> NotificationContentResourceIds(
            title = R.string.notification_sunset_30min_title,
            body = R.string.notification_sunset_30min_body,
        )
        10 -> NotificationContentResourceIds(
            title = R.string.notification_sunset_10min_title,
            body = R.string.notification_sunset_10min_body,
        )
        else -> NotificationContentResourceIds(
            title = R.string.notification_sunset_30min_title,
            body = R.string.notification_sunset_30min_body,
        )
    }
}

/**
 * 일출·일몰 알림 본문 끝에 붙이는 기준(D-119 확정 문구). 예약하는 순간의 기준으로 고른다.
 * P2 동의와 권한이 있으면(기준이 기기 위치) 기기의 실제 위치, 그 밖에는 마지막으로 지도를 옮긴 곳이다.
 */
internal fun sunAlarmBasisSuffixRes(basis: SunAlarmBasis): Int = when (basis) {
    SunAlarmBasis.DEVICE -> R.string.notification_sun_basis_device
    SunAlarmBasis.MAP_CENTER -> R.string.notification_sun_basis_map
}

/** 기존 본문 글자는 그대로 두고 끝에 공백 한 칸과 괄호의 기준을 붙인다. */
internal fun sunAlarmNotificationBody(body: String, basisSuffix: String): String = "$body $basisSuffix"

internal fun endDateNotificationAction(shapeId: String): String {
    return "com.ScienceFiction.DronePassAndroid.notification.END_DATE.$shapeId"
}

internal fun endDateAlarmCancelShapeIds(
    localShapeIds: Iterable<String>,
    registeredShapeIds: Iterable<String>,
): List<String> {
    return (registeredShapeIds + localShapeIds)
        .filter { it.isNotBlank() }
        .distinct()
}

/** 일출·일몰 알림 시각을 받은 기준. */
enum class SunAlarmBasis(val raw: String) {
    /** 날씨·일출/일몰 동의(P2)와 OS 권한으로 읽은 기기 위치 */
    DEVICE("device"),

    /** 이용자가 옮겨 저장한 지도 중심 */
    MAP_CENTER("mapCenter"),
    ;

    companion object {
        fun fromRaw(raw: String?): SunAlarmBasis? = entries.firstOrNull { it.raw == raw }
    }
}

/**
 * 로컬 알림 스케줄러
 * AlarmManager를 사용하여 일출/일몰 알림과 비행 종료일 알림을 예약합니다.
 */
@Singleton
class NotificationScheduler @Inject constructor(
    @ApplicationContext private val context: Context
) {

    companion object {
        private const val TAG = "NotificationScheduler"

        // 일출/일몰 알림 request code 범위
        private const val RC_SUNRISE_30 = 10001
        private const val RC_SUNRISE_10 = 10002
        private const val RC_SUNSET_30 = 10003
        private const val RC_SUNSET_10 = 10004

        // 비행 종료일 알림 request code offset
        private const val RC_END_DATE_OFFSET = 20000

        private const val ALARM_REGISTRY_PREFS = "dronepass_notification_alarms"
        private const val KEY_SCHEDULED_END_DATE_SHAPE_IDS = "scheduled_end_date_shape_ids"
        private const val KEY_SUNRISE_TIMES = "last_sunrise_times"
        private const val KEY_SUNSET_TIMES = "last_sunset_times"
        private const val KEY_SUN_UTC_OFFSET = "last_sun_utc_offset_seconds"
        /** 저장된 해 시각의 기준 종류(3.6.7부터). 좌표나 동의 정보는 넣지 않는다. */
        private const val KEY_SUN_BASIS = "last_sun_basis"
        private const val SUN_TIMES_SEPARATOR = "|"

        /** 그날 마지막 일출·일몰 알림(10분 전)인지. 이 알림을 받은 뒤 다음 이벤트를 예약한다. */
        internal fun isLastSunAlarmRequestCode(requestCode: Int): Boolean =
            requestCode == RC_SUNRISE_10 || requestCode == RC_SUNSET_10

        // Intent extras
        const val EXTRA_NOTIFICATION_TYPE = "notification_type"
        const val EXTRA_NOTIFICATION_TITLE = "notification_title"
        const val EXTRA_NOTIFICATION_BODY = "notification_body"
        const val EXTRA_SHAPE_ID = "shape_id"
        const val EXTRA_NOTIFICATION_ID = "notification_id"

        // 알림 타입
        const val TYPE_SUNRISE = "sunrise"
        const val TYPE_SUNSET = "sunset"
        const val TYPE_END_DATE = "end_date"
    }

    private val alarmManager: AlarmManager? =
        context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager

    // ===== 일출 알림 =====

    /**
     * 일출 알림 예약 (30분 전, 10분 전)
     * iOS처럼 오늘 일출이 지났으면 전달된 후보 중 다음 미래 일출을 사용합니다.
     * 새 시각이 없으면 [basis] 와 같은 종류로 저장해 둔 시각만 씁니다.
     */
    fun scheduleSunriseAlarms(sunriseTimeStrings: List<String>?, utcOffsetSeconds: Int?, basis: SunAlarmBasis) {
        val (times, offsetSeconds) = resolveCachedSunTimes(KEY_SUNRISE_TIMES, sunriseTimeStrings, utcOffsetSeconds, basis)
        val zoneId = resolveNotificationSunZone(offsetSeconds)
        val now = LocalDateTime.now(zoneId)
        val plan = resolveSunAlarmSchedulePlan(times, now)
        if (plan.shouldCancelExisting) {
            cancelSunriseAlarms()
        }

        val basisSuffix = context.getString(sunAlarmBasisSuffixRes(basis))
        val sunriseTime = plan.nextEventTime ?: run {
            if (times.isNullOrEmpty()) {
                Log.w(TAG, "일출 시간이 null이므로 알림을 예약할 수 없습니다.")
            } else {
                Log.w(TAG, "예약 가능한 미래 일출 시간이 없습니다.")
            }
            return
        }

        // 30분 전 알림
        val before30 = sunriseTime.minusMinutes(30)
        if (before30.isAfter(now)) {
            val content = sunriseNotificationContentResources(minutesBefore = 30)
            val body = sunAlarmNotificationBody(context.getString(content.body), basisSuffix)
            scheduleAlarm(
                requestCode = RC_SUNRISE_30,
                triggerTime = before30,
                type = TYPE_SUNRISE,
                title = context.getString(content.title),
                body = body,
                zoneId = zoneId,
            )
            Log.d(TAG, "일출 30분 전 알림 예약: $before30, 본문: $body")
        }

        // 10분 전 알림
        val before10 = sunriseTime.minusMinutes(10)
        if (before10.isAfter(now)) {
            val content = sunriseNotificationContentResources(minutesBefore = 10)
            val body = sunAlarmNotificationBody(context.getString(content.body), basisSuffix)
            scheduleAlarm(
                requestCode = RC_SUNRISE_10,
                triggerTime = before10,
                type = TYPE_SUNRISE,
                title = context.getString(content.title),
                body = body,
                zoneId = zoneId,
            )
            Log.d(TAG, "일출 10분 전 알림 예약: $before10, 본문: $body")
        }
    }

    /**
     * 일출 알림 취소
     */
    fun cancelSunriseAlarms() {
        cancelAlarm(RC_SUNRISE_30)
        cancelAlarm(RC_SUNRISE_10)
        Log.d(TAG, "일출 알림 취소됨")
    }

    // ===== 일몰 알림 =====

    /**
     * 일몰 알림 예약 (30분 전, 10분 전)
     * iOS처럼 오늘 일몰이 지났으면 전달된 후보 중 다음 미래 일몰을 사용합니다.
     * 새 시각이 없으면 [basis] 와 같은 종류로 저장해 둔 시각만 씁니다.
     */
    fun scheduleSunsetAlarms(sunsetTimeStrings: List<String>?, utcOffsetSeconds: Int?, basis: SunAlarmBasis) {
        val (times, offsetSeconds) = resolveCachedSunTimes(KEY_SUNSET_TIMES, sunsetTimeStrings, utcOffsetSeconds, basis)
        val zoneId = resolveNotificationSunZone(offsetSeconds)
        val now = LocalDateTime.now(zoneId)
        val plan = resolveSunAlarmSchedulePlan(times, now)
        if (plan.shouldCancelExisting) {
            cancelSunsetAlarms()
        }

        val basisSuffix = context.getString(sunAlarmBasisSuffixRes(basis))
        val sunsetTime = plan.nextEventTime ?: run {
            if (times.isNullOrEmpty()) {
                Log.w(TAG, "일몰 시간이 null이므로 알림을 예약할 수 없습니다.")
            } else {
                Log.w(TAG, "예약 가능한 미래 일몰 시간이 없습니다.")
            }
            return
        }

        // 30분 전 알림
        val before30 = sunsetTime.minusMinutes(30)
        if (before30.isAfter(now)) {
            val content = sunsetNotificationContentResources(minutesBefore = 30)
            val body = sunAlarmNotificationBody(context.getString(content.body), basisSuffix)
            scheduleAlarm(
                requestCode = RC_SUNSET_30,
                triggerTime = before30,
                type = TYPE_SUNSET,
                title = context.getString(content.title),
                body = body,
                zoneId = zoneId,
            )
            Log.d(TAG, "일몰 30분 전 알림 예약: $before30, 본문: $body")
        }

        // 10분 전 알림
        val before10 = sunsetTime.minusMinutes(10)
        if (before10.isAfter(now)) {
            val content = sunsetNotificationContentResources(minutesBefore = 10)
            val body = sunAlarmNotificationBody(context.getString(content.body), basisSuffix)
            scheduleAlarm(
                requestCode = RC_SUNSET_10,
                triggerTime = before10,
                type = TYPE_SUNSET,
                title = context.getString(content.title),
                body = body,
                zoneId = zoneId,
            )
            Log.d(TAG, "일몰 10분 전 알림 예약: $before10, 본문: $body")
        }
    }

    /**
     * 일몰 알림 취소
     */
    fun cancelSunsetAlarms() {
        cancelAlarm(RC_SUNSET_30)
        cancelAlarm(RC_SUNSET_10)
        Log.d(TAG, "일몰 알림 취소됨")
    }

    // ===== 비행 종료일 알림 =====

    /**
     * 비행 종료일 7일 전 알림 예약
     * @param shapeId 도형 ID
     * @param flightEndDate 비행 종료일 (epoch millis)
     * @param shapeTitle 알림 본문에 표시할 도형명
     */
    fun scheduleEndDateAlarm(
        shapeId: String,
        flightEndDate: Long,
        shapeTitle: String? = null,
    ) {
        cancelEndDateAlarm(shapeId)

        val notifyTime = calculateEndDateNotificationTime(flightEndDate)

        val now = LocalDateTime.now()
        if (!notifyTime.isAfter(now)) {
            Log.d(TAG, "비행 종료일 알림 시간이 이미 지났습니다: shapeId=$shapeId")
            return
        }

        val requestCode = getEndDateRequestCode(shapeId)
        val bodyResource = endDateNotificationBodyResource(shapeTitle)
        val body = bodyResource.shapeTitle
            ?.let { context.getString(bodyResource.body, it) }
            ?: context.getString(bodyResource.body)

        val scheduled = scheduleAlarm(
            requestCode = requestCode,
            triggerTime = notifyTime,
            type = TYPE_END_DATE,
            title = context.getString(R.string.notification_end_date_title),
            body = body,
            shapeId = shapeId
        )
        if (scheduled) {
            registerScheduledEndDateAlarm(shapeId)
        }
        Log.d(TAG, "비행 종료일 알림 예약: shapeId=$shapeId, notifyTime=$notifyTime")
    }

    /**
     * 비행 종료일 알림 취소
     * @param shapeId 도형 ID
     */
    fun cancelEndDateAlarm(shapeId: String) {
        val requestCode = getEndDateRequestCode(shapeId)
        cancelAlarm(requestCode, action = endDateNotificationAction(shapeId))
        // Migration path for alarms scheduled before end-date actions were made unique.
        cancelAlarm(requestCode, action = null)
        unregisterScheduledEndDateAlarm(shapeId)
        Log.d(TAG, "비행 종료일 알림 취소: shapeId=$shapeId")
    }

    /**
     * iOS는 pending notification identifier prefix 로 종료일 알림을 모두 지울 수 있다.
     * AlarmManager는 예약 목록을 열람할 수 없으므로, Android는 직접 예약한 shapeId를
     * 따로 기억하고 현재 로컬 도형 ID와 합쳐 취소한다.
     */
    fun cancelKnownEndDateAlarms(localShapeIds: Iterable<String> = emptyList()) {
        endDateAlarmCancelShapeIds(
            localShapeIds = localShapeIds,
            registeredShapeIds = registeredEndDateAlarmShapeIds(),
        ).forEach(::cancelEndDateAlarm)
    }

    // ===== 내부 메서드 =====

    /**
     * AlarmManager를 사용하여 정확한 알림 예약
     */
    private fun scheduleAlarm(
        requestCode: Int,
        triggerTime: LocalDateTime,
        type: String,
        title: String,
        body: String,
        shapeId: String? = null,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Boolean {
        val alarmManager = alarmManager ?: run {
            Log.w(TAG, "AlarmManager를 가져올 수 없어 알림 예약을 건너뜁니다.")
            return false
        }
        val intent = Intent(context, NotificationReceiver::class.java).apply {
            if (type == TYPE_END_DATE && shapeId != null) {
                action = endDateNotificationAction(shapeId)
            }
            putExtra(EXTRA_NOTIFICATION_TYPE, type)
            putExtra(EXTRA_NOTIFICATION_TITLE, title)
            putExtra(EXTRA_NOTIFICATION_BODY, body)
            putExtra(EXTRA_NOTIFICATION_ID, requestCode)
            if (shapeId != null) {
                putExtra(EXTRA_SHAPE_ID, shapeId)
            }
        }

        val pendingIntent = PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val triggerAtMillis = calculateNotificationTriggerAtMillis(triggerTime, zoneId)

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                // Android 12+ : canScheduleExactAlarms() 확인
                if (alarmManager.canScheduleExactAlarms()) {
                    alarmManager.setExactAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        triggerAtMillis,
                        pendingIntent
                    )
                } else {
                    // 정확한 알림 권한이 없으면 일반 알림 사용
                    alarmManager.setAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        triggerAtMillis,
                        pendingIntent
                    )
                    Log.w(TAG, "정확한 알림 권한이 없어 일반 알림으로 예약합니다.")
                }
            } else {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtMillis,
                    pendingIntent
                )
            }
            return true
        } catch (e: SecurityException) {
            Log.e(TAG, "알림 예약 실패: 권한 부족", e)
            // Fallback: 비정확한 알림 사용
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                triggerAtMillis,
                pendingIntent
            )
            return true
        }
    }

    /**
     * 예약된 알림 취소
     */
    private fun cancelAlarm(requestCode: Int, action: String? = null) {
        val alarmManager = alarmManager ?: run {
            Log.w(TAG, "AlarmManager를 가져올 수 없어 알림 취소를 건너뜁니다.")
            return
        }
        val intent = Intent(context, NotificationReceiver::class.java).apply {
            this.action = action
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        pendingIntent?.let {
            alarmManager.cancel(it)
            it.cancel()
        }
    }

    /**
     * shapeId에서 고유한 request code 생성
     * hashCode를 사용하여 양수 범위로 변환
     */
    private fun getEndDateRequestCode(shapeId: String): Int {
        return RC_END_DATE_OFFSET + (shapeId.hashCode() and 0x7FFFFFFF) % 10000
    }

    private val alarmRegistryPrefs by lazy {
        context.getSharedPreferences(ALARM_REGISTRY_PREFS, Context.MODE_PRIVATE)
    }

    /**
     * 저장된 일출·일몰 시각의 기준 종류. 3.6.6까지 저장한 시각에는 종류가 없어 null 이다.
     * 알 수 없는 값도 null 로 본다.
     */
    fun storedSunAlarmBasis(): SunAlarmBasis? =
        SunAlarmBasis.fromRaw(alarmRegistryPrefs.getString(KEY_SUN_BASIS, null))

    /** 저장된 일출·일몰 시각·`UTC` 차이·종류 중 남은 것이 있는지. */
    fun hasSunAlarmCache(): Boolean =
        listOf(KEY_SUNRISE_TIMES, KEY_SUNSET_TIMES, KEY_SUN_UTC_OFFSET, KEY_SUN_BASIS).any(alarmRegistryPrefs::contains)

    /**
     * 저장된 일출·일몰 시각·`UTC` 차이·종류만 지운다. 같은 파일의 종료일 등록부는 남긴다(파일 전체를 비우지 않는다).
     */
    fun clearSunAlarmCache() {
        alarmRegistryPrefs.edit()
            .remove(KEY_SUNRISE_TIMES)
            .remove(KEY_SUNSET_TIMES)
            .remove(KEY_SUN_UTC_OFFSET)
            .remove(KEY_SUN_BASIS)
            .commit()
    }

    /**
     * 새 시각을 받으면 종류와 함께 저장하고, 없으면 같은 종류로 저장해 둔 시각만 돌려준다.
     * 종류가 다른 시각이 남아 있으면 새 시각을 저장할 때 함께 지운다.
     */
    private fun resolveCachedSunTimes(
        key: String,
        fresh: List<String>?,
        freshUtcOffsetSeconds: Int?,
        basis: SunAlarmBasis,
    ): Pair<List<String>?, Int?> {
        if (!fresh.isNullOrEmpty()) {
            val sameBasis = storedSunAlarmBasis() == basis
            alarmRegistryPrefs.edit().apply {
                if (!sameBasis) {
                    remove(KEY_SUNRISE_TIMES)
                    remove(KEY_SUNSET_TIMES)
                    remove(KEY_SUN_UTC_OFFSET)
                }
                putString(key, fresh.joinToString(SUN_TIMES_SEPARATOR))
                if (freshUtcOffsetSeconds != null) putInt(KEY_SUN_UTC_OFFSET, freshUtcOffsetSeconds)
                putString(KEY_SUN_BASIS, basis.raw)
            }.apply()
            return fresh to freshUtcOffsetSeconds
        }
        if (storedSunAlarmBasis() != basis) return null to freshUtcOffsetSeconds
        val cached = alarmRegistryPrefs.getString(key, null)
            ?.split(SUN_TIMES_SEPARATOR)
            ?.filter { it.isNotBlank() }
        val times = resolveSunEventTimes(fresh, cached) ?: return null to freshUtcOffsetSeconds
        Log.d(TAG, "새 일출·일몰 시각이 없어 저장된 시각으로 예약합니다.")
        val offset = if (alarmRegistryPrefs.contains(KEY_SUN_UTC_OFFSET)) {
            alarmRegistryPrefs.getInt(KEY_SUN_UTC_OFFSET, 0)
        } else {
            freshUtcOffsetSeconds
        }
        return times to offset
    }

    private fun registeredEndDateAlarmShapeIds(): Set<String> {
        return alarmRegistryPrefs
            .getStringSet(KEY_SCHEDULED_END_DATE_SHAPE_IDS, emptySet())
            .orEmpty()
            .filter { it.isNotBlank() }
            .toSet()
    }

    private fun registerScheduledEndDateAlarm(shapeId: String) {
        if (shapeId.isBlank()) return
        val updated = registeredEndDateAlarmShapeIds() + shapeId
        alarmRegistryPrefs.edit()
            .putStringSet(KEY_SCHEDULED_END_DATE_SHAPE_IDS, updated)
            .apply()
    }

    private fun unregisterScheduledEndDateAlarm(shapeId: String) {
        if (shapeId.isBlank()) return
        val updated = registeredEndDateAlarmShapeIds() - shapeId
        alarmRegistryPrefs.edit().apply {
            if (updated.isEmpty()) {
                remove(KEY_SCHEDULED_END_DATE_SHAPE_IDS)
            } else {
                putStringSet(KEY_SCHEDULED_END_DATE_SHAPE_IDS, updated)
            }
        }.apply()
    }
}
