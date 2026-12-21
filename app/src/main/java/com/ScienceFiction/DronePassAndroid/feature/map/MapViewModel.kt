package com.ScienceFiction.DronePassAndroid.feature.map

import com.ScienceFiction.DronePassAndroid.feature.timemachine.TimeMachineClock
import com.ScienceFiction.DronePassAndroid.feature.timemachine.TimeMachineSelection
import com.ScienceFiction.DronePassAndroid.feature.timemachine.timeMachineJudgmentTime
import com.ScienceFiction.DronePassAndroid.core.util.launchCatchingStorageErrors
import com.ScienceFiction.DronePassAndroid.core.location.LocationConsentRepository
import com.ScienceFiction.DronePassAndroid.core.location.LocationPurpose
import com.ScienceFiction.DronePassAndroid.core.location.LocationRecipient
import com.ScienceFiction.DronePassAndroid.core.location.LocationUsage
import com.ScienceFiction.DronePassAndroid.core.location.LocationUsagePurpose
import com.ScienceFiction.DronePassAndroid.core.location.DeviceLocationReader
import com.ScienceFiction.DronePassAndroid.core.location.DeviceLocationResult
import com.ScienceFiction.DronePassAndroid.core.location.LocationButtonPolicy
import com.ScienceFiction.DronePassAndroid.core.location.LocationButtonVisibility
import com.ScienceFiction.DronePassAndroid.core.location.MapCenterOrigin
import com.ScienceFiction.DronePassAndroid.core.location.MapCenterStore
import com.ScienceFiction.DronePassAndroid.core.location.MapFallbackCenter
import android.content.Context
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ScienceFiction.DronePassAndroid.core.data.local.PublicContactInfo
import com.ScienceFiction.DronePassAndroid.core.data.local.VWorldContactManager
import com.ScienceFiction.DronePassAndroid.core.data.remote.NaverGeocodingApi
import com.ScienceFiction.DronePassAndroid.core.data.remote.vworld.DroneZoneFeature
import com.ScienceFiction.DronePassAndroid.core.data.remote.vworld.FlightZoneLayer
import com.ScienceFiction.DronePassAndroid.core.data.remote.vworld.VWorldServiceException
import com.ScienceFiction.DronePassAndroid.core.data.repository.DroneRepository
import com.ScienceFiction.DronePassAndroid.core.data.repository.TagFilterState
import com.ScienceFiction.DronePassAndroid.core.data.repository.TagRepository
import com.ScienceFiction.DronePassAndroid.domain.model.TagModel
import com.ScienceFiction.DronePassAndroid.core.data.repository.GeocodingRepository
import com.ScienceFiction.DronePassAndroid.core.data.repository.ShapeRepository
import com.ScienceFiction.DronePassAndroid.core.data.repository.VWorldRepository
import com.ScienceFiction.DronePassAndroid.core.util.AnalyticsLogger
import com.ScienceFiction.DronePassAndroid.core.util.FlightZoneCalculator
import com.ScienceFiction.DronePassAndroid.domain.model.Coordinate
import com.ScienceFiction.DronePassAndroid.domain.model.DroneModel
import com.ScienceFiction.DronePassAndroid.domain.model.ShapeModel
import com.ScienceFiction.DronePassAndroid.domain.model.ShapeType
import com.ScienceFiction.DronePassAndroid.feature.drone.DroneSelectionState
import com.ScienceFiction.DronePassAndroid.feature.drone.filterShapesForSelectedDrones
import com.ScienceFiction.DronePassAndroid.feature.drone.selectedDronesForIosDropdown
import com.ScienceFiction.DronePassAndroid.feature.settings.SettingsPreferenceKeys
import com.ScienceFiction.DronePassAndroid.feature.settings.defaultKoreaFeaturesEnabled
import com.ScienceFiction.DronePassAndroid.feature.settings.resolveCurrentAppLanguage
import com.ScienceFiction.DronePassAndroid.feature.settings.resolveKoreaFeaturesEnabled
import com.ScienceFiction.DronePassAndroid.feature.settings.storedHideExpiredShapes
import com.ScienceFiction.DronePassAndroid.feature.settings.storedHideNotStartedShapes
import com.ScienceFiction.DronePassAndroid.feature.settings.storedKeepScreenAwake
import com.ScienceFiction.DronePassAndroid.feature.settings.storedKoreaFeaturesEnabled
import com.ScienceFiction.DronePassAndroid.feature.shape.ShapeEditDefaults
import com.ScienceFiction.DronePassAndroid.feature.shape.resolveSelectedShapeSnapshot
import com.ScienceFiction.DronePassAndroid.feature.shape.resolveShapeEditConflict
import com.ScienceFiction.DronePassAndroid.feature.shape.shapeEditSaveFailureMessage
import com.ScienceFiction.DronePassAndroid.feature.shape.storedShapeEditDefaults
import com.ScienceFiction.DronePassAndroid.feature.shape.writeShapeEditDateOnlyMode
import com.ScienceFiction.DronePassAndroid.feature.shape.writeShapeEditDefaults
import com.ScienceFiction.DronePassAndroid.R
import com.ScienceFiction.DronePassAndroid.subscription.QuotaAction
import com.ScienceFiction.DronePassAndroid.subscription.SubscriptionManager
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

internal const val ShapeFocusDefaultRadiusMeters = 100.0
internal const val CameraEventReplay = 0
internal const val MapHighlightClearEventReplay = 0

internal data class MapViewportBounds(
    val southWestLatitude: Double,
    val southWestLongitude: Double,
    val northEastLatitude: Double,
    val northEastLongitude: Double,
)

internal fun calculateShapeFocusZoomLevel(radius: Double): Double {
    val minRadius = 100.0
    val maxRadius = 3000.0
    val minZoom = 11.0
    val maxZoom = 14.0
    if (radius <= minRadius) return maxZoom
    if (radius >= maxRadius) return minZoom
    return maxZoom - ((radius - minRadius) * (maxZoom - minZoom) / (maxRadius - minRadius))
}

internal fun calculateShapeFocusCoordinate(shape: ShapeModel): Coordinate {
    return shape.baseCoordinate
}

internal fun calculateShapeFocusRadiusMeters(shape: ShapeModel): Double {
    return shape.radius ?: ShapeFocusDefaultRadiusMeters
}

/** POI 라벨 탭은 소비하지 않고 지도 탭으로 넘긴다(그 자리의 도형·구역을 판정, iOS 7d8fa898과 같음) */
internal fun shouldConsumeNaverMapSymbolTap(): Boolean = false

internal fun shouldSkipShapeFocusMove(
    currentSelectedShape: ShapeModel?,
    targetShape: ShapeModel,
): Boolean {
    return currentSelectedShape?.baseCoordinate == targetShape.baseCoordinate
}

internal fun resolveShapeFocusCameraEvent(
    currentSelectedShape: ShapeModel?,
    targetShape: ShapeModel,
    skipIfAlreadyFocused: Boolean,
): CameraEvent.MoveToShape? {
    if (
        skipIfAlreadyFocused &&
        shouldSkipShapeFocusMove(currentSelectedShape, targetShape)
    ) {
        return null
    }

    val focusCoordinate = calculateShapeFocusCoordinate(targetShape)
    return CameraEvent.MoveToShape(
        coordinate = focusCoordinate,
        zoom = calculateShapeFocusZoomLevel(calculateShapeFocusRadiusMeters(targetShape)),
        highlightShapeId = targetShape.id,
    )
}

internal data class ShapeOverlayTapAction(
    val shapeId: String,
    val showShapeDetail: Boolean,
    val requestSavedListFocus: Boolean,
)

internal fun resolveShapeOverlayTapAction(
    tappedShape: ShapeModel?,
): ShapeOverlayTapAction? {
    val shape = tappedShape ?: return null
    return ShapeOverlayTapAction(
        shapeId = shape.id,
        showShapeDetail = false,
        requestSavedListFocus = true,
    )
}

internal data class MapAccountSessionEndCleanup(
    val clearSelection: Boolean,
    val emitHighlightClearEvent: Boolean,
    val clearLocalShapeOverlays: Boolean,
)

internal fun resolveMapAccountSessionEndCleanup(): MapAccountSessionEndCleanup {
    return MapAccountSessionEndCleanup(
        clearSelection = true,
        emitHighlightClearEvent = true,
        clearLocalShapeOverlays = false,
    )
}

internal fun shouldConsumeMissingMapShapeRequest(activeShapes: List<ShapeModel>): Boolean =
    activeShapes.isNotEmpty()

internal fun resolvePendingMapShapeRequestTarget(
    shapeId: String,
    visibleShapes: List<ShapeModel>,
): ShapeModel? {
    return visibleShapes.firstOrNull { it.id == shapeId }
}

enum class NewShapeConfirmDialogType {
    CONFIRM,
    GEOCODING_FAILED,
}

data class PendingNewShapeRequest(
    val coordinate: Coordinate,
    val address: String?,
    val dialogType: NewShapeConfirmDialogType,
)

internal fun pendingNewShapeRequestForReverseGeocodeResult(
    coordinate: Coordinate,
    address: String?,
): PendingNewShapeRequest {
    return PendingNewShapeRequest(
        coordinate = coordinate,
        address = address,
        dialogType = if (address == null) {
            NewShapeConfirmDialogType.GEOCODING_FAILED
        } else {
            NewShapeConfirmDialogType.CONFIRM
        },
    )
}

internal fun resolvePendingNewShapeAddress(
    request: PendingNewShapeRequest,
    addressNotFoundFallback: String,
): String = request.address ?: addressNotFoundFallback

/**
 * 지도 도형 길게 누르기(D-83 (2)). 메뉴를 띄웠거나 메뉴에서 '삭제'를 골라 확인 창을 띄운 상태다.
 * 상태가 있는 동안 [shapeId] 도형을 지도에서 강조한다.
 */
sealed interface ShapeLongPressState {
    val shapeId: String

    /** 메뉴. [anchorX]·[anchorY]는 지도 화면 안에서 누른 자리(px)이고 메뉴를 그 자리에 붙인다 */
    data class Menu(
        override val shapeId: String,
        val coordinate: Coordinate,
        val anchorX: Float,
        val anchorY: Float,
    ) : ShapeLongPressState

    /** '삭제'를 골라 띄운 확인 창 */
    data class ConfirmDelete(override val shapeId: String) : ShapeLongPressState
}

/**
 * 길게 누르기 메뉴·삭제 확인을 닫을 때 돌려 둘 지도 강조. 누르기 전 강조로 돌리되, 그 도형을 지웠으면 비운다.
 */
internal fun resolveHighlightAfterShapeLongPress(
    highlightBeforeLongPress: String?,
    deletedShapeId: String? = null,
): String? = highlightBeforeLongPress?.takeIf { it != deletedShapeId }

/** 길게 누르기 '수정'으로 연 편집이 끝나면 돌려 둘 선택과 강조 */
internal data class ShapeLongPressEditRestore(
    val selectedShapeId: String?,
    val highlightedShapeId: String?,
)

/** 돌려 둘 도형이 아직 있으면 그 id, 그 사이 지워졌으면 null */
internal fun restoredShapeIdIfActive(shapeId: String?, activeShapeIds: Set<String>): String? =
    shapeId?.takeIf { it in activeShapeIds }

/**
 * 주소 조회 뒤 확인 창 없이 편집 화면을 열지. 메뉴의 '여기에 새 도형'은 이미 고른 것이라 확인을 한 번 더 묻지 않는다.
 * 주소를 못 찾았으면 지금처럼 안내 창을 띄운다(iOS 같음).
 */
internal fun shouldOpenNewShapeEditorWithoutConfirm(
    request: PendingNewShapeRequest,
    skipConfirm: Boolean,
): Boolean = skipConfirm && request.dialogType == NewShapeConfirmDialogType.CONFIRM

internal fun filterShapesByMapVisibilitySettings(
    shapes: List<ShapeModel>,
    hideExpired: Boolean,
    hideNotStarted: Boolean,
    now: Long = System.currentTimeMillis(),
): List<ShapeModel> {
    val notStartedFilteredShapes = if (hideNotStarted) {
        shapes.filter { !isMapShapeNotStarted(it.flightStartDate, now) }
    } else {
        shapes
    }

    return if (hideExpired) {
        notStartedFilteredShapes.filter { !isMapShapeExpired(it.flightEndDate, now) }
    } else {
        notStartedFilteredShapes
    }
}

internal fun isMapShapeExpired(
    flightEndDateMillis: Long?,
    now: Long = System.currentTimeMillis(),
): Boolean {
    return flightEndDateMillis?.let { it <= now } ?: false
}

internal fun isMapShapeNotStarted(
    flightStartDateMillis: Long,
    now: Long = System.currentTimeMillis(),
): Boolean {
    return flightStartDateMillis > now
}

internal fun <T> filterFlightZoneCacheForVisibleLayers(
    current: Map<FlightZoneLayer, T>,
    visibleLayers: Set<FlightZoneLayer>,
): Map<FlightZoneLayer, T> {
    if (visibleLayers.isEmpty()) return emptyMap()
    return current.filterKeys { it in visibleLayers }
}

internal fun resolveInitialVisibleFlightZoneLayers(
    koreaFeaturesEnabled: Boolean,
    storedLayerIds: Set<String>?,
): Set<FlightZoneLayer> {
    if (!koreaFeaturesEnabled || storedLayerIds.isNullOrEmpty()) return emptySet()
    return storedLayerIds.mapNotNull { storedId ->
        FlightZoneLayer.entries.firstOrNull { layer ->
            layer.typeName == storedId || layer.name == storedId
        }
    }.toSet()
}

internal fun resolveRequestedFlightZoneLayers(
    koreaFeaturesEnabled: Boolean,
    requestedLayers: Set<FlightZoneLayer>,
): Set<FlightZoneLayer> {
    return if (koreaFeaturesEnabled) requestedLayers else emptySet()
}

internal fun shouldApplyFlightZoneLayerResult(
    layer: FlightZoneLayer,
    currentVisibleLayers: Set<FlightZoneLayer>,
): Boolean = layer in currentVisibleLayers

internal enum class ShapeEditPostSaveAction {
    CLOSE,
    FOCUS_SAVED_LIST,
    RETURN_TO_DETAIL,
}

internal fun resolveShapeEditPostSaveAction(
    isDuplicate: Boolean,
    focusAfterSave: Boolean,
    returnToDetailAfterEditSave: Boolean,
): ShapeEditPostSaveAction {
    return when {
        focusAfterSave -> ShapeEditPostSaveAction.FOCUS_SAVED_LIST
        !isDuplicate && returnToDetailAfterEditSave -> ShapeEditPostSaveAction.RETURN_TO_DETAIL
        else -> ShapeEditPostSaveAction.CLOSE
    }
}

internal fun shouldSelectShapeImmediatelyAfterSave(action: ShapeEditPostSaveAction): Boolean {
    return action == ShapeEditPostSaveAction.RETURN_TO_DETAIL
}

internal fun shouldReturnToShapeDetailAfterEditDismiss(
    selectedShapeId: String?,
    returnToDetailAfterEditDismiss: Boolean,
): Boolean {
    return selectedShapeId != null && returnToDetailAfterEditDismiss
}

@HiltViewModel
class MapViewModel @Inject constructor(
    private val shapeRepository: ShapeRepository,
    private val vWorldRepository: VWorldRepository,
    private val vWorldContactManager: VWorldContactManager,
    private val droneRepository: DroneRepository,
    private val tagRepository: TagRepository,
    private val geocodingRepository: GeocodingRepository,
    val naverGeocodingApi: NaverGeocodingApi,
    private val dataStore: DataStore<Preferences>,
    private val droneSelectionState: DroneSelectionState,
    private val analyticsLogger: AnalyticsLogger,
    private val subscriptionManager: SubscriptionManager,
    private val locationConsentRepository: LocationConsentRepository,
    private val mapCenterStore: MapCenterStore,
    private val timeMachineClock: TimeMachineClock,
    private val deviceLocationReader: DeviceLocationReader,
    private val locationButtonPolicy: LocationButtonPolicy,
    @ApplicationContext private val appContext: Context,
) : ViewModel() {
    /** 타임머신 선택(D-85). 미래 시각이면 지도 만료 회색·만료 숨김을 그 시각으로 판정한다. */
    val timeMachineSelection: StateFlow<TimeMachineSelection?> = timeMachineClock.selection

    private var hasCheckedLegacyShapeMigration = false
    private var returnToShapeDetailAfterEditSave = false
    private var returnToShapeDetailAfterEditDismiss = false
    private var pendingNewShapeRequestGeneration = 0L

    init {
        // 공공기관 연락처 사전로딩 (5일 캐시, 실패해도 무시 — 오프라인 fallback 내장).
        // 사전협의/국립공원 상세 시트에서 기관명으로 lookup 한다.
        viewModelScope.launchCatchingStorageErrors { vWorldContactManager.ensureLoaded() }
        viewModelScope.launchCatchingStorageErrors { ensureDefaultDroneIfNeeded() }
        // 한국 특화 기능 변경 시 레이어 해제는 koreaFeaturesEnabled 선언 후의
        // 두 번째 init 블록에서 처리한다 (참조 순서 NPE 방지).
    }

    private suspend fun ensureDefaultDroneIfNeeded() {
        try {
            droneRepository.ensureDefaultDroneIfNeeded(deferWhenLoggedIn = true)
        } catch (e: Exception) {
            Log.w(TAG, "기본 드론 자동 생성 실패", e)
        }
    }

    /**
     * 공공기관 연락처. VWorldZoneDetailSheet 의 `findContact(zoneName)` 에 사용.
     */
    val vWorldContacts: StateFlow<Map<String, PublicContactInfo>> = vWorldContactManager.contacts

    /**
     * 지도에 표시할 활성(삭제되지 않은) 도형 목록
     */
    val activeShapes: StateFlow<List<ShapeModel>> = shapeRepository.getActiveShapes()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /**
     * 선택된 도형 ID (하이라이트 표시용)
     */
    private val _selectedShapeId = MutableStateFlow<String?>(null)
    val selectedShapeId: StateFlow<String?> = _selectedShapeId.asStateFlow()

    /**
     * 지도 하이라이트 도형 ID(iOS MapViewModel.highlightedShapeID). 선택([selectedShapeId])과 함께 정해지지만,
     * 빈 곳 탭은 이것만 푼다. 저장 목록 선택 표시와 열린 시트는 그대로 둔다(11/7 대표).
     */
    private val _highlightedShapeId = MutableStateFlow<String?>(null)
    val highlightedShapeId: StateFlow<String?> = _highlightedShapeId.asStateFlow()

    /** 선택과 지도 하이라이트를 함께 정한다(목록에서 고르거나 지도에서 탭할 때 등) */
    private fun setSelectedShape(shapeId: String?) {
        _selectedShapeId.value = shapeId
        _highlightedShapeId.value = shapeId
    }

    /** 빈 곳 탭(판정 none): 지도 하이라이트만 푼다 */
    fun clearMapTapHighlight() {
        _highlightedShapeId.value = null
    }

    /**
     * 도형 상세 시트 표시 여부
     */
    private val _showShapeDetail = MutableStateFlow(false)
    val showShapeDetail: StateFlow<Boolean> = _showShapeDetail.asStateFlow()

    /**
     * 도형 편집 시트 표시 여부
     */
    private val _showShapeEdit = MutableStateFlow(false)
    val showShapeEdit: StateFlow<Boolean> = _showShapeEdit.asStateFlow()

    /**
     * 복제 모드 플래그 — ShapeDetailSheet 의 "복제" 메뉴 → ShapeEditScreen 진입 시 true.
     * ShapeEditScreen 은 iOS처럼 원본 입력값을 유지하되 신규 UUID + 신규 createdAt 로 저장한다.
     * 저장/취소 후 자동 리셋 (false).
     */
    private val _isDuplicateMode = MutableStateFlow(false)
    val isDuplicateMode: StateFlow<Boolean> = _isDuplicateMode.asStateFlow()

    /**
     * 새 도형 생성 좌표 (FAB 클릭 시 지도 중심 좌표)
     */
    private val _newShapeCoordinate = MutableStateFlow<Coordinate?>(null)
    val newShapeCoordinate: StateFlow<Coordinate?> = _newShapeCoordinate.asStateFlow()

    /**
     * 활성(삭제되지 않은) 드론 목록
     */
    val activeDrones: StateFlow<List<DroneModel>> = droneRepository.getActiveDrones()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    init {
        viewModelScope.launchCatchingStorageErrors {
            activeDrones.collect { drones ->
                droneSelectionState.syncActiveDrones(drones)
                migrateLegacyShapesIfNeeded(drones)
            }
        }
    }

    private suspend fun migrateLegacyShapesIfNeeded(drones: List<DroneModel>) {
        if (hasCheckedLegacyShapeMigration) return
        val firstDrone = drones.firstOrNull() ?: return

        hasCheckedLegacyShapeMigration = true
        try {
            shapeRepository.migrateLegacyShapesToDrone(firstDrone)
        } catch (e: Exception) {
            Log.w(TAG, "레거시 도형 드론 연결 실패", e)
        }
        // 도형 색 = 연결된 드론 색(계약). 이전 버전에서 드론 색만 바뀌어 어긋난 도형을 앱 시작 때 한 번 맞춘다.
        // 비로그인이면 기기에만 쓰고, 관문이 열려 있으면 바로 올린다.
        try {
            shapeRepository.syncShapeColorsWithDrones(drones)
        } catch (e: Exception) {
            Log.w(TAG, "도형 색 맞춤 실패", e)
        }
    }

    /**
     * droneId → droneName Map. ShapeDetailSheet 의 O(1) 조회용.
     *
     * SharingStarted.Eagerly + droneRepository 직접 구독: MapScreen 은 이 StateFlow 를
     * 화면에서 collectAsStateWithLifecycle 로 구독하지 않고 [getDroneName] 으로 `.value` 만
     * 즉시 읽기 때문에, activeDrones(WhileSubscribed) 를 거치면 collector 부재로 빈 맵이 반환되어
     * ShapeDetailSheet 에서 항상 "연결된 드론 없음"이 표시된다. ViewModel 생성 즉시 활성화한다.
     */
    val droneNameById: StateFlow<Map<String, String>> = droneRepository.getActiveDrones()
        .map { drones -> drones.associate { it.id to it.name } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /**
     * droneId → DroneModel Map. ShapeDetailSheet 가 색상 원 + 이름 + 삭제됨/미할당 상태 분기에 사용.
     * iOS `connectedDrone` 정합.
     */
    val droneById: StateFlow<Map<String, DroneModel>> = droneRepository.getActiveDrones()
        .map { drones -> drones.associateBy { it.id } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /**
     * 드론 ID 로 이름 조회. droneId 가 null 이거나 매칭이 없으면 null 반환.
     * 호출자(예: MapScreenLayers 의 ShapeDetailSheet) 가 null 일 때 fallback 텍스트 표시.
     */
    fun getDroneName(droneId: String?): String? {
        if (droneId == null) return null
        return droneNameById.value[droneId]
    }

    /**
     * 드론 ID 로 DroneModel 조회. ShapeDetailSheet 의 드론 3상태(정상/삭제됨/미할당) 분기에 사용.
     * iOS `connectedDrone` 정합 — droneId != null 이지만 결과가 null 이면 "삭제된 드론" 상태.
     */
    fun getDroneById(droneId: String?): DroneModel? {
        if (droneId == null) return null
        return droneById.value[droneId]
    }

    /**
     * 지도에서 선택된 드론 ID Set (드론 선택 드롭다운용)
     */
    val selectedDroneIds: StateFlow<Set<String>> = droneSelectionState.selectedDroneIds

    /** 태그 필터(저장 목록과 공용)와 활성 태그. 드론 드롭다운 아래 태그 구역에 쓴다 */
    val tagFilterState: StateFlow<TagFilterState> = tagRepository.filterState
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), TagFilterState())

    /** 삭제 표시 포함 태그 (상세 화면의 태그 행) */
    val allTags: StateFlow<List<TagModel>> = tagRepository.getAllTags()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun toggleTagFilterKey(key: String) {
        viewModelScope.launchCatchingStorageErrors { tagRepository.toggleFilterKey(key) }
    }

    /**
     * 강조 표시된 드론 ID Set (선택된 드론 칩 탭 시)
     */
    val highlightedDroneIds: StateFlow<Set<String>> = droneSelectionState.highlightedDroneIds

    /**
     * 선택된 드론 목록 (activeDrones + selectedDroneIds 조합)
     */
    val selectedDrones: StateFlow<List<DroneModel>> = combine(
        activeDrones,
        selectedDroneIds
    ) { drones, selectedIds ->
        selectedDronesForIosDropdown(drones, selectedIds)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /**
     * 새 도형 생성 기본 드론 후보.
     * iOS `DroneManager.selectedDroneId` 정합: 지도 필터 체크박스 선택과 독립된 단일
     * 선택 드론을 우선 사용하고, 유효하지 않으면 첫 활성 드론으로 fallback 한다.
     */
    val primarySelectedDroneId: StateFlow<String?> = combine(
        activeDrones,
        droneSelectionState.selectedDroneId,
    ) { drones, selectedDroneId ->
        selectedDroneId?.takeIf { id -> drones.any { it.id == id } }
            ?: drones.firstOrNull()?.id
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    /**
     * 드론 선택/해제 토글
     */
    fun toggleDroneSelection(droneId: String) {
        droneSelectionState.toggleDroneSelectionFromMainDropdown(droneId)
    }

    /**
     * 드론 강조 토글 (선택된 드론 칩 탭 시)
     */
    fun toggleDroneHighlight(droneId: String) {
        droneSelectionState.toggleDroneHighlight(droneId)
    }

    /**
     * 역지오코딩으로 변환된 주소 (새 도형 생성 시 사용)
     */
    private val _reverseGeocodedAddress = MutableStateFlow<String?>(null)
    val reverseGeocodedAddress: StateFlow<String?> = _reverseGeocodedAddress.asStateFlow()

    private val _pendingNewShapeRequest = MutableStateFlow<PendingNewShapeRequest?>(null)
    val pendingNewShapeRequest: StateFlow<PendingNewShapeRequest?> =
        _pendingNewShapeRequest.asStateFlow()

    /** 도형 길게 누르기 메뉴·삭제 확인(D-83 (2)) */
    private val _shapeLongPressState = MutableStateFlow<ShapeLongPressState?>(null)
    val shapeLongPressState: StateFlow<ShapeLongPressState?> = _shapeLongPressState.asStateFlow()

    /** 길게 누르기 전 지도 강조. 메뉴를 그냥 닫으면 이것으로 돌린다 */
    private var highlightBeforeShapeLongPress: String? = null

    /** 길게 누르기 '수정'으로 연 편집이 끝나면 돌려 둘 선택·강조. 다른 경로로 편집을 열면 비운다 */
    private var selectionBeforeShapeLongPressEdit: ShapeLongPressEditRestore? = null

    /**
     * 카메라 이동 이벤트 (SharedFlow로 1회성 이벤트 처리).
     *
     * iOS NotificationCenter 의 MoveToShapeNotification 처럼 과거 이벤트를 재생하지 않는다.
     * 지도 준비 전 포커스 요청은 MapScreen 의 pending shape id 경로에서 mapReady 이후 처리한다.
     */
    private val _cameraEvent = MutableSharedFlow<CameraEvent>(replay = CameraEventReplay)
    val cameraEvent: SharedFlow<CameraEvent> = _cameraEvent.asSharedFlow()

    private val _clearMapHighlightEvent = MutableSharedFlow<Unit>(
        replay = MapHighlightClearEventReplay,
        extraBufferCapacity = 1,
    )
    val clearMapHighlightEvent: SharedFlow<Unit> = _clearMapHighlightEvent.asSharedFlow()

    private val _savedShapeFocusEvent = MutableSharedFlow<String>()
    val savedShapeFocusEvent: SharedFlow<String> = _savedShapeFocusEvent.asSharedFlow()

    /**
     * 선택된 도형 정보
     * selectedShapeId와 activeShapes를 combine하여 파생
     */
    val selectedShape: StateFlow<ShapeModel?> = combine(
        _selectedShapeId,
        activeShapes
    ) { shapeId, shapes ->
        resolveSelectedShapeSnapshot(shapeId, shapes)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    /** 편집 중인 도형이 다른 기기에서 삭제돼 편집 시트를 닫았다. 화면이 안내한다. */
    private val _shapeEditTargetDeleted = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val shapeEditTargetDeleted: SharedFlow<Unit> = _shapeEditTargetDeleted.asSharedFlow()

    init {
        // 기존 도형 편집·복제 중 원본이 다른 기기에서 삭제되면 시트가 빈 "새 도형" 폼으로 바뀌고,
        // 그대로 저장하면 새 도형이 생겼다. 시트를 닫고 알린다.
        viewModelScope.launchCatchingStorageErrors {
            combine(_showShapeEdit, _newShapeCoordinate, _selectedShapeId, activeShapes) { showEdit, newCoordinate, shapeId, shapes ->
                shapeId.takeIf { showEdit && newCoordinate == null && it != null && shapes.none { shape -> shape.id == it } }
            }.distinctUntilChanged().collect { missingId ->
                if (missingId == null) return@collect
                // 첫 DB 방출 전(빈 목록)에는 오탐이므로 저장소에서 다시 확인한다.
                val stored = shapeRepository.getShapeById(missingId)
                if (stored != null && stored.deletedAt == null) return@collect
                if (!_showShapeEdit.value || _selectedShapeId.value != missingId) return@collect
                returnToShapeDetailAfterEditDismiss = false
                dismissShapeEdit()
                _showShapeDetail.value = false
                setSelectedShape(null)
                _shapeEditTargetDeleted.tryEmit(Unit)
            }
        }
    }

    /**
     * 도형 선택 (오버레이 터치 시 호출)
     */
    fun onShapeSelected(shapeId: String) {
        setSelectedShape(shapeId)
        _showShapeDetail.value = true
    }

    /**
     * 지도 오버레이 탭 시 호출한다.
     * iOS ShapeOverlayTapped 흐름처럼 상세 시트를 바로 열지 않고 저장 목록을 열어 해당 행으로 포커스한다.
     */
    fun onShapeOverlayTapped(shapeId: String) {
        val shape = activeShapes.value.firstOrNull { it.id == shapeId }
        val action = resolveShapeOverlayTapAction(shape) ?: return

        setSelectedShape(action.shapeId)
        _showShapeDetail.value = action.showShapeDetail
        if (action.requestSavedListFocus) {
            viewModelScope.launchCatchingStorageErrors {
                _savedShapeFocusEvent.emit(action.shapeId)
            }
        }
    }

    /**
     * 저장 목록 탭에서 도형을 고를 때 사용한다.
     * iOS SavedTableListView.handleShapeTap 처럼 상세 시트는 열지 않고 지도 하이라이트만 갱신한다.
     */
    fun selectShapeForMapFocus(shapeId: String) {
        setSelectedShape(shapeId)
        _showShapeDetail.value = false
    }

    /**
     * 도형 선택 해제
     */
    fun clearSelection() {
        setSelectedShape(null)
        _showShapeDetail.value = false
    }

    /**
     * iOS `ClearMapOverlays` 알림 정합.
     * 로그아웃/탈퇴 시 로컬 도형은 보존하고 지도 하이라이트/상세 선택만 정리한다.
     */
    fun clearMapHighlightForAccountSessionEnd() {
        val cleanup = resolveMapAccountSessionEndCleanup()
        if (cleanup.clearSelection) {
            clearSelection()
        }
        if (cleanup.emitHighlightClearEvent) {
            _clearMapHighlightEvent.tryEmit(Unit)
        }
    }

    /**
     * 새 도형 생성 요청 (FAB 클릭 시 호출).
     * iOS plusButtonView 와 동일하게 지도 중심 좌표만 넘기고 주소는 비워둔다.
     */
    fun onCreateShapeRequested(coordinate: Coordinate) {
        viewModelScope.launchCatchingStorageErrors {
            if (!subscriptionManager.allow(QuotaAction.CREATE_SHAPE, "shape_create")) return@launchCatchingStorageErrors
            openNewShapeAtCoordinate(coordinate)
        }
    }

    private fun openNewShapeAtCoordinate(coordinate: Coordinate) {
        resetShapeSelectionForNewShapeEdit()
        pendingNewShapeRequestGeneration++
        _pendingNewShapeRequest.value = null
        _newShapeCoordinate.value = coordinate
        _reverseGeocodedAddress.value = null
        _showShapeEdit.value = true
    }

    /**
     * 지도 롱프레스로 새 도형 생성 요청.
     * iOS MainView.handleLongPress 처럼 역지오코딩 후 확인창을 거쳐 편집 시트를 연다.
     */
    fun onCreateShapeAtCoordinate(coordinate: Coordinate) {
        viewModelScope.launchCatchingStorageErrors {
            if (!subscriptionManager.allow(QuotaAction.CREATE_SHAPE, "shape_create")) return@launchCatchingStorageErrors
            prepareNewShapeAtCoordinate(coordinate)
        }
    }

    /**
     * @param skipConfirm 주소를 찾으면 확인 창 없이 편집 화면을 연다(길게 누르기 메뉴의 '여기에 새 도형').
     */
    private fun prepareNewShapeAtCoordinate(coordinate: Coordinate, skipConfirm: Boolean = false) {
        resetShapeSelectionForNewShapeEdit()
        val requestGeneration = ++pendingNewShapeRequestGeneration
        _pendingNewShapeRequest.value = null
        _newShapeCoordinate.value = coordinate
        _reverseGeocodedAddress.value = null
        _showShapeEdit.value = false
        prepareLongPressNewShapeRequest(coordinate, requestGeneration, skipConfirm)
    }

    private fun prepareLongPressNewShapeRequest(
        coordinate: Coordinate,
        requestGeneration: Long,
        skipConfirm: Boolean,
    ) {
        viewModelScope.launchCatchingStorageErrors {
            val result = geocodingRepository.reverseGeocode(
                latitude = coordinate.latitude,
                longitude = coordinate.longitude
            )
            val address = result.getOrElse { error ->
                Log.e(TAG, "역지오코딩 실패: ${error.message}", error)
                null
            }
            if (requestGeneration != pendingNewShapeRequestGeneration) return@launchCatchingStorageErrors
            val request = pendingNewShapeRequestForReverseGeocodeResult(
                coordinate = coordinate,
                address = address,
            )
            if (shouldOpenNewShapeEditorWithoutConfirm(request, skipConfirm)) {
                openPendingNewShapeEditor(request, address = request.address.orEmpty())
            } else {
                _pendingNewShapeRequest.value = request
            }
        }
    }

    fun confirmPendingNewShapeRequest(addressNotFoundFallback: String) {
        val request = _pendingNewShapeRequest.value ?: return
        openPendingNewShapeEditor(
            request = request,
            address = resolvePendingNewShapeAddress(
                request = request,
                addressNotFoundFallback = addressNotFoundFallback,
            ),
        )
    }

    private fun openPendingNewShapeEditor(request: PendingNewShapeRequest, address: String) {
        resetShapeSelectionForNewShapeEdit()
        pendingNewShapeRequestGeneration++
        _newShapeCoordinate.value = request.coordinate
        _reverseGeocodedAddress.value = address
        _pendingNewShapeRequest.value = null
        _showShapeEdit.value = true
    }

    private fun resetShapeSelectionForNewShapeEdit() {
        selectionBeforeShapeLongPressEdit = null
        setSelectedShape(null)
        _showShapeDetail.value = false
        _isDuplicateMode.value = false
        returnToShapeDetailAfterEditSave = false
        returnToShapeDetailAfterEditDismiss = false
    }

    fun cancelPendingNewShapeRequest() {
        pendingNewShapeRequestGeneration++
        _pendingNewShapeRequest.value = null
        _newShapeCoordinate.value = null
        _reverseGeocodedAddress.value = null
        _showShapeEdit.value = false
    }

    // ──────────────────────────────────────────────
    // 지도 도형 길게 누르기 메뉴(D-83 (2)): 수정·삭제·여기에 새 도형
    // ──────────────────────────────────────────────

    /**
     * 내 도형 위를 길게 눌렀다([com.ScienceFiction.DronePassAndroid.feature.map.tap.MapLongPressResolver]가 고른 도형).
     * 고른 도형을 강조하고 메뉴를 띄운다. 띄웠으면 true(화면이 진동을 준다).
     * 그 사이 도형이 지워져 찾지 못하면 빈 곳처럼 새 도형 흐름으로 간다(iOS 같음).
     */
    fun onShapeLongPressed(shapeId: String, coordinate: Coordinate, anchorX: Float, anchorY: Float): Boolean {
        if (_shapeLongPressState.value != null) return false
        if (activeShapes.value.none { it.id == shapeId }) {
            onCreateShapeAtCoordinate(coordinate)
            return false
        }
        highlightBeforeShapeLongPress = _highlightedShapeId.value
        _highlightedShapeId.value = shapeId
        _shapeLongPressState.value = ShapeLongPressState.Menu(shapeId, coordinate, anchorX, anchorY)
        return true
    }

    /** 메뉴나 삭제 확인을 그냥 닫는다: 강조를 누르기 전으로 돌린다 */
    fun dismissShapeLongPress() {
        if (_shapeLongPressState.value == null) return
        endShapeLongPress(restoreHighlight = true)
    }

    /**
     * '수정': 기존 편집 화면을 연다. Android 편집 화면은 선택된 도형을 편집하므로 선택을 바꾸지만,
     * 편집이 끝나면(저장·취소) 선택과 강조를 누르기 전으로 돌린다(iOS: 메뉴를 닫으면 강조를 원래대로).
     */
    fun editFromShapeLongPress() {
        val shape = shapeForLongPress() ?: return dismissShapeLongPress()
        val restore = ShapeLongPressEditRestore(
            selectedShapeId = _selectedShapeId.value,
            highlightedShapeId = highlightBeforeShapeLongPress,
        )
        endShapeLongPress(restoreHighlight = false)
        onEditShapeRequested(shape)
        selectionBeforeShapeLongPressEdit = restore
    }

    /** 길게 누르기로 연 편집이 끝났으면 선택과 강조를 누르기 전으로 돌린다(그 사이 지워진 도형은 비운다) */
    private fun restoreSelectionAfterShapeLongPressEdit() {
        val restore = selectionBeforeShapeLongPressEdit ?: return
        selectionBeforeShapeLongPressEdit = null
        val activeIds = activeShapes.value.mapTo(HashSet()) { it.id }
        setSelectedShape(restoredShapeIdIfActive(restore.selectedShapeId, activeIds))
        _highlightedShapeId.value = restoredShapeIdIfActive(restore.highlightedShapeId, activeIds)
    }

    /** '삭제': 확인 창으로 넘긴다. 확인 창이 떠 있는 동안 강조를 유지한다 */
    fun requestDeleteFromShapeLongPress() {
        val state = _shapeLongPressState.value as? ShapeLongPressState.Menu ?: return
        _shapeLongPressState.value = ShapeLongPressState.ConfirmDelete(state.shapeId)
    }

    /** 삭제 확인: 기존 삭제 경로(로컬 삭제, 종료일 알림 취소, 동기화)로 지운다 */
    fun confirmDeleteFromShapeLongPress() {
        val state = _shapeLongPressState.value as? ShapeLongPressState.ConfirmDelete ?: return
        val shape = shapeForLongPress()
        _shapeLongPressState.value = null
        if (_selectedShapeId.value == state.shapeId) {
            setSelectedShape(null)
            _showShapeDetail.value = false
        }
        // 다른 도형이 선택돼 있었으면 그 강조로 돌린다(지운 도형의 강조는 비운다)
        _highlightedShapeId.value = resolveHighlightAfterShapeLongPress(
            highlightBeforeLongPress = highlightBeforeShapeLongPress,
            deletedShapeId = state.shapeId,
        )
        highlightBeforeShapeLongPress = null
        if (shape == null) return
        viewModelScope.launchCatchingStorageErrors { softDeleteShapeAndLog(shape) }
    }

    /** '여기에 새 도형': 무료 한도 → 주소 조회 → 편집 화면(확인 창 없이). 주소를 못 찾으면 지금처럼 안내한다 */
    fun newShapeHereFromShapeLongPress() {
        val state = _shapeLongPressState.value as? ShapeLongPressState.Menu ?: return
        endShapeLongPress(restoreHighlight = true)
        viewModelScope.launchCatchingStorageErrors {
            if (!subscriptionManager.allow(QuotaAction.CREATE_SHAPE, "shape_create")) return@launchCatchingStorageErrors
            prepareNewShapeAtCoordinate(state.coordinate, skipConfirm = true)
        }
    }

    private fun shapeForLongPress(): ShapeModel? {
        val shapeId = _shapeLongPressState.value?.shapeId ?: return null
        return activeShapes.value.firstOrNull { it.id == shapeId }
    }

    private fun endShapeLongPress(restoreHighlight: Boolean) {
        _shapeLongPressState.value = null
        if (restoreHighlight) {
            _highlightedShapeId.value = resolveHighlightAfterShapeLongPress(highlightBeforeShapeLongPress)
        }
        highlightBeforeShapeLongPress = null
    }

    /**
     * 도형 편집 요청
     */
    fun onEditShapeRequested(
        shape: ShapeModel,
        returnToDetailAfterSave: Boolean = false,
    ) {
        selectionBeforeShapeLongPressEdit = null
        setSelectedShape(shape.id)
        _isDuplicateMode.value = false
        returnToShapeDetailAfterEditSave = returnToDetailAfterSave
        returnToShapeDetailAfterEditDismiss = returnToDetailAfterSave
        _showShapeDetail.value = false
        _showShapeEdit.value = true
    }

    /**
     * 도형 복제 요청 — 편집과 동일하지만 isDuplicateMode=true 로 진입.
     * ShapeEditScreen 은 원본 제목/입력값을 유지한 채 신규 UUID 로 저장한다.
     */
    fun onDuplicateRequested(
        shape: ShapeModel,
        returnToDetailAfterDismiss: Boolean = false,
    ) {
        viewModelScope.launchCatchingStorageErrors {
            if (!subscriptionManager.allow(QuotaAction.DUPLICATE_SHAPE, "shape_duplicate")) return@launchCatchingStorageErrors
            openDuplicateShape(shape, returnToDetailAfterDismiss)
        }
    }

    private fun openDuplicateShape(shape: ShapeModel, returnToDetailAfterDismiss: Boolean) {
        selectionBeforeShapeLongPressEdit = null
        setSelectedShape(shape.id)
        _isDuplicateMode.value = true
        returnToShapeDetailAfterEditSave = false
        returnToShapeDetailAfterEditDismiss = returnToDetailAfterDismiss
        _showShapeDetail.value = false
        _showShapeEdit.value = true
    }

    /**
     * 도형 저장 (생성/수정)
     * updatedAt을 현재 시각으로 갱신하여 저장
     */
    fun saveShape(
        shape: ShapeModel,
        isDuplicate: Boolean = false,
        focusAfterSave: Boolean = false,
        originalShapeAtEditStart: ShapeModel? = null,
        onFailure: (String) -> Unit = {},
    ) {
        viewModelScope.launchCatchingStorageErrors {
            try {
                val latestShape = if (!isDuplicate && originalShapeAtEditStart != null) {
                    shapeRepository.getShapeById(originalShapeAtEditStart.id)
                } else {
                    null
                }
                val resolvedShape = resolveShapeEditConflict(
                    editedShape = shape,
                    originalShape = originalShapeAtEditStart,
                    latestShape = latestShape,
                )
                val updatedShape = resolvedShape.copy(updatedAt = System.currentTimeMillis())
                if (isDuplicate || originalShapeAtEditStart == null) {
                    val action = if (isDuplicate) QuotaAction.DUPLICATE_SHAPE else QuotaAction.CREATE_SHAPE
                    val source = if (isDuplicate) "shape_duplicate" else "shape_create"
                    if (!subscriptionManager.withCreationPermit(action, source) { shapeRepository.insertShape(updatedShape) }) return@launchCatchingStorageErrors
                } else {
                    shapeRepository.insertShape(updatedShape)
                }
                val postSaveAction = resolveShapeEditPostSaveAction(
                    isDuplicate = isDuplicate,
                    focusAfterSave = focusAfterSave,
                    returnToDetailAfterEditSave = returnToShapeDetailAfterEditSave,
                )
                when {
                    isDuplicate -> analyticsLogger.logShapeDuplicated()
                    focusAfterSave -> analyticsLogger.logShapeCreated(shape.shapeType.rawValue)
                }
                _showShapeEdit.value = false
                _isDuplicateMode.value = false
                _newShapeCoordinate.value = null
                _reverseGeocodedAddress.value = null
                _pendingNewShapeRequest.value = null
                returnToShapeDetailAfterEditSave = false
                returnToShapeDetailAfterEditDismiss = false
                if (shouldSelectShapeImmediatelyAfterSave(postSaveAction)) {
                    setSelectedShape(updatedShape.id)
                }

                when (postSaveAction) {
                    ShapeEditPostSaveAction.FOCUS_SAVED_LIST -> {
                        _showShapeDetail.value = false
                        _savedShapeFocusEvent.emit(updatedShape.id)
                        _cameraEvent.emit(
                            CameraEvent.MoveToShape(
                                coordinate = calculateShapeFocusCoordinate(updatedShape),
                                zoom = calculateShapeFocusZoomLevel(calculateShapeFocusRadiusMeters(updatedShape)),
                                highlightShapeId = updatedShape.id,
                            ),
                        )
                    }
                    ShapeEditPostSaveAction.RETURN_TO_DETAIL -> {
                        _showShapeDetail.value = true
                    }
                    ShapeEditPostSaveAction.CLOSE -> Unit
                }
                restoreSelectionAfterShapeLongPressEdit()
            } catch (error: Exception) {
                Log.e(TAG, "도형 저장 실패", error)
                onFailure(
                    shapeEditSaveFailureMessage(
                        isEditMode = !isDuplicate && originalShapeAtEditStart != null,
                        localizedMessage = error.localizedMessage,
                        fallback = appContext.getString(R.string.common_unknown_error),
                        addFailureFormat = appContext.getString(R.string.shape_edit_error_add_failed),
                        updateFailureFormat = appContext.getString(R.string.shape_edit_error_update_failed),
                    ),
                )
            }
        }
    }

    fun saveShapeEditDefaults(defaults: ShapeEditDefaults) {
        viewModelScope.launchCatchingStorageErrors {
            dataStore.edit { preferences ->
                preferences.writeShapeEditDefaults(defaults)
            }
        }
    }

    fun setShapeEditDateOnlyMode(isDateOnly: Boolean) {
        viewModelScope.launchCatchingStorageErrors {
            dataStore.edit { preferences ->
                preferences.writeShapeEditDateOnlyMode(isDateOnly)
            }
        }
    }

    /**
     * 도형 소프트 삭제
     * 삭제 후 선택 상태와 시트를 모두 초기화
     */
    fun deleteShape(shape: ShapeModel) {
        viewModelScope.launchCatchingStorageErrors {
            softDeleteShapeAndLog(shape)
            selectionBeforeShapeLongPressEdit = null
            returnToShapeDetailAfterEditSave = false
            returnToShapeDetailAfterEditDismiss = false
            clearSelection()
            _showShapeEdit.value = false
        }
    }

    /** 지도에서 도형을 지우는 경로(상세 시트·길게 누르기 메뉴 공통): 소프트 삭제·종료일 알림 취소·동기화 후 기록 */
    private suspend fun softDeleteShapeAndLog(shape: ShapeModel) {
        shapeRepository.softDeleteShape(shape)
        analyticsLogger.logShapeDeleted()
    }

    fun logExternalMapOpened(appName: String) {
        analyticsLogger.logExternalMapOpened(appName)
    }

    /**
     * 도형 위치로 카메라 이동
     * 도형의 반경에 따라 줌 레벨을 자동 계산
     */
    fun moveCameraToShape(
        shape: ShapeModel,
        skipIfAlreadyFocused: Boolean = false,
    ) {
        val event = resolveShapeFocusCameraEvent(
            currentSelectedShape = selectedShape.value,
            targetShape = shape,
            skipIfAlreadyFocused = skipIfAlreadyFocused,
        ) ?: return

        viewModelScope.launchCatchingStorageErrors {
            _cameraEvent.emit(event)
        }
    }

    /**
     * 도형 상세 시트 닫기
     */
    fun dismissShapeDetail() {
        setSelectedShape(null)
        _showShapeDetail.value = false
    }

    /**
     * 도형 편집 시트 닫기
     */
    fun dismissShapeEdit() {
        val shouldReturnToDetail = shouldReturnToShapeDetailAfterEditDismiss(
            selectedShapeId = _selectedShapeId.value,
            returnToDetailAfterEditDismiss = returnToShapeDetailAfterEditDismiss,
        )
        _showShapeEdit.value = false
        _isDuplicateMode.value = false
        _showShapeDetail.value = shouldReturnToDetail
        returnToShapeDetailAfterEditSave = false
        returnToShapeDetailAfterEditDismiss = false
        _newShapeCoordinate.value = null
        _reverseGeocodedAddress.value = null
        _pendingNewShapeRequest.value = null
        restoreSelectionAfterShapeLongPressEdit()
    }

    /**
     * 반경 기반 줌 레벨 계산
     * 반경이 작을수록 높은 줌 레벨(확대), 클수록 낮은 줌 레벨(축소)
     *
     * @param radius 도형 반경 (미터 단위)
     * @return 계산된 줌 레벨 (11.0 ~ 14.0)
     */
    fun calculateZoomLevel(radius: Double): Double {
        return calculateShapeFocusZoomLevel(radius)
    }

    // ===== DataStore 설정값 =====

    companion object {
        private const val TAG = "MapViewModel"
        private const val DEBOUNCE_MS = 500L
        private val KEY_VISIBLE_FLIGHT_ZONE_LAYERS = stringSetPreferencesKey("vworld_visible_layers")
    }

    /**
     * 화면 항상 켜기 설정 (DataStore)
     */
    val keepScreenOn: StateFlow<Boolean> = dataStore.data
        .map { preferences -> storedKeepScreenAwake(preferences) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    /**
     * 만료된 도형 숨기기 설정 (DataStore)
     */
    private val hideExpiredShapes: StateFlow<Boolean> = dataStore.data
        .map { preferences -> storedHideExpiredShapes(preferences) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    /**
     * 시작 전 도형 숨기기 설정 (DataStore)
     */
    private val hideNotStartedShapes: StateFlow<Boolean> = dataStore.data
        .map { preferences -> storedHideNotStartedShapes(preferences) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    /**
     * 한국 특화 기능 활성화 — iOS `settingManager.isKoreaFeaturesEnabled` 정합.
     * 기본값: 미설정 시 현재 앱 언어 기준(한국어 ON, 영어 OFF).
     * ON/OFF 전이 시 아래 두 번째 init 블록이 모든 FlightZone 레이어를 해제한다.
     */
    val koreaFeaturesEnabled: StateFlow<Boolean> = dataStore.data
        .map { preferences ->
            resolveKoreaFeaturesEnabled(
                storedValue = storedKoreaFeaturesEnabled(preferences),
                language = resolveCurrentAppLanguage(appContext),
            )
        }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000),
            defaultKoreaFeaturesEnabled(appContext),
        )

    /**
     * iOS ShapeEditViewModel 의 UserDefaults 기본값 복원과 같은 값.
     * 새 도형 생성 시 최근 드론/반경/고도/시작일/종료일/날짜모드를 이어 쓴다.
     */
    val shapeEditDefaults: StateFlow<ShapeEditDefaults> = dataStore.data
        .map(::storedShapeEditDefaults)
        .stateIn(viewModelScope, SharingStarted.Eagerly, ShapeEditDefaults())

    /**
     * 60초 간격 tick. 시간이 흘러 isExpired/isNotStarted 가 바뀌어도 filteredShapes 가
     * 즉시 재평가되도록 한다. (이전: shapes/설정 변경 시에만 재평가되어 만료 시각이
     * 지나도 새 변경이 없으면 만료 도형이 그대로 표시될 수 있었음.)
     */
    private val expirationTicker: Flow<Long> = flow {
        while (true) {
            emit(System.currentTimeMillis())
            kotlinx.coroutines.delay(60_000L)
        }
    }

    /**
     * 설정에 따라 필터링된 도형 목록 (지도 표시용)
     * hideExpiredShapes/hideNotStartedShapes 설정에 따라 만료/미시작 도형을 제외하며
     * 60초마다 만료 상태가 재평가된다.
     */
    private val timeFilteredShapes: StateFlow<List<ShapeModel>> = combine(
        activeShapes,
        hideExpiredShapes,
        hideNotStartedShapes,
        expirationTicker,
        timeMachineClock.selection,
    ) { shapes, hideExpired, hideNotStarted, _, timeMachine ->
        filterShapesByMapVisibilitySettings(
            shapes = shapes,
            hideExpired = hideExpired,
            hideNotStarted = hideNotStarted,
            now = timeMachineJudgmentTime(timeMachine, System.currentTimeMillis()),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /**
     * iOS 와 동일하게 만료/시작전 필터 후, 선택된 드론의 도형 중 태그 필터를 통과한 것만 지도에 표시한다(드론과 AND).
     */
    val filteredShapes: StateFlow<List<ShapeModel>> = combine(
        timeFilteredShapes,
        activeDrones,
        selectedDroneIds,
        tagFilterState,
    ) { shapes, drones, selectedIds, tagFilter ->
        filterShapesForSelectedDrones(shapes, drones, selectedIds).filter { tagFilter.isVisible(it.tagId) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // ===== 비행구역 레이어 관리 =====

    /**
     * 현재 표시 중인 비행구역 레이어 Set
     */
    private val _visibleLayers = MutableStateFlow<Set<FlightZoneLayer>>(emptySet())
    val visibleLayers: StateFlow<Set<FlightZoneLayer>> = _visibleLayers.asStateFlow()

    /**
     * 비행구역 FAB 배지(선택된 레이어 수)용 derive.
     * iOS `FlightZoneOverlayManager.visibleLayerCount` 매핑.
     */
    val visibleLayerCount: StateFlow<Int> = _visibleLayers
        .map { it.size }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    /**
     * 비행구역 로딩 중 여부
     */
    private val _flightZonesLoading = MutableStateFlow(false)
    val flightZonesLoading: StateFlow<Boolean> = _flightZonesLoading.asStateFlow()

    /**
     * 비행구역 로드 에러 메시지 (1회성 이벤트)
     */
    private val _flightZonesError = MutableSharedFlow<String>()
    val flightZonesError: SharedFlow<String> = _flightZonesError.asSharedFlow()

    /**
     * 레이어별 로드된 비행구역 데이터
     */
    private val _flightZones = MutableStateFlow<Map<FlightZoneLayer, List<DroneZoneFeature>>>(emptyMap())
    val flightZones: StateFlow<Map<FlightZoneLayer, List<DroneZoneFeature>>> = _flightZones.asStateFlow()

    /**
     * 선택된 비행구역 (상세 시트용)
     */
    private val _selectedZone = MutableStateFlow<DroneZoneFeature?>(null)
    val selectedZone: StateFlow<DroneZoneFeature?> = _selectedZone.asStateFlow()

    /**
     * 비행구역 레이어 선택 시트 표시 여부
     */
    private val _showLayerSelector = MutableStateFlow(false)
    val showLayerSelector: StateFlow<Boolean> = _showLayerSelector.asStateFlow()

    /**
     * 비행구역 상세 시트 표시 여부
     */
    private val _showZoneDetail = MutableStateFlow(false)
    val showZoneDetail: StateFlow<Boolean> = _showZoneDetail.asStateFlow()

    /**
     * 현재 지도 bbox 캐시.
     *
     * 이전 구조(`_mapBoundsFlow` + `distinctUntilChanged`)에서는 진입 직후 빈 `visibleLayers`
     * 로 한 번 emit → `loadFlightZones` 가 early-return → 사용자가 레이어 토글해 visibleLayers
     * 가 채워져도 카메라 미이동 시 동일 bbox 가 `distinctUntilChanged` 에 차단돼 영원히
     * 재호출되지 않는 버그가 있었음. visibleLayers 와 bbox 를 함께 감시하도록 일원화한다.
     */
    private val _currentMapBounds = MutableStateFlow<MapViewportBounds?>(null)
    internal val currentMapBounds: StateFlow<MapViewportBounds?> = _currentMapBounds.asStateFlow()

    // koreaFeaturesEnabled 와 FlightZone 상태 Flow 들이 모두 초기화된 뒤 시작한다.
    init {
        viewModelScope.launchCatchingStorageErrors { loadVisibleLayersFromStorage() }
        viewModelScope.launchCatchingStorageErrors {
            koreaFeaturesEnabled
                .drop(1)
                .distinctUntilChanged()
                .collect { clearFlightZoneUiForKoreaFeatureChange() }
        }
    }

    @OptIn(FlowPreview::class)
    private val flightZoneLoadCollector: Job = viewModelScope.launchCatchingStorageErrors {
        combine(_visibleLayers, _currentMapBounds, koreaFeaturesEnabled) { layers, bounds, enabled ->
            Triple(layers, bounds, enabled)
        }
            .debounce(DEBOUNCE_MS)
            .distinctUntilChanged()
            .collectLatest { (layers, bounds, enabled) ->
                if (!enabled) {
                    _flightZones.value = emptyMap()
                    return@collectLatest
                }
                if (bounds == null || layers.isEmpty()) return@collectLatest
                loadFlightZones(
                    southWestLat = bounds.southWestLatitude,
                    southWestLon = bounds.southWestLongitude,
                    northEastLat = bounds.northEastLatitude,
                    northEastLon = bounds.northEastLongitude,
                )
            }
    }

    /**
     * 레이어 토글
     */
    fun toggleLayer(layer: FlightZoneLayer) {
        if (!koreaFeaturesEnabled.value) {
            hideAllLayers()
            return
        }
        val current = _visibleLayers.value.toMutableSet()
        if (current.contains(layer)) {
            current.remove(layer)
        } else {
            current.add(layer)
        }
        setVisibleLayers(current)
        analyticsLogger.logFlightZoneLayerToggled(layer.typeName)
    }

    /**
     * 모든 레이어 표시
     */
    fun showAllLayers() {
        if (!koreaFeaturesEnabled.value) {
            hideAllLayers()
            return
        }
        setVisibleLayers(FlightZoneLayer.entries.toSet())
    }

    /**
     * 모든 레이어 숨기기
     */
    fun hideAllLayers() {
        setVisibleLayers(emptySet())
    }

    private fun clearFlightZoneUiForKoreaFeatureChange() {
        hideAllLayers()
        _showLayerSelector.value = false
        _selectedZone.value = null
        _showZoneDetail.value = false
    }

    private fun setVisibleLayers(layers: Set<FlightZoneLayer>) {
        val resolvedLayers = resolveRequestedFlightZoneLayers(
            koreaFeaturesEnabled = koreaFeaturesEnabled.value,
            requestedLayers = layers,
        )
        _visibleLayers.value = resolvedLayers
        _flightZones.update { current -> filterFlightZoneCacheForVisibleLayers(current, resolvedLayers) }
        viewModelScope.launchCatchingStorageErrors { saveVisibleLayersToStorage(resolvedLayers) }
    }

    private suspend fun loadVisibleLayersFromStorage() {
        val preferences = dataStore.data.first()
        val storedLayerIds = preferences[KEY_VISIBLE_FLIGHT_ZONE_LAYERS]
        val enabled = resolveKoreaFeaturesEnabled(
            storedValue = storedKoreaFeaturesEnabled(preferences),
            language = resolveCurrentAppLanguage(appContext),
        )
        val layers = resolveInitialVisibleFlightZoneLayers(
            koreaFeaturesEnabled = enabled,
            storedLayerIds = storedLayerIds,
        )
        _visibleLayers.value = layers
        _flightZones.update { current -> filterFlightZoneCacheForVisibleLayers(current, layers) }
    }

    private suspend fun saveVisibleLayersToStorage(layers: Set<FlightZoneLayer>) {
        dataStore.edit { preferences ->
            if (layers.isEmpty()) {
                preferences.remove(KEY_VISIBLE_FLIGHT_ZONE_LAYERS)
            } else {
                preferences[KEY_VISIBLE_FLIGHT_ZONE_LAYERS] = layers.map { it.typeName }.toSet()
            }
        }
    }

    /**
     * 레이어 선택 시트 표시/숨기기
     */
    fun toggleLayerSelector() {
        if (!koreaFeaturesEnabled.value) {
            clearFlightZoneUiForKoreaFeatureChange()
            return
        }
        _showLayerSelector.value = !_showLayerSelector.value
    }

    fun dismissLayerSelector() {
        _showLayerSelector.value = false
    }

    /**
     * 비행구역 상세 시트 표시
     */
    fun onZoneSelected(zone: DroneZoneFeature) {
        if (!koreaFeaturesEnabled.value) {
            _selectedZone.value = null
            _showZoneDetail.value = false
            return
        }
        _selectedZone.value = zone
        _showZoneDetail.value = true
    }

    /**
     * 비행구역 상세 시트 닫기
     */
    fun dismissZoneDetail() {
        _selectedZone.value = null
        _showZoneDetail.value = false
    }

    /**
     * 지도 이동 시 현재 bbox 를 캐시한다.
     * 실제 비행구역 로드는 [flightZoneLoadCollector] 가 visibleLayers 와 함께 감시하여
     * 둘 중 하나만 바뀌어도 debounce 후 fetch 한다.
     */
    /**
     * 현재 위치 표시(P1) 동의로 지도에 기기 위치를 띄워도 되는지. 저장값을 읽기 전에는 null 이라 권한 요청
     * 순서를 정하지 않는다.
     */
    val locationAllowed: StateFlow<Boolean?> = locationConsentRepository.allowed(LocationPurpose.CURRENT_LOCATION)
        .map<Boolean, Boolean?> { it }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** 날씨·일출/일몰(P2) 동의. '내 위치' 버튼을 보일 대상이 가1안일 때 쓴다. */
    val weatherLocationAllowed: StateFlow<Boolean?> = locationConsentRepository.allowed(LocationPurpose.WEATHER_AND_SUN)
        .map<Boolean, Boolean?> { it }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** '내 위치' 버튼을 보일 대상(결정 전 설정값). */
    val locationButtonVisibility: LocationButtonVisibility
        get() = locationButtonPolicy.visibility

    /** 어느 목적이든 동의했는지. OS 위치 권한은 이때만 묻는다(날씨만 동의해도 권한이 필요하다). */
    val anyLocationPurposeAllowed: StateFlow<Boolean?> = locationConsentRepository.anyAllowed
        .map<Boolean, Boolean?> { it }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** 지도에 현재 위치를 띄울 때 확인자료를 남긴다(같은 시간은 한 건). 위치를 누구에게도 보내지 않는다. */
    fun onDeviceLocationShown() {
        viewModelScope.launchCatchingStorageErrors {
            locationConsentRepository.recordUsage(
                LocationUsage(LocationUsagePurpose.CURRENT_LOCATION_ON_MAP, LocationRecipient.NONE),
            )
        }
    }

    /**
     * 카메라가 멈춘 지도 중심. 날씨·일출/일몰 동의(P2)와 권한이 없을 때 그 기준 위치가 된다.
     * 이용자가 손·도형·'내 위치' 버튼으로 옮긴 중심이면 저장한다(D-115). 버튼 출처는 [origin] 으로 구분한다.
     */
    fun onMapCenterSettled(center: Coordinate, movedFromAppStart: Boolean, origin: MapCenterOrigin) {
        viewModelScope.launchCatchingStorageErrors {
            mapCenterStore.onMapCenterChanged(center, movedFromAppStart, origin)
        }
    }

    /**
     * '내 위치' 버튼: 기기 위치를 한 번 읽어 카메라를 한 번만 옮긴다(D-115, 계속 따라가지 않는다).
     * 현재 위치 표시(P1) 동의와 권한으로 읽고, 읽은 사실을 기록한다. 옮긴 중심은 이용자가 옮긴 것으로 저장된다.
     * 위치를 받지 못하면 옮기지 않는다.
     */
    fun moveCameraToDeviceLocation() {
        viewModelScope.launchCatchingStorageErrors {
            val result = deviceLocationReader.read(
                LocationUsage(LocationUsagePurpose.CURRENT_LOCATION_ON_MAP, LocationRecipient.NONE),
            )
            val location = (result as? DeviceLocationResult.Available)?.location ?: run {
                Log.w(TAG, "내 위치로 옮기지 못함: $result")
                return@launchCatchingStorageErrors
            }
            _cameraEvent.emit(
                CameraEvent.MoveTo(
                    coordinate = Coordinate(location.latitude, location.longitude),
                    zoom = MapUserLocationZoomLevel,
                    origin = MapCenterOrigin.LOCATION_BUTTON,
                ),
            )
        }
    }

    /** 앱을 열 때 첫 지도 위치(P1 동의와 관계없음, D-115): 마지막으로 저장한 지도 위치, 없으면 광화문. */
    suspend fun initialMapCenter(): Coordinate =
        mapCenterStore.lastViewedCenter() ?: MapFallbackCenter

    fun onMapBoundsChanged(
        southWestLat: Double,
        southWestLon: Double,
        northEastLat: Double,
        northEastLon: Double
    ) {
        _currentMapBounds.value = MapViewportBounds(
            southWestLatitude = southWestLat,
            southWestLongitude = southWestLon,
            northEastLatitude = northEastLat,
            northEastLongitude = northEastLon,
        )
    }

    /**
     * 비행구역 데이터 로드.
     *
     * iOS `fetchMultipleLayers(onLayerLoaded:)` 매핑: loadingPriority 가 낮은 레이어부터
     * fetch 를 시작하고, 도착하는 즉시 `_flightZones` 에 부분 반영(StateFlow.update 로 atomic 누적)
     * 하여 사용자에게 점진적 표시.
     */
    private suspend fun loadFlightZones(
        southWestLat: Double,
        southWestLon: Double,
        northEastLat: Double,
        northEastLon: Double
    ) {
        if (!koreaFeaturesEnabled.value) {
            _flightZones.value = emptyMap()
            _flightZonesLoading.value = false
            return
        }
        val layers = _visibleLayers.value
        if (layers.isEmpty()) {
            _flightZones.value = emptyMap()
            return
        }

        _flightZonesLoading.value = true

        val bbox = FlightZoneCalculator.createBoundingBoxFromBounds(
            southWestLat, southWestLon, northEastLat, northEastLon
        )

        try {
            // 새 fetch 라운드 시작 시 이전 결과는 클리어 (요청한 레이어 셋만 정확히 반영되도록).
            _flightZones.value = emptyMap()
            val results = vWorldRepository.fetchMultipleLayers(layers, bbox) { layer, features ->
                if (shouldApplyFlightZoneLayerResult(layer, _visibleLayers.value)) {
                    _flightZones.update { current -> current + (layer to features) }
                }
            }
            _flightZones.update { current ->
                filterFlightZoneCacheForVisibleLayers(current, _visibleLayers.value)
            }
            Log.d(TAG, "비행구역 로드 완료: ${results.values.sumOf { it.size }}개 구역")
        } catch (e: CancellationException) {
            // 레이어·카메라가 바뀌어 다음 조회로 넘어간 것이다. 오류가 아니다.
            throw e
        } catch (e: VWorldServiceException.InvalidKey) {
            // 키 교체는 원격 설정으로 한다. 사용자가 할 수 있는 일이 없어 일반 서비스 오류 문구를 쓴다.
            Log.e(TAG, "비행구역 로드 실패 - VWorld 키 오류 (${e.message})")
            _flightZonesError.emit(appContext.getString(R.string.map_flight_zones_error_service))
        } catch (e: VWorldServiceException) {
            Log.e(TAG, "비행구역 로드 실패 - VWorld 서비스 오류: ${e.message}")
            _flightZonesError.emit(appContext.getString(R.string.map_flight_zones_error_service))
        } catch (e: Exception) {
            Log.e(TAG, "비행구역 로드 실패: ${e.message}", e)
            _flightZonesError.emit(appContext.getString(R.string.map_flight_zones_error_load_failed))
        } finally {
            // 취소돼도 끈다. 레이어를 모두 해제하면 다음 조회가 시작되지 않아 스피너가 남았다(3.6.1 에뮬레이터 재현).
            _flightZonesLoading.value = false
        }
    }
}
