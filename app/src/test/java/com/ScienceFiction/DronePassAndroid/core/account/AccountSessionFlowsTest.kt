package com.ScienceFiction.DronePassAndroid.core.account

import com.ScienceFiction.DronePassAndroid.core.data.repository.TagPreferenceKeys
import com.ScienceFiction.DronePassAndroid.core.data.sync.SyncPreferenceKeys
import com.ScienceFiction.DronePassAndroid.core.location.testPreferencesDataStore
import com.ScienceFiction.DronePassAndroid.domain.model.TagModel
import com.ScienceFiction.DronePassAndroid.feature.account.ImportPromptButton
import com.ScienceFiction.DronePassAndroid.feature.account.importPromptButtons
import com.ScienceFiction.DronePassAndroid.feature.drone.DroneSelectionPreferenceKeys
import com.ScienceFiction.DronePassAndroid.feature.profile.ProfilePreferenceKeys
import com.ScienceFiction.DronePassAndroid.feature.shape.ShapeEditPreferenceKeys
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** 기기 데이터 주인 관문의 동작과 로그아웃·가져오기·탈퇴 흐름의 순서(3.6.0 재설계). */
class AccountSessionFlowsTest {

    @get:Rule
    val folder = TemporaryFolder()

    private var signedInUid: String? = "A"
    private fun newSession() = AccountSession(testPreferencesDataStore(folder.root)) { signedInUid }

    // region 관문

    @Test
    fun `gate opens only for the signed in owner and closing it invalidates every earlier ticket`() = runBlocking {
        val session = newSession()
        assertNull(session.syncTicket())

        session.openGate("A")
        val ticket = requireNotNull(session.syncTicket())
        assertTrue(session.isValid(ticket))

        session.closeGate()
        assertFalse(session.isValid(ticket))
        assertNull(session.syncTicket())
    }

    @Test
    fun `a ticket from before an account change can never commit to room`() = runBlocking {
        val session = newSession()
        session.openGate("A")
        val ticket = requireNotNull(session.syncTicket())

        signedInUid = "B"
        assertFalse(session.isValid(ticket))
        var committed = false
        val result = runCatching { session.commit(ticket) { committed = true } }

        assertTrue(result.exceptionOrNull() is StaleSyncTicketException)
        assertFalse(committed)
    }

    @Test
    fun `permission denied closes the gate, invalidates the ticket and is not reopened in this process`() = runBlocking {
        val session = newSession()
        session.openGate("A")
        val ticket = requireNotNull(session.syncTicket())

        session.reportPermissionDenied(ticket)

        assertFalse(session.isValid(ticket))
        assertNull(session.syncTicket())
        // 다시 열어도 같은 계정은 막는다(같은 오류를 되풀이하지 않는다). 다시 판단해 동기화를 시작할 때만 풀린다.
        session.openGate("A")
        assertNull(session.syncTicket())
        session.clearPermissionDenied()
        session.openGate("A")
        assertNotNull(session.syncTicket())
    }

    @Test
    fun `a denial from the current ticket closes the gate and is reported with the new generation`() = runBlocking {
        val session = newSession()
        session.openGate("A")
        val ticket = requireNotNull(session.syncTicket())

        val denials = denialsDuring(session) { session.reportPermissionDenied(ticket) }

        assertEquals(1, denials.size)
        assertEquals("A", denials.single().uid)
        assertTrue(session.isCurrent(denials.single()))
        assertNull(session.openUid.value)
        assertFalse(session.isValid(ticket))
    }

    @Test
    fun `a late denial from before the gate reopened for the same account is ignored`() = runBlocking {
        val session = newSession()
        session.openGate("A")
        val old = requireNotNull(session.syncTicket())
        // SESSION_LOST 로 닫고, 같은 계정 재로그인의 startAccountSync 순서(막힘 풀기 → 열기)로 다시 연다.
        session.closeGate()
        session.clearPermissionDenied()
        session.openGate("A")

        val denials = denialsDuring(session) { session.reportPermissionDenied(old) }

        assertTrue(denials.isEmpty())
        assertEquals("A", session.openUid.value)
        assertNotNull(session.syncTicket())
    }

    @Test
    fun `a denial that arrives after the signed in account changed is ignored`() = runBlocking {
        val session = newSession()
        session.openGate("A")
        val ticket = requireNotNull(session.syncTicket())

        signedInUid = "B"
        val toOtherAccount = denialsDuring(session) { session.reportPermissionDenied(ticket) }
        signedInUid = null
        val whileSignedOut = denialsDuring(session) { session.reportPermissionDenied(ticket) }

        assertTrue(toOtherAccount.isEmpty())
        assertTrue(whileSignedOut.isEmpty())
        // 관문은 판단(SESSION_LOST·GUEST_IDLE)이 닫는다. 거절이 막힘을 남기지 않았으므로 같은 계정으로 돌아오면 그대로 쓸 수 있다.
        signedInUid = "A"
        assertTrue(session.isValid(ticket))
    }

    @Test
    fun `the same denial reported twice is accepted once`() = runBlocking {
        val session = newSession()
        session.openGate("A")
        val ticket = requireNotNull(session.syncTicket())

        val denials = denialsDuring(session) {
            session.reportPermissionDenied(ticket)
            yield()
            session.reportPermissionDenied(ticket)
        }

        assertEquals(1, denials.size)
    }

    @Test
    fun `denials during logout upload and import are still reported so a deletion lock is detected`() = runBlocking {
        val session = newSession()
        session.openGate("A")
        // 로그아웃 ①: 관문을 닫은 뒤 흐름 티켓을 받는다.
        session.closeGate()
        val flush = session.issueFlowTicket("A", SyncTicketPurpose.LOGOUT_FLUSH)
        val flushDenials = denialsDuring(session) { session.reportPermissionDenied(flush) }

        assertEquals(listOf("A"), flushDenials.map { it.uid })
        assertTrue(session.isCurrent(flushDenials.single()))
        assertFalse(session.isValid(flush))

        // 가져오기: 이 계정이 막히지 않은 상태에서, 관문이 닫힌 채 흐름 티켓을 받는다.
        session.clearPermissionDenied()
        val import = session.issueFlowTicket("A", SyncTicketPurpose.IMPORT)
        val importDenials = denialsDuring(session) { session.reportPermissionDenied(import) }

        assertEquals(listOf("A"), importDenials.map { it.uid })
        assertTrue(session.isCurrent(importDenials.single()))
        assertFalse(session.isValid(import))
    }

    @Test
    fun `token revocation then re-login to the same account keeps syncing despite late denials`() = runBlocking {
        val session = newSession()
        // 로그인 → startAccountSync. 리스너와 첫 동기화가 이 티켓을 쓴다.
        session.clearPermissionDenied()
        session.openGate("A")
        val beforeRevocation = requireNotNull(session.syncTicket())

        // 서버가 토큰을 철회해 Auth 가 nil → SESSION_LOST. 그 사이 옛 요청의 거절이 돌아온다(iOS L-10 순서).
        signedInUid = null
        session.closeGate()
        val whileSignedOut = denialsDuring(session) { session.reportPermissionDenied(beforeRevocation) }

        // 같은 계정으로 다시 로그인 → OPEN_GATE → startAccountSync. 그 뒤에 옛 요청의 거절이 또 돌아온다.
        signedInUid = "A"
        session.clearPermissionDenied()
        session.openGate("A")
        val afterRelogin = denialsDuring(session) { session.reportPermissionDenied(beforeRevocation) }

        assertTrue(whileSignedOut.isEmpty())
        assertTrue(afterRelogin.isEmpty())
        assertEquals("A", session.openUid.value)
        val current = requireNotNull(session.syncTicket())
        assertTrue(session.isValid(current))

        // 지금 세션의 거절은 받아들이지만, 처리하기 전에 관문이 다시 열리면 새 세션의 리스너를 끄지 않는다(isCurrent false).
        val denial = denialsDuring(session) { session.reportPermissionDenied(current) }.single()
        session.clearPermissionDenied()
        session.openGate("A")
        assertFalse(session.isCurrent(denial))
        assertNotNull(session.syncTicket())
    }

    @Test
    fun `a stale denial never stops the new session's listeners but the deletion check still runs`() {
        val flows = source("core/account/AccountSessionFlows.kt")
        val denied = flows.substringAfter("private suspend fun onPermissionDenied(").substringBefore("// endregion")
        assertOrder(denied, listOf("if (session.isCurrent(denial)) realtimeSyncManager.stopListening()", "runCatching { reloadAccountStatus(user) }"))
        assertEquals(1, Regex("""stopListening\(\)""").findAll(denied).count())
        // 재로그인 때 막힘을 먼저 풀고 관문을 연다(재로그인 전에 받아들인 거절이 새 세션을 막지 않는다).
        val start = flows.substringAfter("private suspend fun startAccountSync(").substringBefore("private suspend fun runInitialSync(")
        assertOrder(start, listOf("session.clearPermissionDenied()", "session.openGate(uid)", "session.syncTicket()"))
        val session = source("core/account/AccountSession.kt").substringAfter("internal fun reportPermissionDenied(")
            .substringBefore("internal fun isCurrent(")
        assertOrder(session, listOf("currentUid() != ticket.uid", "generation.compareAndSet(ticket.generation, ticket.generation + 1)", "_openUid.value = null", "tryEmit"))
    }

    @Test
    fun `flow tickets work while the gate is closed but die when the gate changes`() = runBlocking {
        val session = newSession()
        val flush = session.issueFlowTicket("A", SyncTicketPurpose.LOGOUT_FLUSH)
        assertTrue(session.isValid(flush))

        session.closeGate()
        assertFalse(session.isValid(flush))
        assertTrue(runCatching { session.issueFlowTicket("A", SyncTicketPurpose.SYNC) }.isFailure)
    }

    @Test
    fun `stores report permission denied to the gate before rethrowing`() {
        val text = source("core/account/AccountSession.kt").substringAfter("suspend fun <T> remote(")
            .substringBefore("internal fun reportPermissionDenied")
        assertOrder(text, listOf("requireValid(ticket)", "request(ticket.uid)", "if (e.isPermissionDenied()) reportPermissionDenied(ticket)", "throw e"))
    }

    // endregion

    // region 저장 표기

    @Test
    fun `owner and journal encodings round trip and reject garbage`() {
        listOf(LocalDataOwner.Guest, LocalDataOwner.Account("A"), LocalDataOwner.Legacy("B")).forEach {
            assertEquals(it, decodeLocalDataOwner(it.encode()))
        }
        assertEquals("uid:A", LocalDataOwner.Account("A").encode())
        assertNull(decodeLocalDataOwner("uid:"))
        assertNull(decodeLocalDataOwner("someone"))

        listOf(
            AccountJournal.Logout("A", LogoutStep.FLUSHING),
            AccountJournal.Logout("A", LogoutStep.SIGNING_OUT),
            AccountJournal.Logout("A", LogoutStep.WIPING),
            AccountJournal.Deleting("A"),
            AccountJournal.Deleting("A", startedAtMillis = 1_790_000_000_000L),
        ).forEach { assertEquals(it, decodeAccountJournal(it.encode())) }
        // 108 이하가 남긴 시작 시각 없는 탈퇴 journal 도 읽는다.
        assertEquals(AccountJournal.Deleting("A"), decodeAccountJournal("deleting|A"))
        assertNull(decodeAccountJournal("deleting|A|soon"))
        assertNull(decodeAccountJournal("logout|nope|A"))
        assertNull(decodeAccountJournal(null))
    }

    @Test
    fun `owner, pending import, journal and epoch are kept in DataStore`() = runBlocking {
        val session = newSession()
        assertNull(session.state().owner)
        session.updateState {
            writeAccountOwner(LocalDataOwner.Account("A"))
            writePendingImportUid("B")
            writeAccountJournal(AccountJournal.Logout("A", LogoutStep.SIGNING_OUT))
            bumpAccountEpoch()
            bumpAccountEpoch()
        }
        val state = session.state()
        assertEquals(LocalDataOwner.Account("A"), state.owner)
        assertEquals("B", state.pendingImportUid)
        assertEquals(AccountJournal.Logout("A", LogoutStep.SIGNING_OUT), state.journal)
        assertEquals(2L, state.epoch)
    }

    // endregion

    // region 로그아웃 ① 업로드 대상

    private data class Item(val id: String, val updatedAt: Long, val deletedAt: Long? = null)

    @Test
    fun `logout uploads only items missing on the server or newer than it`() {
        val local = listOf(
            Item("only-local", 5),
            Item("only-local-deleted", 5, deletedAt = 5),
            Item("newer", 9),
            Item("newer-deleted", 9, deletedAt = 9),
            Item("same", 5),
            Item("within-1ms", 6),
            Item("older", 3),
        )
        val server = listOf(
            Item("newer", 5), Item("newer-deleted", 5), Item("same", 5), Item("within-1ms", 5), Item("older", 7),
        )

        val upload = logoutFlushItems(local, server, Item::id, Item::updatedAt, Item::deletedAt)

        // 다른 기기에서 고친 더 새로운 서버 값은 덮어쓰지 않는다(예전의 "활성 항목 전부 업로드"와 다르다).
        // 1ms 이하 차이는 같은 쓰기로 보고 올리지 않는다(계약 "삭제·충돌").
        assertEquals(listOf("only-local", "newer", "newer-deleted"), upload.map { it.id })
    }

    // endregion

    // region 흐름 순서(소스 계약)

    @Test
    fun `logout writes a journal at each step and signs out before wiping`() {
        val logout = source("core/account/AccountSessionFlows.kt")
            .substringAfter("private suspend fun logoutLocked(").substringBefore("private suspend fun flushBeforeLogout(")
        assertOrder(
            logout,
            listOf(
                "AccountJournal.Logout(uid, LogoutStep.FLUSHING)",
                "session.closeGate()",
                "realtimeSyncManager.stopListeningAndWait()",
                "sketchRepository.cancelAllPendingSyncsAndWait()",
                "withTimeout(LOGOUT_FLUSH_TIMEOUT_MS) { flushBeforeLogout(uid) }",
                "LogoutResult.NEEDS_OFFLINE_CONFIRMATION",
                "AccountJournal.Logout(uid, LogoutStep.SIGNING_OUT)",
                "FcmService.deactivateTokenAndWait(context)",
                "auth.signOut()",
                "LogoutResult.FAILED",
                "finishLogoutWipe()",
                "analyticsLogger.logLogout()",
            ),
        )
        assertEquals(10_000L, LOGOUT_FLUSH_TIMEOUT_MS)
        val flush = source("core/account/AccountSessionFlows.kt")
            .substringAfter("private suspend fun flushBeforeLogout(").substringBefore("private suspend fun uploadAndMark(")
        assertOrder(
            flush,
            listOf(
                "Source.SERVER",
                "logoutFlushItems(",
                // 색 맞춤은 서버를 읽은 뒤 병합한 상태로 한다(기기 사본에 먼저 맞추면 서버의 tagId·새 제목을 덮는다)
                "logoutShapesToUpload(",
                "readServerTags(ticket)",
                "logoutTagFlush(",
                "uploadAndMark(ticket, drones, tagFlush.toUpload, shapes, sketches) + tagFlush.unsavableCount",
                "firestore.waitForPendingWrites().await()",
            ),
        )
        assertFalse(flush.contains("syncShapeColorsWithDrones("))
    }

    @Test
    fun `logout flush counts device tags as unsavable only when server tags are denied`() {
        val tag = TagModel(id = "T1", name = "촬영", createdAt = 1_000L, updatedAt = 2_000L)
        val deleted = TagModel(id = "T2", name = "현장", createdAt = 1_000L, updatedAt = 2_000L, deletedAt = 2_000L)

        // 거절(null): 태그는 올리지 않고 기기 활성 태그 수만 저장 불가로 센다(삭제 표시는 세지 않음)
        val denied = logoutTagFlush(listOf(tag, deleted), serverTags = null)
        assertTrue(denied.toUpload.isEmpty())
        assertEquals(1, denied.unsavableCount)

        // 읽기 성공: 병합의 toUpload 를 올리고 저장 불가는 없다
        val read = logoutTagFlush(listOf(tag, deleted), serverTags = emptyList())
        assertEquals(setOf("T1"), read.toUpload.map { it.id }.toSet())
        assertEquals(0, read.unsavableCount)

        // 서버가 더 새로우면 올릴 것이 없다
        val newer = logoutTagFlush(listOf(tag), serverTags = listOf(tag.copy(name = "항공", updatedAt = 3_000L)))
        assertTrue(newer.toUpload.isEmpty())
        assertEquals(0, newer.unsavableCount)

        // 거절이어도 기기에 활성 태그가 없으면 경고할 것이 없다
        assertEquals(0, logoutTagFlush(listOf(deleted), serverTags = null).unsavableCount)
    }

    @Test
    fun `import waits for retry when server tags are denied and device has active tags`() {
        val tag = TagModel(id = "T1", name = "촬영", createdAt = 1_000L, updatedAt = 2_000L)
        assertTrue(importBlockedByUnreadableTags(listOf(tag), serverTags = null))
        assertFalse(importBlockedByUnreadableTags(listOf(tag.copy(deletedAt = 2_000L)), serverTags = null))
        assertFalse(importBlockedByUnreadableTags(emptyList(), serverTags = null))
        assertFalse(importBlockedByUnreadableTags(listOf(tag), serverTags = emptyList()))

        // 후보 계산 전에 막고, 예외는 evaluateImport·chooseImport 가 ImportCheckFailed 로 바꾼다
        val flows = source("core/account/AccountSessionFlows.kt")
        val compute = flows.substringAfter("private suspend fun computeCandidatesFromServer(")
            .substringBefore("fun chooseImport(")
        assertOrder(
            compute,
            listOf(
                "readServerTags(ticket)",
                "if (importBlockedByUnreadableTags(localTags, serverTags)) throw ServerTagsUnreadableException()",
                "computeImportCandidates(",
            ),
        )
        assertOrder(
            flows.substringAfter("private suspend fun evaluateImport(").substringBefore("private suspend fun readImportCandidates("),
            listOf("readImportCandidates(authUid)", "catch (e: Exception)", "AccountPrompt.ImportCheckFailed(authUid)"),
        )
        // 거절만 null 로 넘기고 다른 실패는 던진다
        val read = flows.substringAfter("private suspend fun readServerTags(").substringBefore("// endregion")
        assertOrder(read, listOf("tagStore.loadAllTagsIncludingDeleted(ticket, Source.SERVER)", "if (!e.isPermissionDenied()) throw e", "null"))
    }

    @Test
    fun `every full shape sync recolors shapes to their drones after merging with the server`() {
        // 관문을 연 첫 동기화(처음 로그인·가져오기 포함), 실시간 반영, 수동 백업이 모두 이 경로를 지난다.
        // 기기 값이 아니라 병합 뒤 상태로 판단해야 서버에만 남은 옛 색도 고쳐진다(계약 "삭제·충돌").
        val initial = source("core/account/AccountSessionFlows.kt")
            .substringAfter("private suspend fun runInitialSync(").substringBefore("sketchRepository.performFullSync(ticket)")
        assertOrder(initial, listOf("droneRepository.performFullSync(ticket)", "shapeRepository.performFullSync(ticket)"))
        val fullSync = source("core/data/repository/ShapeRepository.kt")
            .substringAfter("suspend fun performFullSync(ticket: SyncTicket)").substringBefore("performFullSync 완료")
        assertOrder(
            fullSync,
            listOf(
                "mergeShapesForFullSync(",
                "shapeDao.insertShapes(toWrite.map { it.toEntity() })",
                "shapeFirebaseStore.saveShapes(ticket, toUpload)",
                "recolorShapesToDronesLocally(database.droneDao().getAllDronesOnce()",
                "shapeFirebaseStore.saveShapes(ticket, recolored)",
                "shapeFirebaseStore.updateServerMetadata(ticket)",
            ),
        )
    }

    @Test
    fun `logout and account deletion run in the app scope so closing the screen does not cut them off`() {
        val flows = source("core/account/AccountSessionFlows.kt")
        assertTrue(flows.contains("scope.async { evaluationMutex.withLock { logoutLocked(proceedWithoutUpload, discardUnsavable) } }.await()"))
        assertTrue(flows.contains("scope.async { evaluationMutex.withLock { deleteAccountLocked(activity) } }.await()"))
    }

    @Test
    fun `wiping closes the gate and waits for running syncs before deleting device data`() {
        val wipe = source("core/account/AccountSessionFlows.kt")
            .substringAfter("private suspend fun wipeDeviceAccountData()").substringBefore("private fun markNeedsFirestoreClear()")
        assertOrder(
            wipe,
            listOf(
                "session.closeGate()",
                "realtimeSyncManager.stopListeningAndWait()",
                "sketchRepository.cancelAllPendingSyncsAndWait()",
                // ShapeRepository.deleteAllShapes 가 도형 종료 알람과 예약 목록도 정리한다.
                "shapeRepository.deleteAllShapes()",
                "droneRepository.deleteAllDrones()",
                "sketchRepository.deleteAllSketchesLocally()",
                "droneSelectionState.resetForAccountSwitch()",
                "realtimeSyncManager.resetSyncTrackingForAccountSwitch()",
                "DEVICE_ACCOUNT_DATA_PREFERENCE_KEYS",
                "encryptedPrefsHelper.clearAccountKeys()",
                "NotificationManagerCompat.from(context).cancelAll()",
            ),
        )
        val finish = source("core/account/AccountSessionFlows.kt")
            .substringAfter("private suspend fun finishLogoutWipe()").substringBefore("// endregion")
        assertOrder(
            finish,
            listOf(
                "LogoutStep.WIPING",
                "wipeDeviceAccountData()",
                "markNeedsFirestoreClear()",
                "writeAccountOwner(LocalDataOwner.Guest)",
                "writeAccountJournal(null)",
                "bumpAccountEpoch()",
                "droneRepository.ensureDefaultDroneIfNeeded()",
            ),
        )
    }

    /**
     * regulatory 4-8: 기기 데이터를 지우는 모든 경로(로그아웃·탈퇴, [이 기기 데이터 삭제], 가져오기에서 지우기)가 같은 정리
     * 함수를 거쳐 [DEVICE_ACCOUNT_DATA_PREFERENCE_KEYS](지도 시작 위치 포함)를 지운다.
     */
    @Test
    fun `every device data wipe path removes the same preference keys including the map start position`() {
        val flows = source("core/account/AccountSessionFlows.kt")
        val callers = Regex("""(?m)^\s*(?:private )?(?:suspend )?fun (\w+)\(""").findAll(flows).map { it.range.first to it.groupValues[1] }.toList()
        val wipeCalls = Regex("""(?<!fun )wipeDeviceAccountData\(\)""").findAll(flows).map { call ->
            callers.last { it.first < call.range.first }.second
        }.toSet()
        assertEquals(setOf("adoptEmpty", "finishLogoutWipe", "deleteDeviceDataAfterSessionLost"), wipeCalls)
        // [이 기기 데이터 삭제](세션이 사라진 뒤)와 가져오기 창의 [지우기](adoptEmpty) 경로
        assertTrue(flows.substringAfter("fun deleteDeviceDataAfterSessionLost()").substringBefore("\n    }\n").contains("wipeDeviceAccountData()"))
        assertTrue(flows.substringAfter("fun chooseDeleteDeviceDataForImport(").substringBefore("\n    }\n").contains("adoptEmpty(uid)"))
        // 탈퇴 정리는 로그아웃 정리를 거친다.
        assertTrue(flows.substringAfter("private suspend fun finishDeletionWipe()").substringBefore("\n    }\n").contains("finishLogoutWipe()"))
        // 정리 함수는 키 목록을 지우고, 목록에는 지도 시작 위치(손·도형, 버튼)가 있다.
        assertTrue(flows.substringAfter("private suspend fun wipeDeviceAccountData()").substringBefore("\n    }\n")
            .contains("DEVICE_ACCOUNT_DATA_PREFERENCE_KEYS.forEach { preferences.remove(it) }"))
        val keys = DEVICE_ACCOUNT_DATA_PREFERENCE_KEYS.map { it.name }.toSet()
        assertTrue(keys.containsAll(listOf(
            "map_center_v2_latitude", "map_center_v2_longitude",
            "map_center_button_v1_latitude", "map_center_button_v1_longitude",
        )))
        // 알림용 위치·위치 동의·이용 기록은 목록에 없다.
        assertTrue(keys.none { it.startsWith("last_known_") || it.startsWith("location_") })
    }

    @Test
    fun `device data keys cover sync, backup, drone selection and last selected drone`() {
        assertEquals(
            setOf(
                SyncPreferenceKeys.LAST_SYNC_TIME,
                SyncPreferenceKeys.LAST_LOCAL_MODIFICATION_TIME,
                SyncPreferenceKeys.LAST_LOCAL_DRONE_MODIFICATION_TIME,
                SyncPreferenceKeys.SYNCED_SHAPE_BASELINE,
                SyncPreferenceKeys.LAST_SKETCH_SYNC_TIME,
                SyncPreferenceKeys.LAST_LOCAL_SKETCH_MODIFICATION_TIME,
                ProfilePreferenceKeys.LAST_BACKUP_TIME,
                ProfilePreferenceKeys.LEGACY_LAST_BACKUP_TIME,
                ProfilePreferenceKeys.CLOUD_BACKUP_ENABLED,
                ProfilePreferenceKeys.LEGACY_CLOUD_BACKUP_ENABLED,
                DroneSelectionPreferenceKeys.SELECTED_DRONE_ID,
                DroneSelectionPreferenceKeys.SELECTED_DRONE_IDS,
                DroneSelectionPreferenceKeys.LEGACY_SELECTED_DRONE_IDS,
                ShapeEditPreferenceKeys.LAST_SELECTED_DRONE_ID,
                ShapeEditPreferenceKeys.LEGACY_LAST_SELECTED_DRONE_ID,
                TagPreferenceKeys.HIDDEN_FILTER_KEYS,
                com.ScienceFiction.DronePassAndroid.core.location.LocationConsentKeys.MAP_CENTER_LATITUDE,
                com.ScienceFiction.DronePassAndroid.core.location.LocationConsentKeys.MAP_CENTER_LONGITUDE,
                com.ScienceFiction.DronePassAndroid.core.location.LocationConsentKeys.BUTTON_MAP_CENTER_LATITUDE,
                com.ScienceFiction.DronePassAndroid.core.location.LocationConsentKeys.BUTTON_MAP_CENTER_LONGITUDE,
            ),
            DEVICE_ACCOUNT_DATA_PREFERENCE_KEYS.toSet(),
        )
        assertEquals(
            listOf("selected_drone_ids", "last_selected_drone_id", "last_backup_time"),
            listOf(
                DroneSelectionPreferenceKeys.LEGACY_SELECTED_DRONE_IDS.name,
                ShapeEditPreferenceKeys.LEGACY_LAST_SELECTED_DRONE_ID.name,
                ProfilePreferenceKeys.LEGACY_LAST_BACKUP_TIME.name,
            ),
        )
    }

    @Test
    fun `account deletion records its journal before calling the server and keeps the device id`() {
        val delete = source("core/account/AccountSessionFlows.kt")
            .substringAfter("private suspend fun deleteAccountLocked(").substringBefore("private suspend fun checkDeletedAccount()")
        assertOrder(
            delete,
            listOf(
                "writeAccountJournal(AccountJournal.Deleting(uid))",
                "session.closeGate()",
                "accountDeletionService.deleteCurrentAccount(activity)",
                "if (result.isFailure)",
                "writeAccountJournal(null)",
                "finishDeletionWipe()",
            ),
        )
        // DeviceUUID·fcm_device_id 는 같은 EncryptedPrefs 파일에 있으므로 파일 전체를 지우지 않는다.
        val prefs = source("core/data/local/EncryptedPrefsHelper.kt")
        assertFalse(prefs.contains("clear()"))
        assertTrue(prefs.contains("fun clearAccountKeys()"))
    }

    @Test
    fun `deletion start time is recorded right before the server call and drives the 15 minute grace`() {
        val delete = source("core/account/AccountSessionFlows.kt")
            .substringAfter("private suspend fun deleteAccountLocked(").substringBefore("private suspend fun checkDeletedAccount(")
        assertOrder(
            delete,
            listOf(
                "writeAccountJournal(AccountJournal.Deleting(uid))",
                "accountDeletionService.deleteCurrentAccount(activity) {",
                "writeAccountJournal(AccountJournal.Deleting(uid, System.currentTimeMillis()))",
            ),
        )
        val service = source("feature/profile/AccountDeletionService.kt")
        assertOrder(service, listOf("revokeAppleAccessToken(activity)", "call = {", "beforeServerCall()", "getHttpsCallable(ACCOUNT_DELETION_FUNCTION_NAME)"))

        assertEquals(0L, minutesSinceDeletionStart(1_000L, 59_999L))
        assertEquals(15L, minutesSinceDeletionStart(0L, 15 * 60_000L))
        assertEquals(0L, minutesSinceDeletionStart(100_000L, 0L))
        assertNull(minutesSinceDeletionStart(null, 0L))
    }

    @Test
    fun `returning to the app rechecks a pending deletion journal`() {
        val foreground = source("core/account/AccountSessionFlows.kt").substringAfter("fun onForeground()").substringBefore("// region 판단")
        assertTrue(foreground.contains("state.journal is AccountJournal.Deleting"))
        assertTrue(foreground.contains("evaluateLocked()"))
    }

    @Test
    fun `firestore cache is cleared on the next launch before the first account evaluation`() {
        val app = source("app/DronePassApplication.kt")
        assertOrder(app, listOf("clearFirestorePersistenceIfNeeded(this)", "accountSessionFlows.start()"))
    }

    @Test
    fun `import, replace and session lost prompts treat dismissal as cancel`() {
        val dialogs = source("feature/account/AccountSessionDialogs.kt")
        assertTrue(dialogs.contains("onDismissRequest = { viewModel.cancelImport(current.uid) }"))
        assertTrue(dialogs.contains("onDismissRequest = { viewModel.cancelReplace(current.uid) }"))
        assertTrue(dialogs.contains("onDismissRequest = { viewModel.acknowledgeSessionLost() }"))
        // 삭제는 개수를 보여 주며 한 번 더 묻는다.
        assertTrue(dialogs.contains("R.string.account_import_delete_confirm_message, itemCount"))
    }

    @Test
    fun `answers are checked against the pending question so a repeated answer does nothing`() {
        val flows = source("core/account/AccountSessionFlows.kt")
        listOf("fun chooseImport(", "fun chooseDeleteDeviceDataForImport(", "fun cancelImport(").forEach { name ->
            val body = flows.substringAfter(name).substringBefore("\n    }\n")
            assertTrue(name, body.contains("if (!isAskingImport(uid)) return@withLock"))
        }
    }

    @Test
    fun `possibly another account's data defaults to delete`() {
        assertEquals(ImportPromptButton.DELETE, importPromptButtons(ImportPromptKind.LEGACY_OTHER_ACCOUNT).first())
        assertEquals(ImportPromptButton.IMPORT, importPromptButtons(ImportPromptKind.GUEST).first())
        assertEquals(ImportPromptButton.IMPORT, importPromptButtons(ImportPromptKind.LEGACY_SAME_ACCOUNT).first())
    }

    // endregion

    private fun source(path: String): String {
        val root = listOf("src/main/java", "app/src/main/java")
            .map { File(File(requireNotNull(System.getProperty("user.dir"))), it) }
            .first { it.isDirectory }
        return File(root, "com/ScienceFiction/DronePassAndroid/$path").readText()
    }

    /** [block] 동안 관문이 받아들여 내보낸 거절을 모은다. */
    private suspend fun CoroutineScope.denialsDuring(session: AccountSession, block: suspend () -> Unit): List<PermissionDenial> {
        val denials = mutableListOf<PermissionDenial>()
        val collector = launch(start = CoroutineStart.UNDISPATCHED) { session.permissionDenied.collect { denials += it } }
        block()
        yield()
        collector.cancel()
        return denials
    }

    private fun assertOrder(text: String, tokens: List<String>) {
        var previous = -1
        tokens.forEach { token ->
            val index = text.indexOf(token, previous + 1)
            assertTrue("$token should appear after index $previous", index > previous)
            previous = index
        }
    }
}
