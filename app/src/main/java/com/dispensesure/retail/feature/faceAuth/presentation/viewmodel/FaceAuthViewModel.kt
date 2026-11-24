package com.dispensesure.retail.feature.faceAuth.presentation.viewmodel

import android.content.Context
import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import androidx.lifecycle.viewModelScope
import com.dispensesure.retail.core.audit.AuditLogger
import com.dispensesure.retail.core.audit.model.FaceProfileDeleted
import com.dispensesure.retail.core.audit.model.FaceProfileEnrolled
import com.dispensesure.retail.core.audit.model.FaceProfileStatusChanged
import com.dispensesure.retail.core.audit.model.FaceVerified
import com.dispensesure.retail.core.audit.model.FaceVerifyFailed
import com.dispensesure.retail.core.audit.model.FaceVerifySkipped
import com.dispensesure.retail.core.audit.model.roundedMatchScore
import com.dispensesure.retail.core.faceAuth.data.FaceProfileRepository
import com.dispensesure.retail.core.faceAuth.logic.AutoCaptureController
import com.dispensesure.retail.core.faceAuth.logic.FaceEngine
import com.dispensesure.retail.core.faceAuth.logic.FaceMatcher
import com.dispensesure.retail.core.faceAuth.logic.FaceQualityGate
import com.dispensesure.retail.core.faceAuth.logic.FaceTrackContinuityGate
import com.dispensesure.retail.core.faceAuth.logic.SessionLockController
import com.dispensesure.retail.core.faceAuth.model.FaceCaptureAngle
import com.dispensesure.retail.core.faceAuth.model.FaceGuidance
import com.dispensesure.retail.core.room.dao.UserDao
import com.dispensesure.retail.core.room.models.FaceProfileEntity
import com.dispensesure.retail.core.utils.logger.AppLogger
import com.dispensesure.retail.core.utils.logger.LogEvent
import com.dispensesure.retail.core.utils.preference.PreferenceHelper
import com.dispensesure.retail.feature.faceAuth.domain.model.RegistrationState
import com.dispensesure.retail.feature.faceAuth.domain.model.VerifyState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Production [FaceAuthViewModel.sessionEmailProvider] implementation: reads the
 * logged-in operator's account email via [PreferenceHelper.getLocalId] + [UserDao].
 *
 * @param preferenceHelper Source of the current session's `localId`.
 * @param userDao Source of the [com.dispensesure.retail.core.room.models.UserEntity] for that id.
 */
class SessionEmailProvider @Inject constructor(
    private val preferenceHelper: PreferenceHelper,
    private val userDao: UserDao
) {
    /**
     * Reads the current session's plaintext email.
     *
     * @return The session's plaintext email, or null if no user is resolvable.
     *
     * Example Usage:
     * val email = sessionEmailProvider()
     */
    suspend operator fun invoke(): String? {
        val localId = preferenceHelper.getLocalId()
        if (localId <= 0) return null
        return userDao.getByLocalId(localId)?.email
    }
}

/**
 * Drives the Face Recognition registration, list, and verify flows.
 *
 * Description:
 * Orchestrates [FaceEngine] (detect/embed) and [FaceProfileRepository]
 * (Room storage), applying the same quality-gate and matching thresholds
 * `standalone_face_tf.py` uses.
 *
 * What it does:
 * - Registration: [startRegistration] resets state, [startAutoCapture] runs the
 *   automatic best-frame-per-angle loop against a live camera stream, and the
 *   profile is persisted as soon as the last angle commits.
 * - List: [profiles] is a live view of every enrolled profile for the Quick Access
 *   Users screen; [setProfileEnabled] and [deleteProfile] back its toggle/delete actions.
 * - Verify: [startVerify] resets state, [startAutoVerify] watches a live stream and
 *   runs the detect+embed+identify pass on its own.
 */
@HiltViewModel
class FaceAuthViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val faceEngine: FaceEngine,
    private val faceProfileRepository: FaceProfileRepository,
    private val sessionEmailProvider: SessionEmailProvider,
    private val faceQualityGate: FaceQualityGate,
    private val autoCaptureController: AutoCaptureController,
    private val sessionLockController: SessionLockController,
    private val preferenceHelper: PreferenceHelper,
    // One per enrollment, not per angle.
    private val trackGate: FaceTrackContinuityGate,
    private val auditLogger: AuditLogger
) : ViewModel() {

    private val logger = AppLogger.create<FaceAuthViewModel>()

    /** App-wide session lock state, so flow UI (e.g. the ID-scan sheet) can yield to the overlay. */
    val isSessionLocked: StateFlow<Boolean> = sessionLockController.isLocked

    /** Server's is_facelock_enabled. When false the lock overlay offers Skip Verify. */
    val isFaceLockEnabled: StateFlow<Boolean> = sessionLockController.isFaceLockEnabled

    /** Voiceover setting for the step-title chip — same preference the dispense flow reads. */
    val isVoiceoverEnabled: Boolean
        get() = preferenceHelper.isSoundOverride()

    /**
     * Resets the idle-lock clock. Needed by UI in a dialog window (bottom
     * sheets): its touches never reach the activity's dispatchTouchEvent, so
     * without this the session would lock mid-interaction.
     */
    fun onSessionActivity() = sessionLockController.onUserActivity()

    private val _registrationState = MutableStateFlow<RegistrationState>(RegistrationState.Idle)
    val registrationState: StateFlow<RegistrationState> = _registrationState.asStateFlow()

    private val _verifyState = MutableStateFlow<VerifyState>(VerifyState.Idle)
    val verifyState: StateFlow<VerifyState> = _verifyState.asStateFlow()

    val profiles: StateFlow<List<FaceProfileEntity>> = faceProfileRepository.observeProfiles()
        .catch { e -> logger.e("Observing face profiles failed", e, event = LogEvent.FACE_VERIFY_FAILED) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private var pendingFirstName: String = ""
    private var pendingLastName: String = ""

    // Set when the user enrolls past the "already on file" warning; recorded on FACE_PROFILE_ENROLLED.
    private var duplicateWarningOverridden = false
    private val capturedEmbeddings = mutableMapOf<FaceCaptureAngle, FloatArray>()
    private var pendingFrontBitmap: Bitmap? = null

    // This user's own "straight" reading, kept for the rest of the enrollment.
    private var baselineYaw: Float = 0f

    private var autoCaptureJob: Job? = null
    private var autoCaptureFrames: Flow<Bitmap>? = null
    private var autoCaptureIsFrontCamera: Boolean = true

    /**
     * Begins a new registration: resets any prior capture progress.
     *
     * @param firstName Typed at the "What's your name?" step.
     * @param lastName Typed at the "What's your name?" step.
     */
    fun startRegistration(firstName: String, lastName: String) {
        pendingFirstName = firstName
        pendingLastName = lastName
        duplicateWarningOverridden = false
        clearCaptureProgress()
        autoCaptureJob?.cancel()
        autoCaptureFrames = null
        _registrationState.value = RegistrationState.Capturing(FaceCaptureAngle.FRONT, 0)
    }

    /**
     * Starts (or restarts, e.g. after a camera flip) the automatic capture loop
     * for whichever angles haven't been captured yet.
     *
     * @param frames A live bitmap stream from the registration screen's camera.
     * @param isFrontCamera Whether [frames] comes from the front camera.
     *
     * Example Usage:
     * viewModel.startAutoCapture(cameraHelper.frameFlow.map { imageProxyToBitmap(it) }, isFrontCamera = true)
     */
    fun startAutoCapture(frames: Flow<Bitmap>, isFrontCamera: Boolean) {
        autoCaptureFrames = frames
        autoCaptureIsFrontCamera = isFrontCamera
        resumeAutoCapture()
    }

    /** (Re)starts the auto-capture loop from the first angle not yet in [capturedEmbeddings], cancelling any stale in-flight angle. */
    private fun resumeAutoCapture() {
        val frames = autoCaptureFrames ?: return
        autoCaptureJob?.cancel()
        // The duplicate dialog, a camera flip and the unlock rebind all stop the frame
        // loop for seconds. Nothing observed the track meanwhile, so the box from before
        // the gap is no longer something the next frame can be judged against.
        trackGate.dropLastRect()
        autoCaptureJob = viewModelScope.launch {
            try {
                // Outer loop so a broken track can restart without cancelling this job.
                scan@ while (true) {
                    for (angle in FaceCaptureAngle.entries) {
                        if (capturedEmbeddings.containsKey(angle)) continue
                        autoCaptureController.run(
                            angle, frames, autoCaptureIsFrontCamera, baselineYaw, trackGate
                        ).collect { event ->
                            when (event) {
                                is AutoCaptureController.CaptureEvent.Guidance ->
                                    _registrationState.value =
                                        RegistrationState.Capturing(angle, capturedEmbeddings.size, event.guidance)

                                is AutoCaptureController.CaptureEvent.Committed ->
                                    // Advance the shown angle immediately — staying on the finished
                                    // one left its prompt up until the next angle's first Guidance.
                                    onAngleCaptured(angle, event.embedding, event.bitmap, event.steadyYaw)

                                AutoCaptureController.CaptureEvent.TrackBroken -> Unit // handled below
                            }
                        }
                        // Already enrolled — wait for the user's answer.
                        if (_registrationState.value is RegistrationState.DuplicateWarning) return@launch
                        if (trackGate.isBroken) {
                            clearCaptureProgress()
                            _registrationState.value = RegistrationState.Capturing(
                                FaceCaptureAngle.FRONT, 0, FaceGuidance.SAME_PERSON_REQUIRED
                            )
                            // The restarted FRONT step's first guidance lands ~150ms later and
                            // would replace this before anyone could read it — or hear it spoken.
                            delay(TRACK_BROKEN_NOTICE_MS)
                            continue@scan
                        }
                    }
                    return@launch
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.e("Auto-capture loop failed", e, event = LogEvent.FACE_CAPTURE_FAILED)
                _registrationState.value = RegistrationState.Failed
            }
        }
    }

    /** Drops everything captured so far, so the face scan can start from FRONT. The typed name is kept. */
    private fun clearCaptureProgress() {
        capturedEmbeddings.clear()
        baselineYaw = 0f
        pendingFrontBitmap = null
        trackGate.reset()
    }

    /**
     * Records one captured angle. The FRONT step also sets this enrollment's baseline
     * yaw, which every later pose is measured against, and arms the track gate.
     *
     * @param angle Which Scan Face step was just won.
     * @param embedding That frame's 128-float embedding.
     * @param bitmap That frame, kept as the profile photo when it is the FRONT step.
     * @param steadyYaw That step's mirrored yaw, already averaged over its passing frames.
     */
    private suspend fun onAngleCaptured(
        angle: FaceCaptureAngle,
        embedding: FloatArray,
        bitmap: Bitmap,
        steadyYaw: Float
    ) {
        capturedEmbeddings[angle] = embedding
        if (angle == FaceCaptureAngle.FRONT) {
            pendingFrontBitmap = bitmap
            // Averaged over the frames that passed, and already mirrored. A single
            // frame can sit anywhere in FRONT's ±0.12 band, which would then skew
            // both tilts in opposite directions for the rest of the enrollment.
            baselineYaw = steadyYaw
            trackGate.arm()

            val existing = faceProfileRepository.findExistingMatch(embedding)
            if (existing != null) {
                _registrationState.value = RegistrationState.DuplicateWarning(
                    existing.firstName, existing.lastName, capturedEmbeddings.size
                )
                return
            }
        }
        val pending = nextPendingAngle()
        _registrationState.value = RegistrationState.Capturing(pending ?: angle, capturedEmbeddings.size)
        // Every angle is in — persist here, not from the UI, so leaving the screen
        // mid-animation can't strand a finished scan.
        if (pending == null) finishRegistration()
    }

    /**
     * Resumes an enrollment the duplicate warning paused. The user was told this
     * face is already on file and chose to enroll it again anyway.
     */
    fun continueAfterDuplicateWarning() {
        if (_registrationState.value !is RegistrationState.DuplicateWarning) return
        duplicateWarningOverridden = true
        _registrationState.value = RegistrationState.Capturing(
            nextPendingAngle() ?: FaceCaptureAngle.FRONT,
            capturedEmbeddings.size
        )
        resumeAutoCapture()
    }

    /** The first angle not yet captured, or null once all are done. */
    private fun nextPendingAngle(): FaceCaptureAngle? =
        FaceCaptureAngle.entries.firstOrNull { it !in capturedEmbeddings }

    /** Guards [finishRegistration] against double-taps while the async insert is still running. */
    private var finishInFlight = false

    /** Persists the profile; called from [onAngleCaptured] once the last angle commits. */
    private fun finishRegistration() {
        if (finishInFlight || _registrationState.value is RegistrationState.Enrolled) return
        finishInFlight = true
        viewModelScope.launch {
            try {
                val email = sessionEmailProvider()
                val faceImagePath = pendingFrontBitmap?.let { saveFaceImage(it) }
                val faceProfileId = faceProfileRepository.registerProfile(
                    firstName = pendingFirstName,
                    lastName = pendingLastName,
                    email = email,
                    embeddingsByAngle = capturedEmbeddings.toMap(),
                    now = System.currentTimeMillis(),
                    faceImagePath = faceImagePath
                )
                auditLogger.log(
                    FaceProfileEnrolled(
                        faceProfileId = faceProfileId,
                        firstName = pendingFirstName,
                        lastName = pendingLastName,
                        enrolledByEmail = email,
                        duplicateWarningOverridden = duplicateWarningOverridden
                    )
                )
                _registrationState.value = RegistrationState.Enrolled
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Persisting is automatic now, so without this a throw would take the app
                // down with every angle captured and nothing saved.
                logger.e("Failed to persist face profile registration", e, event = LogEvent.FACE_REGISTER_FAILED)
                _registrationState.value = RegistrationState.Failed
            } finally {
                finishInFlight = false
            }
        }
    }

    /** Retries the save after [RegistrationState.Failed]. The captured angles are still held. */
    fun retryFinishRegistration() {
        if (_registrationState.value is RegistrationState.Failed) finishRegistration()
    }

    /**
     * Saves a face bitmap to internal storage as a JPEG.
     *
     * Description:
     * Writes the bitmap to `<filesDir>/faces/face_<timestamp>.jpg`. Creates the
     * `faces/` directory if it does not exist.
     *
     * What it does:
     * - Resolves the `faces/` directory under `context.filesDir`.
     * - Creates it if absent.
     * - Compresses the bitmap to JPEG at 90% quality.
     * - Returns the absolute path of the written file, or null on failure.
     *
     * @param bitmap The face bitmap to persist.
     * @return Absolute path of the saved JPEG, or null if the write failed.
     *
     * Example Usage:
     * val path = saveFaceImage(pendingFrontBitmap ?: return)
     */
    private fun saveFaceImage(bitmap: Bitmap): String? {
        return try {
            val dir = java.io.File(context.filesDir, "faces")
            dir.mkdirs()
            val file = java.io.File(dir, "face_${System.currentTimeMillis()}.jpg")
            file.outputStream().use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
            }
            file.absolutePath
        } catch (e: Exception) {
            logger.e("saveFaceImage() failed to write face capture to disk", e, event = LogEvent.FACE_CAPTURE_FAILED)
            null
        }
    }

    /**
     * Toggles a profile's Quick Access Users list switch.
     *
     * @param profile The profile row being toggled.
     * @param enabled New enabled state.
     */
    fun setProfileEnabled(profile: FaceProfileEntity, enabled: Boolean) {
        viewModelScope.launch {
            try {
                faceProfileRepository.setEnabled(profile, enabled)
                // Turning off the last enabled profile releases the lock (SessionLockController).
                val lockReleased = !enabled && profiles.value.none { it.id != profile.id && it.isEnabled }
                auditLogger.log(
                    FaceProfileStatusChanged(
                        faceProfileId = profile.id,
                        oldEnabled = profile.isEnabled,
                        newEnabled = enabled,
                        lockReleased = lockReleased
                    )
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.e("Failed to toggle profile enabled state (profileId=${profile.id})", e, event = LogEvent.FACE_VERIFY_FAILED)
            }
        }
    }

    /**
     * Deletes an enrolled profile and its saved face image file.
     *
     * @param profile The profile to remove.
     */
    fun deleteProfile(profile: FaceProfileEntity) {
        viewModelScope.launch {
            try {
                profile.faceImagePath?.let { path -> java.io.File(path).delete() }
                faceProfileRepository.deleteProfile(profile)
                auditLogger.log(
                    FaceProfileDeleted(
                        faceProfileId = profile.id,
                        firstName = profile.firstName,
                        lastName = profile.lastName,
                        deletedByEmail = sessionEmailProvider()
                    )
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.e("Failed to delete profile (profileId=${profile.id})", e, event = LogEvent.FACE_DELETE_FAILED)
            }
        }
    }

    private var autoVerifyJob: Job? = null

    /** Resets verify state before a new verify attempt. */
    fun startVerify() {
        _verifyState.value = VerifyState.Scanning
        autoVerifyJob?.cancel()
    }

    /**
     * Watches a live frame stream and automatically attempts a verify once a
     * frame clears the same detect + quality-gate checks registration uses —
     * no tap required. Runs in [viewModelScope]; the lock overlay calls
     * [stopAutoVerify] when it leaves composition.
     *
     * @param frames A live bitmap stream from the verify/lock screen's camera.
     *
     * Example Usage:
     * viewModel.startAutoVerify(cameraHelper.frameFlow.map { it.toBitmap() })
     */
    fun startAutoVerify(frames: Flow<Bitmap>) {
        autoVerifyJob?.cancel()
        autoVerifyJob = viewModelScope.launch {
            try {
                // 0L, not Long.MIN_VALUE: `now - lastProcessedAt` below overflows a signed Long
                // when lastProcessedAt starts at MIN_VALUE, wrapping to a huge negative number
                // that's always < the interval — every frame was silently dropped, forever.
                var lastProcessedAt = 0L
                var frameErrorLogged = false
                frames.collect { bitmap ->
                    // A prior frame in this same loop (or a concurrent manual tap) may have
                    // already landed on a result — stop attempting once we're no longer Scanning,
                    // so this background loop can't flip Matched/NotRecognized back and forth
                    // while the user is looking at a result screen.
                    if (_verifyState.value !is VerifyState.Scanning) return@collect

                    val now = System.currentTimeMillis()
                    if (now - lastProcessedAt < AUTO_VERIFY_FRAME_INTERVAL_MS) return@collect
                    lastProcessedAt = now

                    // One bad frame must not end the loop and leave the lock on Scanning.
                    try {
                        val face = faceEngine.detectPrimary(bitmap) ?: return@collect
                        if (faceQualityGate.evaluate(bitmap, face) != null) return@collect

                        runVerify(bitmap) // suspends here, so no two attempts ever overlap
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        // Logged once per loop: frames arrive every 150ms and would flood the log.
                        if (!frameErrorLogged) {
                            frameErrorLogged = true
                            logger.e("Auto-verify frame failed; continuing with next frame", e, event = LogEvent.FACE_VERIFY_FAILED)
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.e("Auto-verify loop failed", e, event = LogEvent.FACE_VERIFY_FAILED)
            }
        }
    }

    /** Cancels the auto-verify loop; the frame stream backing it is gone once the lock overlay is dismissed. */
    fun stopAutoVerify() {
        autoVerifyJob?.cancel()
        autoVerifyJob = null
    }

    /**
     * Bypasses face verification (only offered when face lock is disabled): audits the skip,
     * clears the previous operator, then unlocks. No operator is set, so the name falls back
     * to the logged-in account.
     */
    fun skipVerify() {
        // The button is hidden when face lock is on; this stops any other caller unlocking anyway.
        if (sessionLockController.isFaceLockEnabled.value) return
        auditLogger.log(FaceVerifySkipped(previousOperatorProfileId = sessionLockController.previousOperatorProfileId))
        sessionLockController.clearPreviousOperator()
        sessionLockController.unlock()
    }

    private suspend fun runVerify(bitmap: Bitmap) {
        val face = faceEngine.detectPrimary(bitmap) ?: return // stay in Scanning; mockup keeps showing the placement prompt

        val probe = faceEngine.embed(bitmap, face)
        val result = FaceMatcher.identify(probe, faceProfileRepository.loadGallery())

        val matchedId = result.faceProfileId
        if (matchedId == null) {
            auditLogger.log(FaceVerifyFailed(bestScore = roundedMatchScore(result.bestScore)))
            _verifyState.value = VerifyState.NotRecognized
            return
        }
        auditLogger.log(
            FaceVerified(
                faceProfileId = matchedId,
                matchScore = roundedMatchScore(result.bestScore),
                previousOperatorProfileId = sessionLockController.previousOperatorProfileId
            )
        )
        faceProfileRepository.markUsed(matchedId, System.currentTimeMillis())
        // Who the app reports as the operator until this session locks again.
        sessionLockController.onFaceVerified(matchedId)
        val matchedProfile = faceProfileRepository.getProfile(matchedId)
        _verifyState.value = if (matchedProfile != null) {
            VerifyState.Matched(matchedProfile.firstName, matchedProfile.lastName)
        } else {
            VerifyState.NotRecognized
        }
    }

    companion object {
        /** Minimum spacing between auto-verify attempts — keeps it off the full camera frame rate. */
        private const val AUTO_VERIFY_FRAME_INTERVAL_MS = 150L

        /** How long the broken-track notice is held before the restarted scan may overwrite it. */
        private const val TRACK_BROKEN_NOTICE_MS = 2_000L
    }
}
