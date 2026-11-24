package com.dispensesure.retail.core.faceAuth.logic

import android.content.SharedPreferences
import com.dispensesure.retail.core.audit.AuditLogger
import com.dispensesure.retail.core.audit.model.ScreenLockReason
import com.dispensesure.retail.core.audit.model.ScreenLocked
import com.dispensesure.retail.core.faceAuth.data.FaceProfileRepository
import com.dispensesure.retail.core.room.models.FaceProfileEntity
import com.dispensesure.retail.core.utils.preference.PreferenceHelper
import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import io.mockk.verifyOrder
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Covers the lock/unlock contract [com.dispensesure.retail.MainActivity] drives:
 * the post-login `startOnScan` path and the fresh-launch re-arm.
 *
 * Fixtures keep `getFaceLockTimeoutMinutes` well above the test's lifetime so the
 * controller's 1s idle tick can never fire mid-assertion, and keep
 * `hasEnabledFaceProfile` consistent with the mocked profile list so the eagerly
 * shared `hasEnabledProfile` flow cannot race the synchronous lock calls.
 */
class SessionLockControllerTest {

    private val auditLogger = mockk<AuditLogger>(relaxed = true)

    private fun controller(
        hasEnabledProfile: Boolean,
        isLoggedIn: Boolean = false,
        faceLockEnabled: Boolean = true,
        timeoutMinutes: Int = 60
    ): SessionLockController {
        val preferenceHelper = mockk<PreferenceHelper>(relaxed = true) {
            every { isUserLoggedIn() } returns isLoggedIn
            every { hasEnabledFaceProfile() } returns hasEnabledProfile
            // Far longer than any test runs, so tick() can't lock behind our back.
            every { getFaceLockTimeoutMinutes() } returns timeoutMinutes
            every { isFaceLockEnabled() } returns faceLockEnabled
            every { faceLockEnabledKey } returns FACE_LOCK_KEY
        }
        val profiles = if (hasEnabledProfile) {
            listOf(FaceProfileEntity(id = 1L, firstName = "Bruce", lastName = "Wayne", email = null, createdAt = 0L))
        } else {
            emptyList()
        }
        val repository = mockk<FaceProfileRepository> {
            every { observeProfiles() } returns flowOf(profiles)
        }
        return SessionLockController(preferenceHelper, repository, auditLogger)
    }

    @Test
    fun `each lock path logs its reason`() {
        val controller = controller(hasEnabledProfile = true, isLoggedIn = true)

        controller.lockNow()
        controller.unlock()
        controller.lockNow(startOnScan = true)
        controller.unlock()
        controller.onAppLaunch()

        verifyOrder {
            auditLogger.log(ScreenLocked(ScreenLockReason.MENU))
            auditLogger.log(ScreenLocked(ScreenLockReason.AFTER_LOGIN))
            auditLogger.log(ScreenLocked(ScreenLockReason.APP_LAUNCH))
        }
    }

    @Test
    fun `onAppLaunch logs the lock before clearing the operator`() {
        val controller = controller(hasEnabledProfile = true, isLoggedIn = true)
        controller.unlock()
        controller.onFaceVerified(5L)
        var operatorWhenLogged: Long? = null
        every { auditLogger.log(any()) } answers { operatorWhenLogged = controller.operatorProfileId.value }

        controller.onAppLaunch()

        assertEquals(5L, operatorWhenLogged)
        assertNull(controller.operatorProfileId.value)
        assertEquals(5L, controller.previousOperatorProfileId)
    }

    @Test
    fun `locking while already locked logs nothing more`() {
        val controller = controller(hasEnabledProfile = true, isLoggedIn = true)
        controller.unlock()

        controller.lockNow()
        assertTrue(controller.lockNow())

        verify(exactly = 1) { auditLogger.log(ScreenLocked(ScreenLockReason.MENU)) }
    }

    @Test
    fun `a post-login lock onto an already-up lock switches to the camera without logging again`() {
        // E.g. the idle timer locked while the post-login permission dialogs were open.
        val controller = controller(hasEnabledProfile = true, isLoggedIn = true)
        controller.unlock()
        controller.lockNow()
        assertFalse(controller.startOnScan.value)

        assertTrue(controller.lockNow(startOnScan = true))

        assertTrue(controller.isLocked.value)
        assertTrue(controller.startOnScan.value)
        verify(exactly = 1) { auditLogger.log(any()) }
    }

    @Test
    fun `the cold-start lock is logged once by the first onAppLaunch`() {
        val controller = controller(hasEnabledProfile = true, isLoggedIn = true)

        controller.onAppLaunch()
        controller.onAppLaunch()

        verify(exactly = 1) { auditLogger.log(ScreenLocked(ScreenLockReason.APP_LAUNCH)) }
    }

    @Test
    fun `a relaunch onto an idle lock after the cold-start lock was cleared logs nothing more`() {
        val preferenceHelper = mockk<PreferenceHelper>(relaxed = true) {
            every { isUserLoggedIn() } returns true
            every { hasEnabledFaceProfile() } returns true
            every { getFaceLockTimeoutMinutes() } returns 0
            every { isFaceLockEnabled() } returns true
        }
        val repository = mockk<FaceProfileRepository> {
            every { observeProfiles() } returns flowOf(
                listOf(FaceProfileEntity(id = 1L, firstName = "Bruce", lastName = "Wayne", email = null, createdAt = 0L))
            )
        }
        val controller = SessionLockController(preferenceHelper, repository, auditLogger)
        controller.unlock()
        val deadline = System.currentTimeMillis() + 3_000
        while (!controller.isLocked.value && System.currentTimeMillis() < deadline) Thread.sleep(20)
        assertTrue(controller.isLocked.value)

        controller.onAppLaunch()

        verify(exactly = 0) { auditLogger.log(ScreenLocked(ScreenLockReason.APP_LAUNCH)) }
    }

    @Test
    fun `lock with no enabled profile logs nothing`() {
        val controller = controller(hasEnabledProfile = false)

        controller.lockNow()

        verify(exactly = 0) { auditLogger.log(any()) }
    }

    @Test
    fun `a lock keeps the outgoing operator for the next verify`() {
        val controller = controller(hasEnabledProfile = true)
        controller.onFaceVerified(7L)

        controller.lockNow()

        assertNull(controller.operatorProfileId.value)
        assertEquals(7L, controller.previousOperatorProfileId)
    }

    @Test
    fun `lockNow with startOnScan locks and opens on the verify camera`() {
        val controller = controller(hasEnabledProfile = true)

        assertTrue(controller.lockNow(startOnScan = true))

        assertTrue(controller.isLocked.value)
        assertTrue(controller.startOnScan.value)
    }

    @Test
    fun `lockNow without startOnScan locks on the idle lock screen`() {
        val controller = controller(hasEnabledProfile = true)

        assertTrue(controller.lockNow())

        assertTrue(controller.isLocked.value)
        assertFalse(controller.startOnScan.value)
    }

    @Test
    fun `unlock clears startOnScan so a later idle lock still shows the lock screen`() {
        val controller = controller(hasEnabledProfile = true)
        controller.lockNow(startOnScan = true)

        controller.unlock()

        assertFalse(controller.isLocked.value)
        assertFalse(controller.startOnScan.value)
    }

    @Test
    fun `lockNow with no enabled profile does not lock`() {
        val controller = controller(hasEnabledProfile = false)

        assertFalse(controller.lockNow(startOnScan = true))

        assertFalse(controller.isLocked.value)
        assertFalse(controller.startOnScan.value)
    }

    /**
     * The reported bug: a foreground service keeps the process alive across a
     * swipe-away, so this singleton survives already-unlocked. A fresh launch has
     * to re-lock it — the constructor's cold-start check never runs again.
     */
    @Test
    fun `onAppLaunch re-locks a surviving unlocked session`() {
        val controller = controller(hasEnabledProfile = true, isLoggedIn = true)
        controller.unlock()
        assertFalse(controller.isLocked.value)

        assertTrue(controller.onAppLaunch())

        assertTrue(controller.isLocked.value)
        // A relaunch gets the idle lock screen; only a fresh login opens on the camera.
        assertFalse(controller.startOnScan.value)
    }

    @Test
    fun `onAppLaunch does nothing when nobody is logged in`() {
        val controller = controller(hasEnabledProfile = true, isLoggedIn = false)

        assertFalse(controller.onAppLaunch())

        assertFalse(controller.isLocked.value)
    }

    @Test
    fun `onAppLaunch does nothing with no enabled profile`() {
        val controller = controller(hasEnabledProfile = false, isLoggedIn = true)

        assertFalse(controller.onAppLaunch())

        assertFalse(controller.isLocked.value)
    }

    // ───────────────────────── verified face user ─────────────────────────

    @Test
    fun `onFaceVerified records who verified into this session`() {
        val controller = controller(hasEnabledProfile = true)

        controller.onFaceVerified(7L)

        assertEquals(7L, controller.operatorProfileId.value)
    }

    @Test
    fun `unlock keeps the verified user - it runs right after a successful verify`() {
        val controller = controller(hasEnabledProfile = true)
        controller.onFaceVerified(7L)

        controller.unlock()

        assertEquals(7L, controller.operatorProfileId.value)
    }

    @Test
    fun `lockNow clears the verified user so the next session must verify again`() {
        val controller = controller(hasEnabledProfile = true)
        controller.onFaceVerified(7L)

        controller.lockNow()

        assertNull(controller.operatorProfileId.value)
    }

    @Test
    fun `onAppLaunch clears the verified user even when it cannot lock`() {
        // A foreground service keeps this singleton alive across an app kill, so a relaunch
        // would otherwise inherit the previous session's operator.
        val controller = controller(hasEnabledProfile = true, isLoggedIn = false)
        controller.onFaceVerified(7L)

        assertFalse(controller.onAppLaunch())

        assertNull(controller.operatorProfileId.value)
    }

    @Test
    fun `logging out through any path clears the verified user`() {
        // Five call sites flip the logged-in pref directly, so the controller watches the pref
        // rather than each of them.
        val listener = slot<SharedPreferences.OnSharedPreferenceChangeListener>()
        val preferenceHelper = mockk<PreferenceHelper>(relaxed = true) {
            every { isUserLoggedIn() } returns true
            every { hasEnabledFaceProfile() } returns true
            every { getFaceLockTimeoutMinutes() } returns 60
            every { isFaceLockEnabled() } returns true
            every { userLoggedInKey } returns LOGGED_IN_KEY
            every { registerOnChangeListener(capture(listener)) } just Runs
        }
        val repository = mockk<FaceProfileRepository> {
            every { observeProfiles() } returns flowOf(
                listOf(
                    FaceProfileEntity(
                        id = 1L, firstName = "Bruce", lastName = "Wayne",
                        email = null, createdAt = 0L
                    )
                )
            )
        }
        val controller = SessionLockController(preferenceHelper, repository, auditLogger)
        controller.onFaceVerified(7L)

        every { preferenceHelper.isUserLoggedIn() } returns false
        listener.captured.onSharedPreferenceChanged(mockk(), LOGGED_IN_KEY)

        assertNull(controller.operatorProfileId.value)
    }

    @Test
    fun `logging out releases a lock that was already on`() {
        // Cold start with Remember me off: the controller starts locked, then the launch logs out.
        val listener = slot<SharedPreferences.OnSharedPreferenceChangeListener>()
        val preferenceHelper = mockk<PreferenceHelper>(relaxed = true) {
            every { isUserLoggedIn() } returns true
            every { hasEnabledFaceProfile() } returns true
            every { getFaceLockTimeoutMinutes() } returns 60
            every { isFaceLockEnabled() } returns true
            every { userLoggedInKey } returns LOGGED_IN_KEY
            every { registerOnChangeListener(capture(listener)) } just Runs
        }
        val repository = mockk<FaceProfileRepository> {
            every { observeProfiles() } returns flowOf(
                listOf(
                    FaceProfileEntity(
                        id = 1L, firstName = "Bruce", lastName = "Wayne",
                        email = null, createdAt = 0L
                    )
                )
            )
        }
        val controller = SessionLockController(preferenceHelper, repository, auditLogger)
        controller.lockNow(startOnScan = true)
        assertTrue(controller.isLocked.value)

        every { preferenceHelper.isUserLoggedIn() } returns false
        listener.captured.onSharedPreferenceChanged(mockk(), LOGGED_IN_KEY)
        controller.onAppLaunch()

        assertFalse(controller.isLocked.value)
        assertFalse(controller.startOnScan.value)
    }

    @Test
    fun `an unrelated pref change leaves the verified user alone`() {
        val listener = slot<SharedPreferences.OnSharedPreferenceChangeListener>()
        val preferenceHelper = mockk<PreferenceHelper>(relaxed = true) {
            every { isUserLoggedIn() } returns true
            every { hasEnabledFaceProfile() } returns true
            every { getFaceLockTimeoutMinutes() } returns 60
            every { isFaceLockEnabled() } returns true
            every { userLoggedInKey } returns LOGGED_IN_KEY
            every { registerOnChangeListener(capture(listener)) } just Runs
        }
        val repository = mockk<FaceProfileRepository> {
            every { observeProfiles() } returns flowOf(
                listOf(
                    FaceProfileEntity(
                        id = 1L, firstName = "Bruce", lastName = "Wayne",
                        email = null, createdAt = 0L
                    )
                )
            )
        }
        val controller = SessionLockController(preferenceHelper, repository, auditLogger)
        controller.onFaceVerified(7L)

        listener.captured.onSharedPreferenceChanged(mockk(), "some_other_pref")

        assertEquals(7L, controller.operatorProfileId.value)
    }

    // ───────────────────────── is_facelock_enabled ─────────────────────────

    @Test
    fun `idle tick locks when face lock is enabled`() {
        val controller = controller(hasEnabledProfile = true, isLoggedIn = true, timeoutMinutes = 0)

        controller.tick()

        assertTrue(controller.isLocked.value)
    }

    @Test
    fun `idle tick does not lock when face lock is disabled`() {
        val controller = controller(
            hasEnabledProfile = true, isLoggedIn = true, faceLockEnabled = false, timeoutMinutes = 0
        )
        controller.unlock()

        controller.tick()

        assertFalse(controller.isLocked.value)
    }

    @Test
    fun `menu lock still engages when face lock is disabled`() {
        val controller = controller(hasEnabledProfile = true, faceLockEnabled = false)

        assertTrue(controller.lockNow())

        assertTrue(controller.isLocked.value)
    }

    @Test
    fun `app launch still locks when face lock is disabled`() {
        val controller = controller(hasEnabledProfile = true, isLoggedIn = true, faceLockEnabled = false)
        controller.unlock()

        assertTrue(controller.onAppLaunch())

        assertTrue(controller.isLocked.value)
    }

    @Test
    fun `post-login lock opens the lock screen when face lock is disabled`() {
        val controller = controller(hasEnabledProfile = true, faceLockEnabled = false)

        assertTrue(controller.lockNow(startOnScan = true))

        assertTrue(controller.isLocked.value)
        assertFalse(controller.startOnScan.value)
        verify { auditLogger.log(ScreenLocked(ScreenLockReason.AFTER_LOGIN)) }
    }

    @Test
    fun `isFaceLockEnabled follows the preference when its key changes`() {
        val listener = slot<SharedPreferences.OnSharedPreferenceChangeListener>()
        val preferenceHelper = mockk<PreferenceHelper>(relaxed = true) {
            every { isUserLoggedIn() } returns true
            every { hasEnabledFaceProfile() } returns true
            every { getFaceLockTimeoutMinutes() } returns 60
            every { isFaceLockEnabled() } returns true
            every { userLoggedInKey } returns LOGGED_IN_KEY
            every { faceLockEnabledKey } returns FACE_LOCK_KEY
            every { registerOnChangeListener(capture(listener)) } just Runs
        }
        val repository = mockk<FaceProfileRepository> {
            every { observeProfiles() } returns flowOf(
                listOf(FaceProfileEntity(id = 1L, firstName = "Bruce", lastName = "Wayne", email = null, createdAt = 0L))
            )
        }
        val controller = SessionLockController(preferenceHelper, repository, auditLogger)
        assertTrue(controller.isFaceLockEnabled.value)

        every { preferenceHelper.isFaceLockEnabled() } returns false
        listener.captured.onSharedPreferenceChanged(mockk(), "some_other_pref")
        assertTrue(controller.isFaceLockEnabled.value)

        listener.captured.onSharedPreferenceChanged(mockk(), FACE_LOCK_KEY)
        assertFalse(controller.isFaceLockEnabled.value)

        // A flag flip never releases a lock that is already up.
        controller.lockNow()
        every { preferenceHelper.isFaceLockEnabled() } returns true
        listener.captured.onSharedPreferenceChanged(mockk(), FACE_LOCK_KEY)
        assertTrue(controller.isFaceLockEnabled.value)
        assertTrue(controller.isLocked.value)
    }

    @Test
    fun `clearPreviousOperator forgets who was verified before the last lock`() {
        val controller = controller(hasEnabledProfile = true)
        controller.onFaceVerified(5L)
        controller.lockNow()
        assertEquals(5L, controller.previousOperatorProfileId)

        controller.clearPreviousOperator()

        assertNull(controller.previousOperatorProfileId)
    }

    @Test
    fun `unlock after a skipped verify leaves no verified operator`() {
        val controller = controller(hasEnabledProfile = true, faceLockEnabled = false)
        controller.lockNow()

        controller.unlock()

        assertFalse(controller.isLocked.value)
        assertNull(controller.operatorProfileId.value)
    }

    private companion object {
        const val LOGGED_IN_KEY = "user_logged_in"
        const val FACE_LOCK_KEY = "key_face_lock_enabled"
    }
}
