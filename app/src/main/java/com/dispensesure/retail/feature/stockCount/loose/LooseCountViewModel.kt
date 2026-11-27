package com.dispensesure.retail.feature.stockCount.loose

import android.graphics.Bitmap
import androidx.annotation.StringRes
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dispensesure.retail.R
import com.dispensesure.retail.core.audit.AuditLogger
import com.dispensesure.retail.core.audit.model.BatchCreated
import com.dispensesure.retail.core.audit.model.BatchSource
import com.dispensesure.retail.core.audit.model.InventoryCaseRecorded
import com.dispensesure.retail.core.audit.model.LooseCountSaved
import com.dispensesure.retail.core.models.ReasonCaseEntry
import com.dispensesure.retail.core.models.ReasonCaseSelection
import com.dispensesure.retail.core.models.StepState
import com.dispensesure.retail.core.models.inventoryOptions
import com.dispensesure.retail.core.models.isControlledDrugType
import com.dispensesure.retail.core.region.RegionProvider
import com.dispensesure.retail.core.room.models.DrugMasterEntity
import com.dispensesure.retail.core.scanning.data.DrugResolver
import com.dispensesure.retail.core.scanning.domain.model.DecodedScan
import com.dispensesure.retail.core.scanning.domain.model.DrugLookup
import com.dispensesure.retail.core.scanning.engine.CaptureResult
import com.dispensesure.retail.core.scanning.engine.EngineEvent
import com.dispensesure.retail.core.scanning.engine.EngineState
import com.dispensesure.retail.core.scanning.engine.PhotoLabel
import com.dispensesure.retail.core.scanning.engine.PillCountingEngine
import com.dispensesure.retail.core.scanning.engine.toastText
import com.dispensesure.retail.core.scanning.logic.ScanDecoder
import com.dispensesure.retail.core.tourguide.FtueController
import com.dispensesure.retail.core.tourguide.TutorialData
import com.dispensesure.retail.core.utils.common.SoundUtils
import com.dispensesure.retail.core.utils.logger.AppLogger
import com.dispensesure.retail.core.utils.preference.PreferenceHelper
import com.dispensesure.retail.feature.expiry.domain.ExpiryCard
import com.dispensesure.retail.feature.expiry.domain.ExpiryFlow
import com.dispensesure.retail.feature.expiry.domain.ExpiryGate
import com.dispensesure.retail.feature.stockCount.data.StockCountRepository
import com.dispensesure.retail.navigation.Screen
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import java.util.ArrayDeque
import javax.inject.Inject

/**
 * Loose-pill count for a stock batch. Scan the container, ADD pills into an in-memory list,
 * then save the total as one stock line on Proceed → Yes. Leaving drops the list.
 */
@HiltViewModel
class LooseCountViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val scanDecoder: ScanDecoder,
    private val drugResolver: DrugResolver,
    private val stockCountRepository: StockCountRepository,
    preferenceHelper: PreferenceHelper,
    engineFactory: PillCountingEngine.Factory,
    private val regionProvider: RegionProvider,
    private val auditLogger: AuditLogger,
    private val expiryGate: ExpiryGate,
) : ViewModel() {

    private val logger = AppLogger("LooseCountVM")

    // Route values: the batch to count into (0 = saving creates one), the bucket the user
    // picked, and for a PMS batch the NDCs its request allows (empty = any).
    private val batchId: Long = savedStateHandle[Screen.LooseCount.ARG_BATCH_ID] ?: 0L
    private val bucketId: String? =
        savedStateHandle.get<String>(Screen.LooseCount.ARG_BUCKET_ID)?.ifBlank { null }
    private val allowedNdcs: Set<String> = savedStateHandle.get<String>(Screen.LooseCount.ARG_ALLOWED_NDCS)
        .orEmpty()
        .split(",")
        .map { allowedNdc -> allowedNdc.trim() }
        .filter { allowedNdc -> allowedNdc.isNotBlank() }
        .toSet()

    // Camera, ML, idle, gloves, tray and the Add photo. Declared before anything that reads it.
    private val engine = engineFactory.create(viewModelScope)

    private val _uiState = MutableStateFlow(
        LooseCountUiState(bucketId = bucketId, isVoiceOverEnabled = preferenceHelper.isSoundOverride())
    )
    val uiState: StateFlow<LooseCountUiState> = _uiState.asStateFlow()

    private val _effects = Channel<LooseCountEffect>(Channel.BUFFERED)
    val effects: Flow<LooseCountEffect> = _effects.receiveAsFlow()

    /** The engine's live camera state, for the overlay, the circle and the idle scrim. */
    val engineState: StateFlow<EngineState> = engine.state

    val recentDetectionCounts: StateFlow<ArrayDeque<Int>> = engine.lastTenDetections

    val addPops: Flow<Int> = engine.addPops

    // Ids for the in-memory entries. Never reused, so a View All delete always hits its row.
    private var nextEntryId = 1L

    // ADD photo saves still running. Proceed → Yes waits for them so every ADD is in the total.
    private val pendingAddSaves = mutableListOf<Job>()

    // The container scan an expiry popup is holding until Proceed.
    private var pendingContainer: Pair<DrugMasterEntity, DecodedScan>? = null

    init {
        engine.resetGloves()
        viewModelScope.launch { engine.events.collect { engineEvent -> onEngineEvent(engineEvent) } }
        viewModelScope.launch {
            stockCountRepository.observeCanReset(batchId).collect { canReset ->
                _uiState.update { state -> state.copy(canReset = canReset) }
            }
        }
    }

    /** True when the backend's colour-image setting is off; the barcode analyzer saves grayscale then. */
    fun isGrayscaleImage(): Boolean = engine.isGrayscale()

    fun onAction(action: LooseCountAction) {
        when (action) {
            is LooseCountAction.ContainerScanned -> onContainerScanned(action.rawValue)
            is LooseCountAction.AddTapped -> onAddTapped(action.detectedCount)
            is LooseCountAction.EntryDeleted -> deleteEntry(action.entryId)
            LooseCountAction.DoneTapped -> onDoneTapped()
            LooseCountAction.EndCountConfirmed -> openReasonPopup()
            LooseCountAction.EndCountDismissed -> {
                engine.resumeFromIdle()
                _uiState.update { state -> state.copy(showEndCountDialog = false) }
            }
            LooseCountAction.ResetConfirmed -> resetCount()
            LooseCountAction.ResumeFromIdleTapped -> engine.resumeFromIdle()
            is LooseCountAction.TrayClassified -> engine.classifyTray(action.color, action.isHazardous)
            is LooseCountAction.HistoryVisibilityChanged -> onHistoryVisibilityChanged(action.isShown)
            LooseCountAction.ScreenTouched -> engine.noteActivity()
            LooseCountAction.CountSteadied -> engine.playCountSoundIfEnabled()
            is LooseCountAction.CameraHelperReady -> engine.attachCamera(action.cameraHelper)
            LooseCountAction.CameraReady -> engine.start()
            is LooseCountAction.FrameArrived -> engine.onFrame(action.image)
            is LooseCountAction.FilteredPillsDrawn -> engine.onFilteredPills(action.filteredPills)
            LooseCountAction.ExpiryRejected -> onExpiryRejected()
            LooseCountAction.ExpiryProceeded -> onExpiryProceeded()
            is LooseCountAction.ReasonToggled -> updateReasonSelection { it.toggle(action.code) }
            LooseCountAction.ReasonAllOkToggled -> updateReasonSelection { it.toggleAllOk() }
            is LooseCountAction.ReasonQuantityChanged ->
                updateReasonSelection { it.setQuantity(action.code, action.quantity) }
            LooseCountAction.ReasonDialogCancelled -> onReasonDialogCancelled()
            LooseCountAction.ReasonDialogConfirmed -> onReasonDialogConfirmed()
            LooseCountAction.EvidenceCaptureTapped -> captureEvidenceStill()
            LooseCountAction.EvidenceRedoTapped -> _uiState.update { it.copy(capturedStill = null) }
            LooseCountAction.EvidenceDoneTapped ->
                _uiState.value.capturedStill?.let { evidenceStill -> saveCount(evidenceStill) }
            LooseCountAction.EvidenceCancelled -> onEvidenceCancelled()
        }
    }

    // ─────────────────────────── Container scan ───────────────────────────

    private fun onContainerScanned(rawValue: String) {
        val state = _uiState.value
        if (state.stage != LooseCountStage.SCAN_CONTAINER || state.isResolvingContainer) return
        if (state.expiryWarning != null) return
        // An Rx label ({RXNO}|{NDCNO}|…) is never a container barcode.
        if (rawValue.contains('|')) {
            rejectContainer(R.string.scan_correct_label)
            return
        }
        val decodedScan = scanDecoder.decode(rawValue, regionProvider.current)
        val scannedCode = decodedScan.lookupCode
        if (scannedCode == null) {
            rejectContainer(toastText = null)
            return
        }
        _uiState.update { it.copy(isResolvingContainer = true) }
        // No pill detection while the lookup runs, as on the dispense container scan.
        engine.pauseDetection()
        viewModelScope.launch {
            val drugLookup = drugResolver.resolve(
                code = scannedCode,
                allowNoName = true,
                scannedGtin = decodedScan.gtin14,
            )
            engine.resumeDetection()
            _uiState.update { it.copy(isResolvingContainer = false) }
            applyContainerLookup(drugLookup, scannedCode, decodedScan)
        }
    }

    private fun applyContainerLookup(drugLookup: DrugLookup, scannedCode: String, decodedScan: DecodedScan) {
        val scannedDrug = (drugLookup as? DrugLookup.Found)?.drug
        when {
            drugLookup is DrugLookup.Failed -> rejectContainer(R.string.batch_stock_count_scan_failed)
            // A PMS batch counts only what its request asked for; an unknown drug can't be one.
            allowedNdcs.isNotEmpty() && (scannedDrug == null || scannedDrug.ndc !in allowedNdcs) ->
                rejectContainer(R.string.batch_stock_count_ndc_not_in_request, scannedDrug?.ndc ?: scannedCode)
            // Same toast as the sealed-bottle scan: "Invalid NDC/DIN <code>".
            scannedDrug == null -> rejectContainer(R.string.batch_stock_count_drug_not_found, scannedCode)
            else -> holdOrStartCounting(scannedDrug, decodedScan)
        }
    }

    // Expiry advisory first; with no warning counting starts straight away.
    private fun holdOrStartCounting(scannedDrug: DrugMasterEntity, decodedScan: DecodedScan) {
        val warning = expiryGate.check(
            bottleExpiry = decodedScan.expiry,
            dosageStartDate = null,
            dosageEndDate = null,
            flow = ExpiryFlow.INVENTORY,
            card = ExpiryCard(scannedDrug.drugName, scannedDrug.ndc, decodedScan.lot, null),
        )
        if (warning == null) {
            startCounting(scannedDrug, decodedScan)
            return
        }
        pendingContainer = scannedDrug to decodedScan
        _uiState.update { it.copy(expiryWarning = warning) }
    }

    private fun onExpiryProceeded() {
        val (scannedDrug, decodedScan) = pendingContainer ?: return
        pendingContainer = null
        _uiState.update { it.copy(expiryWarning = null) }
        startCounting(scannedDrug, decodedScan)
    }

    private fun onExpiryRejected() {
        if (_uiState.value.expiryWarning == null) return
        pendingContainer = null
        _uiState.update { it.copy(expiryWarning = null) }
        _effects.trySend(LooseCountEffect.ExpiryRejected)
    }

    private fun rejectContainer(@StringRes toastText: Int?, formatArg: String? = null) {
        _effects.trySend(LooseCountEffect.ContainerRejected(toastText, formatArg))
    }

    private fun startCounting(scannedDrug: DrugMasterEntity, decodedScan: DecodedScan) {
        _uiState.update {
            it.copy(
                stage = LooseCountStage.COUNTING,
                drug = scannedDrug,
                lotNumber = decodedScan.lot,
                expirationDate = decodedScan.expiry,
                serialNumber = decodedScan.serial,
            )
        }
        engine.configureHazardous(scannedDrug.isHazardous)
        // Gloves are only checked for a hazardous drug.
        if (scannedDrug.isHazardous) engine.loadGloveModel()
    }

    // ─────────────────────────── ADD and View All ───────────────────────────

    private fun onAddTapped(detectedCount: Int) {
        val countedDrug = _uiState.value.drug ?: return
        val capturedAdd = when (val captureResult = engine.captureCount(detectedCount)) {
            is CaptureResult.Rejected -> {
                _effects.trySend(LooseCountEffect.ShowToast(captureResult.reason.toastText()))
                return
            }
            is CaptureResult.Captured -> captureResult
        }
        val photoLabel = countPhotoLabel(countedDrug)
        pendingAddSaves.removeAll { addSave -> addSave.isCompleted }
        pendingAddSaves += viewModelScope.launch {
            // No raw crop: only the dispense count sends one to the PMS.
            val savedPhoto = engine.saveCountPhoto(capturedAdd, photoLabel, keepRawCrop = false)
            val countedEntry = LooseCountEntry(
                entryId = nextEntryId++,
                pillCount = detectedCount,
                imagePath = savedPhoto.imagePath,
                createdAt = System.currentTimeMillis(),
            )
            _uiState.update { it.copy(entries = it.entries + countedEntry) }
        }
    }

    /** Drug and scanned-bottle text for the ADD photo strip. A stock count has no Rx. */
    private fun countPhotoLabel(countedDrug: DrugMasterEntity): PhotoLabel {
        val state = _uiState.value
        return PhotoLabel(
            drugName = countedDrug.drugName,
            drugImagePath = countedDrug.drugImagePath,
            isStockCount = true,
            requestedNdc = countedDrug.ndc,
            dispensedNdc = countedDrug.ndc,
            lotNumber = state.lotNumber,
            serialNumber = state.serialNumber,
            expirationDate = state.expirationDate,
            rxRefill = null,
            stepLabel = StepState.TARGET_VERIFICATION.name,
            region = countedDrug.region,
        )
    }

    private fun deleteEntry(entryId: Long) {
        val deletedEntry = _uiState.value.entries.firstOrNull { entry -> entry.entryId == entryId } ?: return
        _uiState.update { it.copy(entries = it.entries - deletedEntry) }
        stockCountRepository.deletePhotos(listOfNotNull(deletedEntry.imagePath))
    }

    // ─────────────────────────── Done, save, reset ───────────────────────────

    private fun onDoneTapped() {
        if (_uiState.value.totalCount == 0) {
            _effects.trySend(LooseCountEffect.ShowToast(R.string.no_transaction_found))
            return
        }
        _uiState.update { it.copy(showEndCountDialog = true) }
    }

    // End count Yes: ask about the pills before saving. Detection stays off while the popup is up.
    private fun openReasonPopup() {
        _uiState.update {
            it.copy(
                showEndCountDialog = false,
                reasonSelection = ReasonCaseSelection(inventoryOptions(), gap = null, hasAllOk = true),
            )
        }
        engine.pauseDetection()
        // A long wait on the popup must not fire the idle screen under the dialog.
        engine.stopIdleTimer()
    }

    private fun updateReasonSelection(change: (ReasonCaseSelection) -> ReasonCaseSelection) {
        _uiState.update { state -> state.reasonSelection?.let { state.copy(reasonSelection = change(it)) } ?: state }
    }

    // Cancel keeps every ADD and goes back to counting; nothing is saved.
    private fun onReasonDialogCancelled() {
        _uiState.update { it.copy(reasonSelection = null) }
        engine.resumeFromIdle()
    }

    /** OK in the popup: save now, or move to the one photo when a reason needs it. */
    private fun onReasonDialogConfirmed() {
        val state = _uiState.value
        val selection = state.reasonSelection ?: return
        if (!selection.canProceed || state.isSaving || state.isCapturingEvidence) return
        if (selection.needsEvidence) {
            // No counting frames arrive on the photo step, so the idle overlay must not fire.
            engine.stopIdleTimer()
            _uiState.update { it.copy(isCapturingEvidence = true, capturedStill = null) }
        } else {
            saveCount(null)
        }
    }

    // Leaving the photo step: back to the popup with nothing ticked.
    private fun onEvidenceCancelled() {
        _uiState.update { state ->
            state.copy(
                isCapturingEvidence = false,
                capturedStill = null,
                reasonSelection = state.reasonSelection?.copy(entries = emptyList(), allOkSelected = false),
            )
        }
    }

    // The reason photo: wanted only while the photo step is open.
    private fun captureEvidenceStill() {
        if (_uiState.value.isCapturing) return
        _uiState.update { it.copy(isCapturing = true) }
        val captureStarted = engine.captureStill(
            onCaptured = { evidenceStill ->
                _uiState.update { it.copy(isCapturing = false) }
                if (_uiState.value.isCapturingEvidence) _uiState.update { it.copy(capturedStill = evidenceStill) }
            },
            onError = { _uiState.update { it.copy(isCapturing = false) } },
        )
        if (!captureStarted) {
            _uiState.update { it.copy(isCapturing = false) }
            return
        }
        SoundUtils.playCaptureSound()
        viewModelScope.launch {
            _uiState.update { it.copy(showFlash = true) }
            delay(350)
            _uiState.update { it.copy(showFlash = false) }
        }
    }

    private fun saveCount(evidenceStill: Bitmap?) {
        val countedDrug = _uiState.value.drug ?: return
        val selection = _uiState.value.reasonSelection ?: return
        if (_uiState.value.isSaving) return
        _uiState.update { it.copy(showEndCountDialog = false, isSaving = true) }
        val reasonCases = selection.entries
        // Controlled drugs (CII–CVI, or C/N/TS in Canada) keep their photos on the saved line; others are deleted.
        val isControlled = isControlledDrugType(countedDrug.drugType, countedDrug.region)
        viewModelScope.launch {
            pendingAddSaves.toList().joinAll()
            val state = _uiState.value
            val savedEntries = state.entries
            val photoPaths = savedEntries.mapNotNull { entry -> entry.imagePath }
            var evidencePath: String? = null
            try {
                evidencePath = evidenceStill?.let { stockCountRepository.saveEvidencePhoto(it, engine.isGrayscale()) }
                val saveResult = stockCountRepository.commitLooseCount(
                    batchId = batchId,
                    // During the tour a new batch goes in the tutorial bucket, as ensureBatchCreated does.
                    bucketId = if (FtueController.state.isActive) TutorialData.BUCKET else bucketId,
                    drugId = countedDrug.drugId,
                    lotNumber = state.lotNumber,
                    expirationDate = state.expirationDate,
                    serialNumber = state.serialNumber,
                    loosePills = state.totalCount,
                    controlledImagePaths = if (isControlled) photoPaths.takeIf { it.isNotEmpty() } else null,
                    reasonCases = reasonCases,
                    evidencePath = evidencePath,
                )
                if (!isControlled) stockCountRepository.deletePhotos(photoPaths)
                logLooseCountSaved(
                    ndc = countedDrug.ndc,
                    lot = state.lotNumber,
                    looseQty = state.totalCount,
                    savedBatchId = saveResult.batchId
                )
                logInventoryCases(reasonCases, saveResult.batchId, saveResult.bottleId, hasEvidence = evidencePath != null)
                // An ADD that landed while saving stays, so leaving still deletes its photo.
                _uiState.update {
                    it.copy(
                        entries = it.entries - savedEntries.toSet(),
                        isSaving = false,
                        reasonSelection = null,
                        isCapturingEvidence = false,
                        capturedStill = null,
                    )
                }
                _effects.send(LooseCountEffect.CountSaved(saveResult.batchId))
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                // Rolled back: the list stays so Proceed can be tried again.
                logger.e("Loose count save failed; counts kept for a retry", error)
                evidencePath?.let { stockCountRepository.deletePhotos(listOf(it)) }
                _uiState.update {
                    it.copy(isSaving = false, reasonSelection = null, isCapturingEvidence = false, capturedStill = null)
                }
                engine.resumeFromIdle()
                _effects.send(LooseCountEffect.ShowToast(R.string.batch_stock_count_save_failed))
            }
        }
    }

    // One event per case, after LooseCountSaved. Codes and quantities only.
    private fun logInventoryCases(cases: List<ReasonCaseEntry>, savedBatchId: Long, bottleId: Long, hasEvidence: Boolean) {
        cases.forEach { case ->
            auditLogger.logOutsideTour(
                InventoryCaseRecorded(savedBatchId, bottleId, case.code, case.quantity, if (hasEvidence) 1 else 0)
            )
        }
    }

    // Route batch 0 means this save created the batch.
    private fun logLooseCountSaved(ndc: String?, lot: String?, looseQty: Int, savedBatchId: Long) {
        if (batchId == 0L) {
            auditLogger.logOutsideTour(BatchCreated(savedBatchId, BatchSource.LOOSE_COUNT, bucketId, requestedNdcs = emptyList()))
        }
        auditLogger.logOutsideTour(LooseCountSaved(ndc = ndc, lot = lot, looseQty = looseQty, batchId = savedBatchId))
    }

    private fun resetCount() {
        stockCountRepository.deletePhotos(_uiState.value.entries.mapNotNull { entry -> entry.imagePath })
        _uiState.update {
            it.copy(
                stage = LooseCountStage.SCAN_CONTAINER,
                drug = null,
                lotNumber = null,
                expirationDate = null,
                serialNumber = null,
                entries = emptyList(),
                capturedStill = null,
            )
        }
        engine.clearDetectedPills()
    }

    // ─────────────────────────── Engine ───────────────────────────

    // View All hides the camera: no idle pause and no detection behind it.
    private fun onHistoryVisibilityChanged(isShown: Boolean) {
        if (isShown) engine.stopIdleTimer() else engine.armIdleTimer()
        engine.setCameraPaused(isShown)
    }

    // Gloves and tray results are saved for dispense only; a stock count just shows tray warnings.
    private fun onEngineEvent(engineEvent: EngineEvent) {
        if (engineEvent is EngineEvent.Warning) _effects.trySend(LooseCountEffect.ShowToast(engineEvent.messageRes))
    }

    override fun onCleared() {
        super.onCleared()
        // Leaving without saving: the photos have no line to belong to.
        stockCountRepository.deletePhotos(_uiState.value.entries.mapNotNull { entry -> entry.imagePath })
        engine.close()
    }
}
