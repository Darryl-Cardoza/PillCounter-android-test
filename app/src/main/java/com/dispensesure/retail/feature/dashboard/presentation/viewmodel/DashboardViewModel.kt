package com.dispensesure.retail.feature.dashboard.presentation.viewmodel


import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dispensesure.retail.core.audit.AuditLogger
import com.dispensesure.retail.core.audit.key.DekVersionRecorder
import com.dispensesure.retail.core.audit.model.CertPinChoice
import com.dispensesure.retail.core.audit.model.DataPurged
import com.dispensesure.retail.core.audit.model.PmsCertPinMismatch
import com.dispensesure.retail.core.audit.model.PurgeReason
import com.dispensesure.retail.core.audit.model.ServerConfigChanged
import com.dispensesure.retail.core.audit.model.ServerSetting
import com.dispensesure.retail.core.audit.upload.AuditLogUploader
import com.dispensesure.retail.core.di.DefaultDispatcher
import com.dispensesure.retail.core.faceAuth.data.OperatorNameProvider
import com.dispensesure.retail.core.region.RegionProvider
import com.dispensesure.retail.core.room.dao.DispenseTxnPhiDao
import com.dispensesure.retail.core.room.dao.StockBatchDao
import com.dispensesure.retail.core.room.dao.DispenseTxnDao
import com.dispensesure.retail.core.room.dao.UserDao
import com.dispensesure.retail.core.models.ReasonCaseCodec
import com.dispensesure.retail.core.models.StepState
import com.dispensesure.retail.core.room.models.UserEntity
import com.dispensesure.retail.core.scanning.domain.model.DispenseBottleJson
import com.dispensesure.retail.core.room.models.enums.CountStatus
import com.dispensesure.retail.core.utils.device.DeviceKeyProvider
import com.dispensesure.retail.core.faceAuth.logic.SessionLockController
import com.dispensesure.retail.core.health.logic.SessionHealthController
import com.dispensesure.retail.core.security.DatabaseKeyProvider
import com.dispensesure.retail.core.utils.logger.AppLogger
import com.dispensesure.retail.core.utils.logger.LogEvent
import com.dispensesure.retail.core.utils.preference.PreferenceHelper
import com.dispensesure.retail.feature.dashboard.domain.data.IUserDetailRepository
import com.dispensesure.retail.feature.dashboard.domain.model.DashboardTab
import com.dispensesure.retail.feature.dashboard.domain.model.DashboardUiState
import com.dispensesure.retail.feature.dashboard.domain.model.KpiFilter
import com.dispensesure.retail.feature.dashboard.domain.model.QueueItem
import com.dispensesure.retail.feature.dashboard.domain.model.QueueSources
import com.dispensesure.retail.feature.dashboard.domain.model.Terminal
import com.dispensesure.retail.feature.dashboard.domain.model.UserDetail
import com.dispensesure.retail.feature.dashboard.domain.model.UserProfile
import com.dispensesure.retail.feature.dashboard.domain.model.UserSettings
import com.dispensesure.retail.feature.dashboard.domain.model.buildDashboardQueues
import com.dispensesure.retail.feature.dashboard.domain.model.recentActivityItems
import com.dispensesure.retail.feature.dashboard.domain.model.toPendingDispenseItems
import com.dispensesure.retail.feature.dashboard.domain.model.toPendingInventoryItems
import com.dispensesure.retail.feature.hl7.core.Hl7EventHandler
import com.dispensesure.retail.feature.hl7.core.Hl7ServiceManager
import com.dispensesure.retail.feature.hl7.util.Hl7Format
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

/**
 * ViewModel for the Dashboard screen.
 *
 * ### Responsibilities
 * - Observe pill count transaction statistics from [DispenseTxnDao].
 * - Map database counts into dashboard-friendly values (Fixed/Regular, Completed/Partial).
 * - Fetch user profile details from [IUserDetailRepository] using an access token.
 * - Persist user details into Room via [UserDao].
 * - Keep preferences ([PreferenceHelper]) up-to-date with userId and localId.
 * - Expose navigation flag when profile is incomplete (to redirect user to Profile screen).
 *
 * ### Threading
 * - Database operations are executed on `Dispatchers.IO`.
 * - Results are mapped and posted to UI state using [MutableStateFlow].
 *
 * ### Logging
 * - All lifecycle and error events are logged using [AppLogger].
 */
@HiltViewModel
class DashboardViewModel @Inject constructor(
    private val userDetailRepository: IUserDetailRepository,
    private val preferenceHelper: PreferenceHelper,
    private val userDao: UserDao,
    private val operatorNameProvider: OperatorNameProvider,
    private val stockBatchDao: StockBatchDao,
    private val dispenseTxnDao: DispenseTxnDao,
    private val dispenseTxnPhiDao: DispenseTxnPhiDao,
    private val hl7EventHandler: Hl7EventHandler,
    private val hl7ServiceManager: Hl7ServiceManager,
    private val deviceKeyProvider: DeviceKeyProvider,
    private val sessionHealthController: SessionHealthController,
    sessionLockController: SessionLockController,
    @DefaultDispatcher private val defaultDispatcher: CoroutineDispatcher,
    private val regionProvider: RegionProvider,
    private val auditLogger: AuditLogger,
    private val auditLogUploader: AuditLogUploader,
    private val dekVersionRecorder: DekVersionRecorder,
) : ViewModel() {

    /** Logger instance for this ViewModel. */
    private val logger = AppLogger.create<DashboardViewModel>()

    /** Mapped Room lists per tab; the queue publisher derives what each tab shows from these. */
    private val queueSources = MutableStateFlow(QueueSources())

    /** One live Room collector per tab, started on the tab's first visit. */
    private val tabJobs = mutableMapOf<DashboardTab, Job>()
    private var inventoryKpiCountsJob: Job? = null

    /** Backing state flow for the Dashboard UI. */
    private val _uiState = MutableStateFlow(DashboardUiState())

    /** Public immutable UI state exposed to the UI layer. */
    val uiState = _uiState.asStateFlow()
    val isConnected: StateFlow<Boolean> = hl7EventHandler.connectionState
    val pmsCertMismatch: StateFlow<Boolean> = hl7EventHandler.pmsCertMismatch

    /**
     * @param choice Which dialog button cleared it, recorded on PMS_CERT_PIN_MISMATCH.
     * @return false when the pin could not be cleared; the mismatch dialog stays up.
     */
    fun clearPmsCertPin(choice: CertPinChoice): Boolean {
        val oldFingerprint = hl7ServiceManager.pinnedPmsFingerprint()
        val cleared = hl7ServiceManager.clearPmsCertPin(hl7EventHandler)
        if (cleared) auditLogger.log(PmsCertPinMismatch(oldFingerprint = oldFingerprint, choice = choice))
        return cleared
    }

    /** Closes the mismatch dialog even when the pin clear failed (Cancel must always close it). */
    fun dismissPmsCertMismatch() = hl7EventHandler.clearCertMismatch()

    /** StateFlow to signal when terminal info is loaded from auth/me */
    private val _terminalInfoLoaded = MutableStateFlow(false)
    val terminalInfoLoaded: StateFlow<Boolean> = _terminalInfoLoaded.asStateFlow()

    init {
        logger.i("DashboardViewModel initialized.")
        startQueuePublisher()
        //  To avoid initial observe count call because of absence of localId
        if (preferenceHelper.getLocalId() != 0.toLong()) {
            startInitialQueueSubscriptions()
        }
        observeUserDetail()
        observeOperatorName()
        publishSelectedTerminal()
        fetchUserDetail()
    }

    /**
     * Keeps the top bar's name on the face user who is actually at the device. Live, unlike
     * the operator stamped on a transaction: toggling every profile off switches the bar back
     * to the account name immediately.
     */
    private fun observeOperatorName() {
        viewModelScope.launch(Dispatchers.IO) {
            operatorNameProvider.observe()
                .catch { e -> logger.e("Observing operator name failed", e, event = LogEvent.USER_FETCH_FAILED) }
                .collect { operator ->
                    _uiState.update { it.copy(operatorName = operator.display(regionProvider.current)) }
                }
        }
    }

    /**
     * Mirror the persisted terminal selection into [uiState] so the top bar renders the
     * terminal this device actually holds. Reads the pref rather than inspecting the
     * account-wide terminals list, which cannot distinguish one install from another.
     */
    private fun publishSelectedTerminal() {
        val name = preferenceHelper.getSelectedTerminalName()
        _uiState.update { current ->
            if (current.selectedTerminalName == name) current
            else current.copy(selectedTerminalName = name)
        }
    }

    /**
     * Recomputes which KPI cards are unavailable given the current standalone-mode flag.
     * Called after [fetchUserDetail] persists the (possibly changed) flag from the server, so
     * the dashboard reflects a standalone-mode change without needing a full app restart.
     * Deliberately NOT called at init time: the flag hasn't been refreshed for this session
     * yet at that point, and [clearTokens] already resets it to false on logout, so the
     * default `emptySet()` in [DashboardUiState] is the correct value until the fetch lands.
     */
    private fun refreshDisabledKpiFilters() {
        val disabled = emptySet<KpiFilter>()
        _uiState.update { it.copy(disabledKpiFilters = disabled) }
    }

    /**
     * Room is the single source of truth for the top bar: map each cached [UserEntity]
     * (terminals come from prefs, not Room) into `uiState.userDetail`. [fetchUserDetail]
     * only writes to Room; its upsert re-emits here. No-ops until `localId` exists.
     */
    private fun observeUserDetail(localId: Long = preferenceHelper.getLocalId()) {
        if (localId == 0L) return
        viewModelScope.launch(Dispatchers.IO) {
            userDao.observeByLocalId(localId)
                .catch { e -> logger.e("Observing user detail failed (localId=$localId)", e, event = LogEvent.USER_FETCH_FAILED) }
                .collect { entity ->
                    val detail = entity?.toUserDetail(preferenceHelper.getTerminals()) ?: return@collect
                    _uiState.update { it.copy(userDetail = detail) }
                }
        }
    }

    /**
     * Re-read the terminals list from preferences into [uiState] so the top bar
     * reflects a terminal change made elsewhere (e.g. the Profile screen, which
     * persists the new selection to prefs but cannot reach this VM's state).
     * Call this when the dashboard resumes. No network fetch — Profile already
     * saved the authoritative list.
     */
    fun refreshTerminalsFromPrefs() {
        val terminals = preferenceHelper.getTerminals()
        val selectedName = preferenceHelper.getSelectedTerminalName()
        _uiState.update { current ->
            val detail = current.userDetail ?: return@update current.copy(
                selectedTerminalName = selectedName
            )
            // Only update if the held terminal or the list actually changed, to avoid
            // needless recompositions. Keyed on the persisted selection rather than
            // is_active, which the server sets on every terminal of the account.
            val unchanged = current.selectedTerminalName == selectedName &&
                detail.settings?.terminals == terminals
            if (unchanged) current
            else current.copy(
                selectedTerminalName = selectedName,
                userDetail = detail.copy(
                    settings = (detail.settings ?: UserSettings()).copy(terminals = terminals)
                )
            )
        }
    }

    /** The tour offer waits until the session is unlocked; its dialog would sit above the lock overlay. */
    val isSessionLocked: StateFlow<Boolean> = sessionLockController.isLocked
    val isLockPending: StateFlow<Boolean> = sessionLockController.lockPending

    fun isHl7Enabled(): Boolean {
        return preferenceHelper.isHl7Enabled()
    }

    fun isStandaloneMode(): Boolean {
        return preferenceHelper.isStandaloneMode()
    }

    fun getBucketList(): List<String> = preferenceHelper.getBucketList()

    // ─────────────────────────── New dashboard: queue + KPIs ───────────────────────────

    /** Dispense queue and the inventory KPI counts load at launch; other tabs load on first visit. */
    private fun startInitialQueueSubscriptions(localId: Long = preferenceHelper.getLocalId()) {
        ensureTabObserved(DashboardTab.DISPENSE_QUEUE, localId)
        if (inventoryKpiCountsJob?.isActive != true) {
            inventoryKpiCountsJob = collectSource(
                source = stockBatchDao.observeInProgressBatchKpiCounts(regionProvider.current).flowOn(Dispatchers.IO).distinctUntilChanged(),
            ) { copy(inventoryKpiCounts = it) }
        }
    }

    /** Starts the Room collector for [tab] once; later visits reuse the live list. */
    private fun ensureTabObserved(tab: DashboardTab, localId: Long = preferenceHelper.getLocalId()) {
        if (localId == 0L || tabJobs[tab]?.isActive == true) return
        queueSources.update { it.copy(observedTabs = it.observedTabs + tab) }
        tabJobs[tab] = when (tab) {
            DashboardTab.DISPENSE_QUEUE -> collectSource(pendingDispenseFlow(localId), tab) {
                copy(pendingDispense = it, loadedTabs = loadedTabs + tab)
            }
            DashboardTab.INVENTORY_QUEUE -> collectSource(pendingInventoryFlow(), tab) {
                copy(pendingInventory = it, loadedTabs = loadedTabs + tab)
            }
            DashboardTab.RECENT_ACTIVITY -> collectSource(recentActivityFlow(localId), tab) {
                copy(recentActivity = it, loadedTabs = loadedTabs + tab)
            }
        }
    }

    private fun pendingDispenseFlow(localId: Long) =
        dispenseTxnDao.observePartialDispenses(
            partialStatus = CountStatus.PARTIAL,
            userLocalId = localId,
            // totalPillCount sums detail rows of THIS step only. FIXED dispense
            // never writes pill counts to the SCAN step (that's the NDC barcode
            // scan); the counted pills land in TARGET_VERIFICATION for both the
            // simple and controlled FIXED flows. Passing SCAN here made every
            // queue row show "0/target". TARGET_VERIFICATION is also the step
            // the Partial Counts resume screen (CountsViewModel) reads, so the
            // queue count now matches the resume screen.
            step = StepState.TARGET_VERIFICATION,
        ).flowOn(Dispatchers.IO).distinctUntilChanged().map { pendingDispenses ->
            val items = pendingDispenses.toPendingDispenseItems(regionProvider.current)
            if (!preferenceHelper.isPhiEnabled()) return@map items
            items.map { item ->
                val phi = dispenseTxnPhiDao.getByTxnId(item.txn.txnId)
                if (phi != null) item.copy(patientFName = phi.patientFName, patientLName = phi.patientLName)
                else item
            }
        }

    // Use the summaries query so uniqueNdcCount is populated from the
    // join. getAllInProgress() returns bare StockBatchEntity rows with no
    // txn join, which left the card stuck at "0 NDCs" even after scans.
    private fun pendingInventoryFlow() =
        stockBatchDao.observeInProgressBatchSummaries(regionProvider.current)
            .flowOn(Dispatchers.IO).distinctUntilChanged().map { it.toPendingInventoryItems() }

    private fun recentActivityFlow(localId: Long): Flow<List<QueueItem>> {
        val completedDispenses = dispenseTxnDao.getTransactionsForDateRange(
            startDate = 0L,
            endDate = Long.MAX_VALUE,
            stepType = StepState.TARGET_VERIFICATION,
            status = CountStatus.COMPLETED,
            userLocalId = localId,
        ).flowOn(Dispatchers.IO).distinctUntilChanged()
        val completedBatches = stockBatchDao.getBatchSummaries(startDate = 0L, endDate = Long.MAX_VALUE, region = regionProvider.current)
            .flowOn(Dispatchers.IO).distinctUntilChanged()
        return completedDispenses.combine(completedBatches) { dispenses, batches ->
            recentActivityItems(dispenses, batches, regionProvider.current)
        }
    }

    /** Collects one source on Default into [queueSources]. A failed [tab] source still ends its loading state. */
    private fun <T> collectSource(
        source: Flow<T>,
        tab: DashboardTab? = null,
        updateSources: QueueSources.(T) -> QueueSources,
    ): Job = viewModelScope.launch(defaultDispatcher) {
        source
            .catch { e ->
                logger.e("Observing dashboard source failed", e, event = LogEvent.DASHBOARD_LOAD_FAILED)
                if (tab != null) queueSources.update { it.copy(loadedTabs = it.loadedTabs + tab) }
            }
            .collect { value -> queueSources.update { it.updateSources(value) } }
    }

    /**
     * The only writer of the queue lists: rebuilds them on Default when a source or the filter
     * changes, then writes on Main, keeping unchanged list instances.
     */
    private fun startQueuePublisher() {
        viewModelScope.launch(defaultDispatcher) {
            val activeFilter = _uiState.map { it.activeKpiFilter }.distinctUntilChanged()
            queueSources.combine(activeFilter, ::buildDashboardQueues).collectLatest { queues ->
                withContext(Dispatchers.Main) {
                    _uiState.update { state ->
                        state.copy(
                            dispenseQueue = queues.dispenseQueue.reuseIfEqual(state.dispenseQueue),
                            inventoryQueue = queues.inventoryQueue.reuseIfEqual(state.inventoryQueue),
                            recentActivity = queues.recentActivity.reuseIfEqual(state.recentActivity),
                            kpiCounts = queues.kpiCounts,
                            dispenseTabCount = queues.dispenseTabCount,
                            inventoryTabCount = queues.inventoryTabCount,
                            loadedTabs = queues.loadedTabs,
                            loadingTabs = queues.loadingTabs,
                        )
                    }
                }
            }
        }
    }

    // Keeps the current instance when contents are equal, so an unchanged page skips recomposition.
    private fun <T> List<T>.reuseIfEqual(current: List<T>): List<T> = if (this == current) current else this

    /** Toggle a KPI filter — tapping the same card clears it. Also switches to the filter's own queue. */
    fun onKpiFilterTapped(filter: KpiFilter) {
        _uiState.update { state ->
            state.copy(
                activeKpiFilter = if (state.activeKpiFilter == filter) null else filter,
                activeTab = filter.queue,
            )
        }
        ensureTabObserved(filter.queue)
    }

    /** Switch the active tab; any tab change clears the KPI filter. Re-selecting the current tab is a no-op. */
    fun onTabSelected(tab: DashboardTab) {
        if (tab == _uiState.value.activeTab) return
        _uiState.update { it.copy(activeTab = tab, activeKpiFilter = null) }
        ensureTabObserved(tab)
    }

    /** Starts a tab's load when the pager first draws it, without switching to it. */
    fun onTabVisible(tab: DashboardTab) = ensureTabObserved(tab)

    /**
     * Fetch the latest user details from the remote repository.
     *
     * - Reads the access token from [PreferenceHelper].
     * - Requests user details via [IUserDetailRepository].
     * - Persists the user profile into [UserDao].
     * - Saves `userId` and `localId` into [PreferenceHelper] for later use.
     * - Updates [DashboardUiState] with either success or error state.
     * - Sets [DashboardUiState.navigateToProfile] to `true` if profile is incomplete.
     */
    private fun fetchUserDetail() {
        viewModelScope.launch(Dispatchers.IO) {
            logger.d("Starting fetchUserDetail()")

            val token = preferenceHelper.getAccessToken()
            if (token.isNullOrBlank()) {
                logger.e("Access token not found in preferences.", event = LogEvent.TOKEN_FETCH_FAILED)
                _uiState.update {
                    it.copy(
                        isLoadingUserDetail = false,
                        userDetailError = "Access token not found"
                    )
                }
                return@launch
            }

            // Gate /auth/me on a healthy /health probe. When offline the HealthGateInterceptor
            // would already short-circuit the request with a 599, but calling checkHealth first
            // gives us an immediate recovery opportunity + avoids logging a synthetic failure.
            // The app-wide OfflineOverlay is the sole UI surface for the unhealthy case.
            val healthy = sessionHealthController.checkHealth()
            if (!healthy) {
                logger.w("Skipping /auth/me — backend is not healthy")
                _uiState.update {
                    it.copy(isLoadingUserDetail = false, userDetailError = null)
                }
                return@launch
            }

            logger.i("Access token retrieved. Requesting user detail from repository.")
            _uiState.update { it.copy(isLoadingUserDetail = true, userDetailError = null) }

            val result = userDetailRepository.getUserDetail(token)
            result.fold(
                onSuccess = { payload ->
                    logger.i("User detail fetch successful. Persisting to Room...")
                    try {
                        val uiUser: UserDetail? = payload.data
                        uiUser?.let { detail ->
                            val entity = detail.toUserEntity(jwtUserId = uiUser.profile?.userId)
                            val localId = userDao.upsertPreservingLocalId(user = entity)
                            preferenceHelper.saveUserId(entity.userId)
                            preferenceHelper.setKeyBucketList(payload.data?.settings?.bucket ?: emptyList())
                            preferenceHelper.saveIsColorImageEnabled(payload.data?.settings?.isColorImageEnabled ?: true)
                            // A missing value resets to the default (90) so a removed setting doesn't linger.
                            val expiryWarningDays = detail.settings?.drugExpiryWarningDays
                            if (expiryWarningDays != null) {
                                preferenceHelper.setDrugExpiryWarningDays(expiryWarningDays)
                            } else {
                                preferenceHelper.resetDrugExpiryWarningDays()
                            }
                            logServerConfigChange(ServerSetting.HL7_ENABLED, preferenceHelper.isHl7Enabled(), entity.isHl7Enable)
                            preferenceHelper.setHl7Enabled(entity.isHl7Enable)
                            // Persist is_standalone so the RX-scan flow knows whether it may
                            // create dispense transactions locally (without waiting on PMS/HL7)
                            // and so the dashboard can disable the PMS-dependent KPI cards.
                            preferenceHelper.setStandaloneMode(detail.settings?.isStandalone ?: false)
                            refreshDisabledKpiFilters()
                            // Persist the HL7 spec version from the server so the HL7 parser and
                            // builder resolve the correct trigger events (e.g. RDS^O13 vs RDS^O01).
                            // Falls back to the current/default version when the server omits it.
                            detail.settings?.hl7Version
                                ?.takeIf { it.isNotBlank() }
                                ?.let { preferenceHelper.saveHl7Version(it) }
                            // Persist the barcode template so RX scanning works without waiting
                            // for the settings fetch to succeed.
                            detail.settings?.barcodeFormat
                                ?.takeIf { it.isNotBlank() }
                                ?.let { preferenceHelper.saveBarcodeRegex(it) }
                            // Persist allow_local_storage so the HL7 sync flow knows whether to
                            // delete a dispense txn once it is completed and synced with the PMS.
                            val allowLocalStorage = detail.settings?.allowLocalStorage ?: true
                            logServerConfigChange(ServerSetting.ALLOW_LOCAL_STORAGE, preferenceHelper.isAllowLocalStorage(), allowLocalStorage)
                            preferenceHelper.setAllowLocalStorage(allowLocalStorage)
                            // Persist is_facelock_enabled so the lock screen knows whether Skip Verify is allowed.
                            val faceLockEnabled = detail.settings?.isFaceLockEnabled ?: true
                            logServerConfigChange(ServerSetting.FACE_LOCK_ENABLED, preferenceHelper.isFaceLockEnabled(), faceLockEnabled)
                            preferenceHelper.setFaceLockEnabled(faceLockEnabled)
                            // Persist bypass_ssl so HL7 MLLP connections know whether to skip
                            // TLS certificate verification for this pharmacy's PMS.
                            detail.settings?.bypassSSL?.let {
                                logServerConfigChange(ServerSetting.BYPASS_TLS, preferenceHelper.isBypassTlsEnabled(), it)
                                preferenceHelper.setBypassTlsEnabled(it)
                            }
                            // Persist hl7_message_spec so outbound HL7 messages are composed
                            // using the sending-application format the server has configured.
                            detail.settings?.hl7MessageSpec
                                ?.takeIf { it.isNotBlank() }
                                ?.let { preferenceHelper.saveHl7Format(Hl7Format.fromSendingApplication(it)) }
                            // Persist PMS connection info so the dispenser can reach the PMS
                            // over a static IP/port when the server has configured one.
                            val useStaticPmsConnection = detail.settings?.useStaticPmsConnection ?: false
                            logServerConfigChange(
                                ServerSetting.STATIC_PMS_CONNECTION,
                                preferenceHelper.isUseStaticPmsConnection(),
                                useStaticPmsConnection
                            )
                            preferenceHelper.setUseStaticPmsConnection(useStaticPmsConnection)
                            logServerConfigChange(ServerSetting.PMS_IP, preferenceHelper.getPmsIP(), detail.settings?.pmsIP)
                            detail.settings?.pmsIP
                                ?.let { preferenceHelper.savePmsIP(it) }
                                ?: preferenceHelper.clearPmsIP()
                            val serverPmsPort = detail.settings?.pmsPort?.toIntOrNull()
                            // A missing port clears to 0, so 0 is the "none" value on both sides.
                            logServerConfigChange(ServerSetting.PMS_PORT, preferenceHelper.getPmsPort(), serverPmsPort ?: 0)
                            serverPmsPort
                                ?.let { preferenceHelper.savePmsPort(it) }
                                ?: preferenceHelper.clearPmsPort()
                            // PHI — fail-closed: missing/null means false, so patient names are
                            // never stored until the server explicitly opts in.
                            val isPhiEnabled = detail.settings?.isPhiEnabled ?: false
                            logServerConfigChange(ServerSetting.PHI_ENABLED, preferenceHelper.isPhiEnabled(), isPhiEnabled)
                            preferenceHelper.setIsPhiEnabled(isPhiEnabled)
                            // When the server has now disallowed local storage, clean up dispense
                            // transactions that were already synced (e.g. while the flag was still
                            // true). Runs on each auth/me response, so a true → false change takes
                            // effect on the next dashboard launch / refresh.
                            cleanupSyncedTransactionsIfNotAllowed()

                            // Persist the currently-selected pharmacy type code so the
                            // profile screen's dropdown prefills from the server value.
                            detail.profile?.pharmacyType?.let { preferenceHelper.savePharmacyType(it) }

                            // Save terminals to SharedPreferences
                            detail.settings?.terminals?.let { terminals ->
                                preferenceHelper.saveTerminals(terminals)
                                logger.i("Saved ${terminals.size} terminals to preferences")

                                // Pick the terminal THIS install holds, keyed on device_key.
                                //
                                // terminals[] is account-wide: signing one account into several
                                // phones returns an identical list to each of them, and is_active
                                // marks a terminal enabled for the account — it says nothing about
                                // which device is using it. Selecting on is_active alone therefore
                                // handed every phone the same row: three devices all identified as
                                // "Terminal 1", all advertised that name over Bonjour (which
                                // deduplicated them into "Terminal 1 (2)", "(3)" …), and every
                                // dispense went out with the same MSH-4. Worse, it ran on each
                                // auth/me response, so choosing a different terminal in Profile was
                                // silently reverted on the next dashboard refresh. device_key is the
                                // only field that distinguishes this install from the others.
                                val deviceKey = deviceKeyProvider.getDeviceKey()
                                val claimedTerminal = deviceKey?.let { key ->
                                    terminals.firstOrNull { !it.deviceKey.isNullOrBlank() && it.deviceKey == key }
                                }

                                if (claimedTerminal != null) {
                                    claimedTerminal.terminalId?.let { id ->
                                        logServerConfigChange(ServerSetting.TERMINAL, preferenceHelper.getSelectedTerminalId(), id)
                                        preferenceHelper.saveSelectedTerminalId(id)
                                    }
                                    claimedTerminal.terminalName?.let { name ->
                                        preferenceHelper.saveSelectedTerminalName(name)
                                    }
                                    logger.i("Terminal claimed by this device: ${claimedTerminal.terminalName} (ID: ${claimedTerminal.terminalId})")
                                } else {
                                    // Nothing is bound to this install. Leave any existing local
                                    // selection alone rather than adopting another device's
                                    // terminal — that substitution is the bug above. With no local
                                    // selection either, HL7 stays down until one is picked in
                                    // Profile, which is correct: broadcasting a terminal identity
                                    // this device does not own is what misrouted image fetches.
                                    logger.w(
                                        "No terminal claimed by this device (deviceKeyKnown=${deviceKey != null}) — " +
                                            "keeping local selection=${preferenceHelper.getSelectedTerminalName() ?: "none"}"
                                    )
                                }

                                // Push whatever selection now stands (claimed above, or the
                                // untouched local one) into uiState so the top bar matches.
                                publishSelectedTerminal()

                                // Signal that terminal info is loaded
                                _terminalInfoLoaded.value = true
                                logger.i("Terminal info loaded signal sent - HL7 can now start")
                            }

                            //  To call observe count + user detail for the first time when
                            //  localId is 0 (from preference) — i.e. first-ever launch, where
                            //  the init-time observers no-opped for lack of a localId.
                            if (preferenceHelper.getLocalId() == 0.toLong()) {
                                // tabJobs is only touched on Main.
                                withContext(Dispatchers.Main) { startInitialQueueSubscriptions(localId) }
                                observeUserDetail(localId)
                            }
                            preferenceHelper.saveLocalId(localId)
                            logger.i("User persisted locally with localId=$localId")

                            // Re-wrap the DB DEK under the server-issued KEK if it's a newer
                            // version than what's currently stored (no-op otherwise, since
                            // auth/me is polled repeatedly with an unchanged KEK).
                            detail.kek?.let { kekInfo ->
                                val context = preferenceHelper.getContext()
                                // Records the current (e.g. bootstrap) wrap before the server KEK replaces it.
                                if (kekInfo.version > (DatabaseKeyProvider.currentWrap(context)?.kekVersion ?: -1)) {
                                    recordWrapBeforeKekRotation()
                                }
                                DatabaseKeyProvider.rotateKekIfNewer(context, kekInfo)
                            }
                            // The token is known good here: send closed audit files.
                            auditLogUploader.requestUpload()
                        }

                        // Check if profile is incomplete
                        val isProfileIncomplete = uiUser?.profile?.isProfileCompleted == false

                        // userDetail is intentionally NOT set here: Room is the single source
                        // of truth (see [observeUserDetail]). The upsert above re-emits and
                        // updates the top bar. If the server returned null data, no upsert
                        // happened, so the observer keeps emitting the last cached value.
                        _uiState.update { current ->
                            current.copy(
                                isLoadingUserDetail = false,
                                userDetailError = null,
                                navigateToProfile = isProfileIncomplete,
                                isPhiEnabled = preferenceHelper.isPhiEnabled(),
                            )
                        }
                    } catch (dbErr: CancellationException) {
                        throw dbErr
                    } catch (dbErr: Throwable) {
                        logger.e("Persisting user detail failed.", dbErr, event = LogEvent.USER_FETCH_FAILED)
                        _uiState.update {
                            it.copy(
                                isLoadingUserDetail = false,
                                userDetailError = dbErr.message ?: "Failed to persist user detail"
                            )
                        }
                    }
                },
                onFailure = { error ->
                    if (error.message == "LOGOUT") {
                        // A normal session expiry, not an error.
                        logger.w("Session expired while fetching user details.", error, event = LogEvent.USER_FETCH_FAILED)
                        _uiState.update {
                            it.copy(
                                logoutUser = true,
                                isLoadingUserDetail = false
                            )
                        }
                    } else {
                        logger.e("Failed to fetch user details.", error, event = LogEvent.USER_FETCH_FAILED)
                        // Don't null out userDetail on transient network failures — keep the
                        // cached value hydrated from Room so the top bar stays populated.
                        _uiState.update {
                            it.copy(
                                isLoadingUserDetail = false,
                                userDetailError = error.message ?: "An unknown error occurred"
                            )
                        }
                    }
                }
            )
        }
    }

    // Own try: a failure here must not stop the KEK rotation or the audit upload.
    private suspend fun recordWrapBeforeKekRotation() {
        try {
            deviceKeyProvider.getDeviceKey()?.let { deviceKey -> dekVersionRecorder.recordCurrentWrap(deviceKey) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.e("Recording the DEK wrap failed", e, event = LogEvent.DEK_VERSION_RECORD_FAILED)
        }
    }

    /**
     * Removes dispense transactions already synced with the PMS when the server's
     * `allow_local_storage` flag is false (local persistence not permitted).
     *
     * Triggered from [fetchUserDetail] after the flag is persisted, so it reacts to the auth/me
     * response: a true → false change cleans up earlier synced transactions on the next dashboard
     * launch / refresh. Only **synced** transactions are deleted — unsynced ones are retained
     * until they sync (and are then deleted on the success ACK). When the flag is true this is a
     * no-op (everything is kept locally).
     */
    private suspend fun cleanupSyncedTransactionsIfNotAllowed() {
        if (preferenceHelper.isAllowLocalStorage()) {
            logger.d("allowLocalStorage=true — retaining synced transactions locally")
            return
        }
        // Only rows actually deleted go on DATA_PURGED, even if a later one fails.
        val purgedTxnIds = mutableListOf<Long>()
        try {
            val syncedTransactions = dispenseTxnDao.getSyncedDispenses()
            logger.d("allowLocalStorage=false — cleaning up ${syncedTransactions.size} synced transactions")

            syncedTransactions.forEach { txn ->
                val filesToDelete = mutableListOf<String>()
                DispenseBottleJson.decode(txn.bottlesJson).mapNotNull { it.barcodeImagePath }.forEach { filesToDelete.add(it) }
                filesToDelete.addAll(dispenseTxnDao.getTransactionDetailsImages(txn.txnId))
                ReasonCaseCodec.decodeEvidencePath(txn.reasonCasesJson)?.let { filesToDelete.add(it) }

                // Delete transaction (cascade deletes details)
                if (dispenseTxnDao.deleteTransaction(txn.txnId) > 0) purgedTxnIds.add(txn.txnId)

                filesToDelete.forEach { path ->
                    val file = File(path)
                    if (file.exists() && !file.delete()) {
                        logger.w("Failed to delete file for synced txn ${txn.txnId}: $path")
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.e("Error cleaning up synced transactions", e, event = LogEvent.TRANSACTION_PURGE_FAILED)
        } finally {
            if (purgedTxnIds.isNotEmpty()) {
                auditLogger.log(
                    DataPurged(
                        reason = PurgeReason.SYNCED_DATA_CLEANUP,
                        count = purgedTxnIds.size,
                        txnIds = purgedTxnIds.toList(),
                        unsyncedIds = emptyList()
                    )
                )
            }
        }
    }

    // One SERVER_CONFIG_CHANGED per value the server actually changed; most responses change nothing.
    private fun logServerConfigChange(setting: ServerSetting, old: Any?, new: Any?) {
        ServerConfigChanged.ifChanged(setting, old, new)?.let(auditLogger::log)
    }

    /** Resets the navigateToProfile flag after navigation. */
    fun resetNavigateToProfile() {
        _uiState.update { it.copy(navigateToProfile = false) }
    }

    /**
     * Stages a stock-count session for the chosen bucket. The StockBatchEntity is NOT
     * inserted here — it's created lazily on the first NDC scan inside
     * StockCountViewModel, so a user who enters the inventory screen and leaves
     * without scanning never produces an empty batch row.
     */
    fun createBatch(bucketId: String) {
        _uiState.update { it.copy(pendingStockCountBucketId = bucketId) }
    }

    fun clearPendingStockCountBucketId() {
        _uiState.update { it.copy(pendingStockCountBucketId = null) }
    }

}

/* ───────────────────────────── Mappers ───────────────────────────── */

/**
 * Reverse of [toUserEntity]: build a [UserDetail] from the locally-cached [UserEntity] plus
 * the terminals list from preferences. This is the mapper for the dashboard's single source
 * of truth (see [DashboardViewModel.observeUserDetail]) — every Room emission flows through it.
 * Fields not persisted locally (role, bucket, etc.) default to null and are refreshed when the
 * network call lands.
 */
private fun UserEntity.toUserDetail(
    terminals: List<Terminal>,
): UserDetail {
    val profile = UserProfile(
        fName = this.fName,
        lName = this.lName,
        email = this.email,
        phoneNumber = this.phoneNumber,
        avatarUrl = this.avatarUrl,
        isProfileCompleted = this.isProfileCompleted,
        pharmacyName = this.pharmacyName,
        pharmacyId = this.pharmacyId,
        userId = this.userId,
        isVerified = this.isVerified,
    )
    val settings = UserSettings(
        notificationsEnabled = this.notifications,
        language = this.language,
        timezone = this.timezone,
        country = this.country,
        state = this.state,
        terminals = terminals,
    )
    return UserDetail(profile = profile, settings = settings)
}

/**
 * Map API payload [UserDetail] to persistence [UserEntity].
 * Uses [jwtUserId] (from JWT) as the Room primary key; falls back to email if missing.
 */
private fun UserDetail.toUserEntity(jwtUserId: String?): UserEntity {
    val pk = jwtUserId ?: this.profile?.email.orEmpty()
    return UserEntity(
        userId = pk,
        email = this.profile?.email,
        fName = this.profile?.fName,
        lName = this.profile?.lName,
        phoneNumber = this.profile?.phoneNumber,
        avatarUrl = this.profile?.avatarUrl,
        role = this.profile?.role,
        isVerified = this.profile?.isVerified ?: false,
        isProfileCompleted = this.profile?.isProfileCompleted,
        pharmacyName = this.profile?.pharmacyName,
        pharmacyId = this.profile?.pharmacyId,
        language = this.settings?.language,
        timezone = this.settings?.timezone,
        notifications = this.settings?.notificationsEnabled,
        country = this.settings?.country,
        state = this.settings?.state,
        createdAt = System.currentTimeMillis(),
        isHl7Enable = this.settings?.isPMSIntegrated ?: false
    )
}
