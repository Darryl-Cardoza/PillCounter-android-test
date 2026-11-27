package com.dispensesure.retail.feature.dashboard.presentation

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavController
import com.dispensesure.retail.R
import com.dispensesure.retail.core.audit.model.CertPinChoice
import com.dispensesure.retail.core.region.LocalRegion
import com.dispensesure.retail.core.tourguide.BUCKET_STEP_ID
import com.dispensesure.retail.core.tourguide.FtueController
import com.dispensesure.retail.core.tourguide.INV_REASON_STEP_ID
import com.dispensesure.retail.core.tourguide.NOTE_STEP_ID
import com.dispensesure.retail.core.tourguide.REASON_STEP_ID
import com.dispensesure.retail.core.tourguide.TourGuideOverlay
import com.dispensesure.retail.core.tourguide.TourDialogHost
import com.dispensesure.retail.core.tourguide.TourSection
import com.dispensesure.retail.core.tourguide.tourTarget
import com.dispensesure.retail.core.tourguide.TourGuidePrefs
import com.dispensesure.retail.core.tourguide.TutorialData
import com.dispensesure.retail.core.utils.common.UserInterfaceUtils
import com.dispensesure.retail.core.utils.common.UserInterfaceUtils.CommonDialog
import com.dispensesure.retail.core.utils.common.UserInterfaceUtils.CommonSingleSelectDialog
import com.dispensesure.retail.core.utils.common.UserInterfaceUtils.SingleSelectDialogContent
import com.dispensesure.retail.core.utils.common.UserInterfaceUtils.showToast
import com.dispensesure.retail.core.utils.compose.GlobalLoadingOverlay
import com.dispensesure.retail.core.utils.logger.AppLogger
import com.dispensesure.retail.core.utils.preference.PreferenceHelper
import com.dispensesure.retail.feature.dashboard.domain.model.KpiFilter
import com.dispensesure.retail.feature.dashboard.presentation.model.DashboardVariantParams
import com.dispensesure.retail.feature.dashboard.presentation.variant.DashboardLandscapeLayout
import com.dispensesure.retail.feature.dashboard.presentation.variant.DashboardPortraitLayout
import com.dispensesure.retail.feature.dashboard.presentation.viewmodel.DashboardViewModel
import com.dispensesure.retail.feature.settings.presentation.viewmodel.MainActivityViewModel
import com.dispensesure.retail.navigation.AUTH_GRAPH_ROUTE
import com.dispensesure.retail.navigation.Screen

private val logger = AppLogger("DashboardScreen")

/**
 * Dashboard screen entry point.
 *
 * Acts as a thin dispatcher:
 *  - Collects state from [DashboardViewModel]
 *  - Owns global side-effects (back-press → exit dialog, profile redirect, logout, batch-created nav,
 *    HL7 start once terminal info is loaded)
 *  - Selects a layout by orientation; form factor only sets its compact flag
 *
 * The two layouts (landscape, portrait) live under [com.dispensesure.retail.feature.dashboard.presentation.variant] and
 * both accept the same [DashboardVariantParams]. This enforces "same data, different placement"
 * at the type level.
 *
 * Layout selection uses [UserInterfaceUtils.isLandscape]; [UserInterfaceUtils.isTablet]
 * (smallest-width ≥600dp) sets `compact`. This avoids pulling in the material3-window-size-class
 * artifact for what is, in practice, a binary form-factor decision.
 */
@Composable
fun DashboardScreen(
    navController: NavController,
    viewModel: DashboardViewModel = hiltViewModel(),
    mainActivityViewModel: MainActivityViewModel = hiltViewModel(),
) {
    var showLogoutDialog by remember { mutableStateOf(false) }

    val context = LocalContext.current
    val activity = context as? Activity
    val preferenceHelper = remember { PreferenceHelper(context) }

    // The shared, app-wide FTUE state (not a `remember`ed instance) — it must survive
    // navigating away to the dispense flow, which disposes this whole composable.
    val tourState = FtueController.state
    // The Add Note and reason steps belong to dialogs on other screens; if that screen already closed
    // there is nothing to show here, so move past the step.
    LaunchedEffect(tourState.isActive, tourState.currentStep?.id) {
        val id = tourState.currentStep?.id
        if (tourState.isActive && (id == NOTE_STEP_ID || id == REASON_STEP_ID || id == "s_note" || id == INV_REASON_STEP_ID)) tourState.advanceIfCurrent(id)
    }
    // Read each composition, not remembered: right after login this can still be 0, and a
    // stale 0 would mark (and look up) the wrong user's flag. 0 means no user yet.
    val localId = preferenceHelper.getLocalId()
    // Offer the tour once per user; answering either way counts as seen.
    var showTourOffer by remember(localId) {
        mutableStateOf(localId != 0L && !TourGuidePrefs.hasSeen(context, localId) && !tourState.isActive)
    }

    BackHandler(enabled = true) {
        showLogoutDialog = true
    }

    val uiState by viewModel.uiState.collectAsState()
    val connected by viewModel.isConnected.collectAsState()
    val pmsCertMismatch by viewModel.pmsCertMismatch.collectAsState()
    val terminalInfoLoaded by viewModel.terminalInfoLoaded.collectAsState()

    // Refresh the top-bar terminal whenever the dashboard resumes — e.g. after
    // returning from Profile, which persists a terminal change to preferences but
    // can't update this screen's state directly.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshTerminalsFromPrefs()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(terminalInfoLoaded) {
        if (terminalInfoLoaded) {
            mainActivityViewModel.startHl7AfterTerminalLoaded()
        }
    }

    LaunchedEffect(uiState.navigateToProfile) {
        val isProfileChecked = preferenceHelper.isProfileChecked()

        if (!isProfileChecked) {
            if (uiState.navigateToProfile && !preferenceHelper.isDoNotAskAgain()) {
                logger.d("Navigating to Profile screen")
                navController.navigate(Screen.Profile.route)
                viewModel.resetNavigateToProfile()
                preferenceHelper.setProfileChecked(true)
            }
        } else {
            logger.d("Profile check already completed, not navigating.")
        }
    }
    LaunchedEffect(uiState.logoutUser) {
        if (uiState.logoutUser) {
            showToast(context, R.string.session_expired, keepUntilShown = true)
            navController.navigate(AUTH_GRAPH_ROUTE) {
                popUpTo(0) { inclusive = true }
            }
        }
    }

    // Inventory quick action: bucket selected but no StockBatchEntity yet — the batch is
    // created on the first NDC scan inside StockCountViewModel. Routes to the
    // new Batch Stock Count panel (Screen.StockCount), NOT the legacy DispenseFlow.
    LaunchedEffect(uiState.pendingStockCountBucketId) {
        uiState.pendingStockCountBucketId?.let { bucketId ->
            navController.navigate(Screen.StockCount.createRoute(bucketId = bucketId))
            viewModel.clearPendingStockCountBucketId()
        }
    }

    // Inventory Quick Action goes straight to bucket-select: clicking Inventory always
    // creates a new batch. (Resume-last is reachable from elsewhere if needed.)
    var showBucketSelectDialog by remember { mutableStateOf(false) }

    // When HL7 is disabled from the portal, tapping a partial dispense row in
    // Today's Queue can't resume the PMS-initiated transaction — block it with
    // an informational dialog instead of navigating into the flow.
    var showEnableHl7Dialog by remember { mutableStateOf(false) }

    // ── Build the params bag shared by every variant ──
    // Lambdas are remembered so [DashboardVariantParams] is referentially stable across
    // recompositions — variants and their LazyColumn rows can skip re-render when only
    // `uiState` / `isPmsConnected` change.
    val onKpiFilterTapped = remember(viewModel) { viewModel::onKpiFilterTapped }
    val onDisabledKpiFilterTapped = remember(context) {
        { _: KpiFilter -> showToast(context, R.string.standalone_kpi_disabled_message) }
    }
    val onTabSelected = remember(viewModel) { viewModel::onTabSelected }
    val onTabVisible = remember(viewModel) { viewModel::onTabVisible }
    val onDispenseQuickAction = remember(navController) {
        {
            navController.navigate(
                Screen.DispenseFlow.createRoute()
            )
        }
    }
    val loggedInRegion = LocalRegion.current
    val onInventoryQuickAction = remember(loggedInRegion, navController) {
        {
            // Canada has no buckets: open stock count straight away.
            if (loggedInRegion.showsBucket) showBucketSelectDialog = true
            else navController.navigate(Screen.StockCount.createRoute())
        }
    }
    val onRecentDispenseClick = remember(navController) {
        { txnId: Long ->
            navController.navigate(Screen.HistoryDetail.createRoute(txnId))
        }
    }
    val onRecentBatchClick = remember(navController) {
        { batchId: Long ->
            navController.navigate(Screen.BatchHistoryDetail.createRoute(batchId))
        }
    }
    val onQueueDispenseClick = remember(viewModel, navController) {
        { txnId: Long ->
            if (!viewModel.isHl7Enabled()) {
                showEnableHl7Dialog = true
            } else {
                navController.navigate(
                    Screen.DispenseFlow.createRoute(
                        txnId = txnId,
                        fromQueue = true,
                    )
                )
            }
        }
    }
    val onQueueInventoryClick = remember(navController) {
        { batchId: Long ->
            navController.navigate(Screen.StockCount.createRoute(batchId))
        }
    }

    val params = DashboardVariantParams(
        uiState = uiState,
        isPmsConnected = connected,
        isHl7Enabled = viewModel.isHl7Enabled(),
        navController = navController,
        onKpiFilterTapped = onKpiFilterTapped,
        disabledKpiFilters = uiState.disabledKpiFilters,
        onDisabledKpiFilterTapped = onDisabledKpiFilterTapped,
        onTabSelected = onTabSelected,
        onDispenseQuickAction = onDispenseQuickAction,
        onInventoryQuickAction = onInventoryQuickAction,
        onRecentDispenseClick = onRecentDispenseClick,
        onRecentBatchClick = onRecentBatchClick,
        onQueueDispenseClick = onQueueDispenseClick,
        onQueueInventoryClick = onQueueInventoryClick,
        onTabVisible = onTabVisible,
        tourState = tourState,
    )

    val inTourBucketStep = tourState.isActive && tourState.currentStep?.id == BUCKET_STEP_ID
    if (showBucketSelectDialog || inTourBucketStep) {
        val bucketList = viewModel.getBucketList()
        // Default the selection to "Normal" (case-insensitive); fall back to the
        // first bucket if there's no Normal. This is the expected default rather
        // than leaving it unselected or landing on an arbitrary bucket (340B).
        val defaultBucketIndex = bucketList
            .indexOfFirst { it.equals("Normal", ignoreCase = true) }
            .let { if (it >= 0) it else if (bucketList.isNotEmpty()) 0 else null }

        if (inTourBucketStep) {
            // Tour: the dialog is shown but not interactive; Next picks the default bucket.
            // The batch itself is created on the first demo scan, under the TUTORIAL bucket.
            TourDialogHost(
                state = tourState,
                onNext = {
                    viewModel.createBatch(defaultBucketIndex?.let { bucketList[it] } ?: TutorialData.BUCKET)
                    showBucketSelectDialog = false
                },
            ) {
                SingleSelectDialogContent(
                    title = stringResource(R.string.select_bucket),
                    options = bucketList,
                    selectedIndex = defaultBucketIndex,
                    onCancel = {},
                    onOk = {},
                    distanceBetweenOptions = 2.dp,
                    modifier = Modifier.tourTarget(tourState, "select_bucket"),
                )
            }
        } else {
            CommonSingleSelectDialog(
                title = stringResource(R.string.select_bucket),
                options = bucketList,
                selectedIndex = defaultBucketIndex,
                onCancel = { showBucketSelectDialog = false },
                onOk = { index ->
                    if (index in bucketList.indices) {
                        viewModel.createBatch(bucketList[index])
                    }
                    showBucketSelectDialog = false
                },
                distanceBetweenOptions = 2.dp,
            )
        }
    }

    // ── Dispatch to the right layout ──
    val isCompactScreen = !UserInterfaceUtils.isTablet()

    Box(modifier = Modifier.fillMaxSize()) {
        if (UserInterfaceUtils.isLandscape()) {
            DashboardLandscapeLayout(params, compact = isCompactScreen)
        } else {
            DashboardPortraitLayout(params, compact = isCompactScreen)
        }

        // The bucket step is drawn by its own dialog window (TourDialogHost).
        if (tourState.currentStep?.id != BUCKET_STEP_ID) {
            TourGuideOverlay(
                state = tourState,
                modifier = Modifier.fillMaxSize(),
                onNext = {
                    when (tourState.currentStep?.id) {
                        "d_card" -> onDispenseQuickAction()
                        // Without a bucket step, the stock-count card opens stock count itself.
                        "s_card" -> if (!loggedInRegion.showsBucket) navController.navigate(Screen.StockCount.createRoute())
                    }
                },
            )
        }
    }

    val isSessionLocked by viewModel.isSessionLocked.collectAsState()
    val isLockPending by viewModel.isLockPending.collectAsState()
    if (shouldShowTourOffer(showTourOffer, isSessionLocked || isLockPending)) {
        CommonDialog(
            message = stringResource(R.string.tour_offer_message),
            confirmText = stringResource(R.string.tour_offer_start),
            cancelText = stringResource(R.string.tour_offer_not_now),
            onConfirm = {
                TourGuidePrefs.markSeen(context, localId)
                showTourOffer = false
                FtueController.start(
                    TourSection.entries,
                    viewModel.isHl7Enabled(),
                    preferenceHelper.getShowNotesDialogSetting(),
                    bucketsEnabled = loggedInRegion.showsBucket,
                )
            },
            onCancel = {
                TourGuidePrefs.markSeen(context, localId)
                showTourOffer = false
            },
        )
    }

    if (showLogoutDialog) {
        CommonDialog(
            message = stringResource(R.string.exit_text),
            confirmText = stringResource(R.string.yes),
            cancelText = stringResource(R.string.no),
            onConfirm = {
                showLogoutDialog = false
                activity?.finishAffinity()
            },
            onCancel = { showLogoutDialog = false },
        )
    }

    if (showEnableHl7Dialog) {
        CommonDialog(
            message = stringResource(R.string.please_enable_hl7_message),
            confirmText = stringResource(R.string.ok),
            cancelText = "",
            onConfirm = { showEnableHl7Dialog = false },
            onCancel = { showEnableHl7Dialog = false },
            isSingleButton = true,
        )
    }

    if (pmsCertMismatch) {
        CommonDialog(
            message = stringResource(R.string.pms_cert_mismatch_message),
            confirmText = stringResource(R.string.pms_cert_mismatch_confirm),
            cancelText = stringResource(R.string.cancel),
            onConfirm = { if (!viewModel.clearPmsCertPin(CertPinChoice.CONFIRM)) showToast(context, R.string.error_generic) },
            onCancel = {
                viewModel.clearPmsCertPin(CertPinChoice.CANCEL)
                viewModel.dismissPmsCertMismatch()
            }
        )
    }

    GlobalLoadingOverlay(isVisible = uiState.isLoadingQueue)
}

internal fun shouldShowTourOffer(pending: Boolean, locked: Boolean) = pending && !locked
