package com.dispensesure.retail.core.utils.preference

import android.content.Context
import android.content.SharedPreferences
import com.dispensesure.retail.core.region.Region
import com.dispensesure.retail.core.utils.logger.AppLogger
import com.dispensesure.retail.core.utils.logger.LogEvent
import com.dispensesure.retail.feature.dashboard.domain.model.Terminal
import com.dispensesure.retail.feature.hl7.util.Hl7Format
import com.dispensesure.retail.feature.profile.domain.model.Country
import com.dispensesure.retail.feature.profile.domain.model.PharmacyTypeOption
import com.dispensesure.retail.feature.settings.domain.model.ColorSettings
import com.google.gson.Gson
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

private const val PREF_NAME = "dispensesure_secure_prefs"

// Auth Tokens
private const val KEY_ACCESS_TOKEN = "access_token"
private const val KEY_REFRESH_TOKEN = "refresh_token"

// Session
private const val KEY_USER_LOGGED_IN = "user_logged_in"
private const val KEY_USER_ID = "user_id"
private const val KEY_LOGGED_IN_EMAIL = "logged_in_email"
private const val KEY_LOCAL_ID = "local_id"
private const val KEY_ALLOW_LOCAL_STORAGE = "allow_local_storage"
private const val KEY_REMEMBER_ME = "remember_me"
private const val KEY_REGION = "key_region"
private const val KEY_LAST_REGION = "key_last_region"

// UI Theme
private const val KEY_THEME_COLORS = "theme_colors"

// Miscellaneous
private const val KEY_DO_NOT_ASK_AGAIN = "do_not_ask_again"
private const val KEY_SHOW_NOTES_DIALOG = "key_show_notes_dialog"
private const val KEY_HISTORY_RETENTION = "history_retention"

// HL7
private const val KEY_STANDALONE_MODE = "key_standalone_mode"
private const val KEY_HL7_ENABLED = "key_hl7_enabled"
private const val KEY_SOUND = "key_pill_count_sound_enabled"
private const val KEY_HAPTIC = "key_pill_count_haptic_enabled"
private const val KEY_REQUIRE_BACK_COUNT = "key_require_back_count"
private const val KEY_REQUIRE_DOUBLE_COUNT = "key_require_double_count"
private const val KEY_CONTROL_DRUG_TYPES="key_control_drug_types"
private const val KEY_CONTROL_DRUG_TYPES_INITIALIZED = "key_control_drug_types_initialized"
private const val KEY_CONTROL_DRUG_TYPES_CA = "key_control_drug_types_ca"
private const val KEY_CONTROL_DRUG_TYPES_INITIALIZED_CA = "key_control_drug_types_initialized_ca"
private const val KEY_SOUND_OVERRIDE="key_sound_override"
private const val KEY_FACE_LOCK_TIMEOUT_MINUTES = "key_face_lock_timeout_minutes"
private const val KEY_HAS_ENABLED_FACE_PROFILE = "key_has_enabled_face_profile"
private const val KEY_FACE_LOCK_ENABLED = "key_face_lock_enabled"
private const val KEY_BARCODE_REGEX="key_barcode_regex"
private const val KEY_BUCKET_LIST="key_bucket_list"
private const val KEY_TERMINALS="key_terminals"
private const val KEY_SELECTED_TERMINAL_ID="key_selected_terminal_id"
private const val KEY_SELECTED_TERMINAL_NAME="key_selected_terminal_name"
private const val KEY_PHARMACY_TYPE="key_pharmacy_type"
private const val KEY_PHARMACY_TYPES_LIST = "key_pharmacy_types_list"
private const val KEY_HAZARDOUS_DRUG = "key_hazardous_drug"
private const val KEY_HAZARDOUS_TRAY_COLOR = "key_hazardous_tray_color"
private const val KEY_HL7_PMS_HOST = "key_hl7_pms_host"
private const val KEY_HL7_PILLCOUNTER_HOST = "key_hl7_pillcounter_host"
private const val KEY_HL7_CONFIG_FETCHED = "key_hl7_config_fetched"
private const val KEY_HL7_VERSION = "key_hl7_version"
private const val KEY_BYPASS_TLS = "key_bypass_tls"
private const val KEY_HL7_FORMAT = "key_hl7_format"

// PMS Connection
private const val KEY_USE_STATIC_PMS_CONNECTION = "key_use_static_pms_connection"
private const val KEY_PMS_IP = "key_pms_ip"
private const val KEY_PMS_PORT = "key_pms_port"

// Reference Data
private const val KEY_COUNTRIES = "key_countries"

// Health / Offline Session
private const val KEY_LAST_HEALTH_CHECKED_AT = "last_health_checked_at"
private const val KEY_OFFLINE_SESSION_THRESHOLD_SECONDS = "offline_session_threshold_seconds"
private const val KEY_LOGGED_IN_AT = "logged_in_at_ms"
private const val KEY_OFFLINE_STARTED_AT = "offline_started_at_ms"

/** Default offline-session threshold (seconds) applied when the server has not yet supplied one. */
private const val DEFAULT_OFFLINE_SESSION_THRESHOLD_SECONDS = 86_400L

private const val KEY_IS_COLOR_IMAGE_ENABLED = "is_color_image_enabled"
private const val KEY_IS_PHI_ENABLED = "is_phi_enabled"
private const val KEY_DRUG_EXPIRY_WARNING_DAYS = "drug_expiry_warning_days"
private const val DEFAULT_DRUG_EXPIRY_WARNING_DAYS = 90

@Singleton
class PreferenceHelper @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val prefs: SecurePreferences = SecurePreferences(context)
    private val gson = Gson()
    private val logger = AppLogger.create<PreferenceHelper>()

    init {
        logger.i("SecurePreferences initialized with AES-256-GCM encryption.")
    }

    // ─────────────────────────── AUTH TOKENS ───────────────────────────

    fun saveTokens(accessToken: String, refreshToken: String) {
        prefs.putString(KEY_ACCESS_TOKEN, accessToken)
        prefs.putString(KEY_REFRESH_TOKEN, refreshToken)
        logger.i("Saved tokens securely (lengths: ${accessToken.length}, ${refreshToken.length})")
    }

    fun getAccessToken(): String? {
        val token = prefs.getString(KEY_ACCESS_TOKEN)
        logger.d("Access token retrieved (exists=${token != null}, length=${token?.length ?: 0})")
        return token
    }

    fun getRefreshToken(): String? {
        val token = prefs.getString(KEY_REFRESH_TOKEN)
        logger.d("Refresh token retrieved (exists=${token != null}, length=${token?.length ?: 0})")
        return token
    }

    fun clearTokens() {
        prefs.remove(KEY_ACCESS_TOKEN)
        prefs.remove(KEY_REFRESH_TOKEN)
        // Standalone mode is per-user (set from the auth/me response) and is only
        // otherwise re-written on the next successful settings fetch. Without resetting
        // it here, a user switch or re-login before that fetch lands would leave the
        // next user running under the previous user's standalone flag.
        setStandaloneMode(false)
        // Face lock flag is per-user too; reset so the next user starts with face lock required.
        setFaceLockEnabled(true)
        // Region is per-user too; the next login stores the new user's.
        prefs.remove(KEY_REGION)
        logger.w("Cleared authentication tokens from secure storage.")
    }

    // ─────────────────────────── USER SESSION ───────────────────────────

    fun setUserLoggedIn(loggedIn: Boolean) {
        prefs.putBoolean(KEY_USER_LOGGED_IN, loggedIn)
        logger.i("Set user login state: $loggedIn")
    }

    fun isUserLoggedIn(): Boolean {
        val state = prefs.getBoolean(KEY_USER_LOGGED_IN, false)
        logger.d("Checked user login state: $state")
        return state
    }

    fun setRememberMe(enabled: Boolean) {
        prefs.putBoolean(KEY_REMEMBER_ME, enabled)
        logger.i("Set remember me: $enabled")
    }

    // Missing counts as false, so users logged in before this setting existed log in once more.
    fun isRememberMeEnabled(): Boolean {
        val state = prefs.getBoolean(KEY_REMEMBER_ME, false)
        logger.d("Checked remember me: $state")
        return state
    }

    // ─────────────────────────── USER IDENTIFIERS ───────────────────────────

    fun saveUserId(userId: String) {
        prefs.putString(KEY_USER_ID, userId)
        logger.i("Saved userId securely (length=${userId.length})")
    }

    fun getUserId(): String? {
        val id = prefs.getString(KEY_USER_ID)
        logger.d("UserId retrieved (exists=${id != null}, length=${id?.length ?: 0})")
        return id
    }

    fun setLoggedInEmail(email: String) {
        prefs.putString(KEY_LOGGED_IN_EMAIL, email)
        logger.i("Saved logged-in email (length=${email.length})")
    }

    fun getLoggedInEmail(): String? {
        val email = prefs.getString(KEY_LOGGED_IN_EMAIL)
        logger.d("Logged-in email retrieved (exists=${email != null})")
        return email
    }

    fun saveLocalId(localId: Long) {
        prefs.putLong(KEY_LOCAL_ID, localId)
        logger.i("Saved localId")
    }

    fun getLocalId(): Long = prefs.getLong(KEY_LOCAL_ID, 0)

    /**
     * Stores the `allow_local_storage` flag from the auth/me profile. When true, completed +
     * PMS-synced dispense transactions are retained locally; when false, they are deleted from
     * local storage once synced.
     */
    fun setAllowLocalStorage(allow: Boolean) {
        prefs.putBoolean(KEY_ALLOW_LOCAL_STORAGE, allow)
        logger.i("Saved allowLocalStorage: $allow")
    }

    /**
     * Returns the cached `allow_local_storage` flag. Defaults to true so that completed/synced
     * transactions are retained until the server explicitly opts into local-storage cleanup.
     */
    fun isAllowLocalStorage(): Boolean {
        val allow = prefs.getBoolean(KEY_ALLOW_LOCAL_STORAGE, true)
        logger.d("Retrieved allowLocalStorage: $allow")
        return allow
    }

    // ─────────────────────────── THEME CACHING ───────────────────────────

    fun saveThemeColors(theme: ColorSettings) {
        val json = gson.toJson(theme)
        prefs.putString(KEY_THEME_COLORS, json)
        logger.i("Saved theme colors (json length=${json.length})")
    }

    fun getThemeColors(): ColorSettings? {
        val json = prefs.getString(KEY_THEME_COLORS) ?: run {
            logger.w("No cached theme colors found.")
            return null
        }
        logger.d("Retrieved theme colors (json length=${json.length})")
        return try {
            gson.fromJson(json, ColorSettings::class.java)
        } catch (e: Exception) {
            logger.e("Failed to parse cached theme colors, returning null", e, event = LogEvent.CACHE_READ_FAILED)
            null
        }
    }

    // ─────────────────────────── USER SETTINGS ───────────────────────────

    fun saveDoNotAskAgain(doNotAsk: Boolean) {
        prefs.putBoolean(KEY_DO_NOT_ASK_AGAIN, doNotAsk)
        logger.i("Saved DoNotAskAgain flag: $doNotAsk")
    }

    fun isDoNotAskAgain(): Boolean {
        val value = prefs.getBoolean(KEY_DO_NOT_ASK_AGAIN, false)
        logger.d("Retrieved DoNotAskAgain: $value")
        return value
    }

    fun setProfileChecked(isChecked: Boolean) {
        prefs.putBoolean("isProfileChecked", isChecked)
    }

    fun isProfileChecked(): Boolean =
        prefs.getBoolean("isProfileChecked", false)

    fun getIsColorImageEnabled(): Boolean =
        prefs.getBoolean(KEY_IS_COLOR_IMAGE_ENABLED, default = true)

    fun saveIsColorImageEnabled(colorImageEnabled: Boolean) =
        prefs.putBoolean(KEY_IS_COLOR_IMAGE_ENABLED, colorImageEnabled)

    /** True when the colour-image setting is off, so saved photos and frames go grayscale. */
    fun isGrayscaleImage(): Boolean = !getIsColorImageEnabled()

    // PHI — fail-closed: defaults false so patient names are never stored until the server explicitly opts in.
    fun setIsPhiEnabled(enabled: Boolean) = prefs.putBoolean(KEY_IS_PHI_ENABLED, enabled)
    fun isPhiEnabled(): Boolean = prefs.getBoolean(KEY_IS_PHI_ENABLED, false)

    fun getContext(): Context = context

    // ─────────────────────────── UI DIALOG FLAGS ───────────────────────────

    fun saveShowNotesDialogSetting(show: Boolean) {
        prefs.putBoolean(KEY_SHOW_NOTES_DIALOG, show)
        logger.i("Saved showNotesDialog flag: $show")
    }

    fun getShowNotesDialogSetting(): Boolean {
        val value = prefs.getBoolean(KEY_SHOW_NOTES_DIALOG, true)
        logger.d("Retrieved showNotesDialog flag: $value")
        return value
    }

    // ─────────────────────────── HISTORY RETENTION ───────────────────────────

    fun saveHistoryRetention(days: Int) {
        prefs.putInt(KEY_HISTORY_RETENTION, days)
        logger.i("Saved history retention: $days days")
    }

    fun getHistoryRetention(): Int {
        val days = prefs.getInt(KEY_HISTORY_RETENTION, 7)
        logger.d("Retrieved history retention: $days days")
        return days
    }

    // ─────────────────────────── DRUG EXPIRY WARNING DAYS ───────────────────────────

    // Near-expiry threshold from auth/me. 90 when the server never sent one; 0 turns the rule off.
    fun getDrugExpiryWarningDays(): Int =
        prefs.getInt(KEY_DRUG_EXPIRY_WARNING_DAYS, DEFAULT_DRUG_EXPIRY_WARNING_DAYS)

    fun setDrugExpiryWarningDays(days: Int) = prefs.putInt(KEY_DRUG_EXPIRY_WARNING_DAYS, days)

    fun resetDrugExpiryWarningDays() = prefs.remove(KEY_DRUG_EXPIRY_WARNING_DAYS)

    // ─────────────────────────── FACE LOCK TIMEOUT ───────────────────────────

    fun saveFaceLockTimeoutMinutes(minutes: Int) {
        prefs.putInt(KEY_FACE_LOCK_TIMEOUT_MINUTES, minutes)
        logger.i("Saved face lock timeout: $minutes minutes")
    }

    fun getFaceLockTimeoutMinutes(): Int {
        val minutes = prefs.getInt(KEY_FACE_LOCK_TIMEOUT_MINUTES, 2)
        logger.d("Retrieved face lock timeout: $minutes minutes")
        return minutes
    }

    /** Cached copy of "any enabled face profile exists", so the cold-start lock decision doesn't wait on the DB. */
    fun saveHasEnabledFaceProfile(hasEnabled: Boolean) {
        prefs.putBoolean(KEY_HAS_ENABLED_FACE_PROFILE, hasEnabled)
    }

    fun hasEnabledFaceProfile(): Boolean = prefs.getBoolean(KEY_HAS_ENABLED_FACE_PROFILE, false)

    /** Server flag `is_facelock_enabled` from auth/me. Defaults to true (face lock required). */
    fun setFaceLockEnabled(enabled: Boolean) {
        prefs.putBoolean(KEY_FACE_LOCK_ENABLED, enabled)
        logger.i("Saved faceLockEnabled: $enabled")
    }

    fun isFaceLockEnabled(): Boolean = prefs.getBoolean(KEY_FACE_LOCK_ENABLED, true)

    // ─────────────────────────── NSD / HL7 SETTINGS ───────────────────────────

    // One pair of keys for the NSD service types, shared with saveHl7Config. The service used
    // to persist its own copy, which went stale whenever the API value changed — and a
    // START_STICKY restart then came back on the old type.

    fun saveNsdBroadcastType(type: String) {
        prefs.putString(KEY_HL7_PILLCOUNTER_HOST, type)
        logger.i("Saved NSD broadcast type")
    }

    fun getNsdBroadcastType(): String =
        prefs.getString(KEY_HL7_PILLCOUNTER_HOST) ?: ""

    fun saveNsdDiscoveryType(type: String) {
        prefs.putString(KEY_HL7_PMS_HOST, type)
        logger.i("Saved NSD discovery type")
    }

    fun getNsdDiscoveryType(): String =
        prefs.getString(KEY_HL7_PMS_HOST) ?: ""

    fun setHl7Enabled(enabled: Boolean) {
        prefs.putBoolean(KEY_HL7_ENABLED, enabled)
        logger.i("HL7 enabled set to: $enabled")
    }

    fun isHl7Enabled(): Boolean {
        val enabled = prefs.getBoolean(KEY_HL7_ENABLED, true)
        logger.d("HL7 enabled: $enabled")
        return enabled
    }

    fun setStandaloneMode(enabled: Boolean) {
        prefs.putBoolean(KEY_STANDALONE_MODE, enabled)
        logger.i("Standalone mode set to: $enabled")
    }

    fun isStandaloneMode(): Boolean {
        val enabled = prefs.getBoolean(KEY_STANDALONE_MODE, false)
        logger.d("Standalone mode: $enabled")
        return enabled
    }

    fun setRegion(region: Region) {
        prefs.putString(KEY_REGION, region.name)
        // Kept through logout: PMS requests that arrive while nobody is logged in use it.
        prefs.putString(KEY_LAST_REGION, region.name)
        logger.i("Region set to: ${region.name}")
    }

    fun getRegion(): Region? =
        prefs.getString(KEY_REGION)?.let { storedRegionName -> Region.fromCountryCode(storedRegionName) }

    fun getLastRegion(): Region? =
        prefs.getString(KEY_LAST_REGION)?.let { storedRegionName -> Region.fromCountryCode(storedRegionName) }

    fun setSoundEnabled(enabled: Boolean) {
        prefs.putBoolean(KEY_SOUND, enabled)
        logger.i("setSoundEnabled: $enabled")
    }

    fun isSoundEnabled(): Boolean {
        val enabled = prefs.getBoolean(KEY_SOUND, true)
        logger.d("isSoundEnabled: $enabled")
        return enabled
    }

    fun setHapticEnabled(enabled: Boolean) {
        prefs.putBoolean(KEY_HAPTIC, enabled)
        logger.i("setHapticEnabled: $enabled")
    }

    fun isHapticEnabled(): Boolean {
        val enabled = prefs.getBoolean(KEY_HAPTIC, true)
        logger.d("isHapticEnabled: $enabled")
        return enabled
    }

    fun setRequireBackCountEnabled(enabled: Boolean) {
        prefs.putBoolean(KEY_REQUIRE_BACK_COUNT, enabled)
        logger.i("setRequireBackCountEnabled: $enabled")
    }

    fun isRequireBackCountEnabled(): Boolean {
        val enabled = prefs.getBoolean(KEY_REQUIRE_BACK_COUNT, true)
        logger.d("isRequireBackCountEnabled: $enabled")
        return enabled
    }

    fun setRequireDoubleCountEnabled(enabled: Boolean) {
        prefs.putBoolean(KEY_REQUIRE_DOUBLE_COUNT, enabled)
        logger.i("setRequireDoubleCountEnabled: $enabled")
    }

    fun isRequireDoubleCountEnabled(): Boolean {
        val enabled = prefs.getBoolean(KEY_REQUIRE_DOUBLE_COUNT, true)
        logger.d("isRequireDoubleCountEnabled: $enabled")
        return enabled
    }

    // Stored as JSON string — SecurePreferences does not support StringSet
    fun setControlDrugTypes(region: Region, controlDrugTypes: Set<String>) {
        prefs.putString(controlDrugTypesKey(region), gson.toJson(controlDrugTypes))
        prefs.putBoolean(controlDrugTypesInitializedKey(region), true)
        logger.i("setControlDrugTypes ${region.name}: ${controlDrugTypes.joinToString(",")}")
    }

    fun getControlDrugTypes(region: Region): Set<String> {
        val json = prefs.getString(controlDrugTypesKey(region)) ?: return emptySet()
        return try {
            gson.fromJson(json, Array<String>::class.java).toSet()
        } catch (e: Exception) {
            logger.e("Failed to parse control drug types, returning empty set", e, event = LogEvent.CACHE_READ_FAILED)
            emptySet()
        }
    }

    /** Returns true only after [setControlDrugTypes] has been called at least once for [region]. */
    fun isControlDrugTypesInitialized(region: Region): Boolean {
        return prefs.getBoolean(controlDrugTypesInitializedKey(region), false)
    }

    // US keeps the original keys so selections saved before region support survive.
    private fun controlDrugTypesKey(region: Region): String = when (region) {
        Region.US -> KEY_CONTROL_DRUG_TYPES
        Region.CA -> KEY_CONTROL_DRUG_TYPES_CA
    }

    private fun controlDrugTypesInitializedKey(region: Region): String = when (region) {
        Region.US -> KEY_CONTROL_DRUG_TYPES_INITIALIZED
        Region.CA -> KEY_CONTROL_DRUG_TYPES_INITIALIZED_CA
    }

    fun setSoundOverride(enabled: Boolean) {
        prefs.putBoolean(KEY_SOUND_OVERRIDE, enabled)
        logger.i("setSoundOverride : $enabled")
    }

    fun isSoundOverride(): Boolean {
        val enabled = prefs.getBoolean(KEY_SOUND_OVERRIDE, true)
        logger.d("isSoundOverride: $enabled")
        return enabled
    }

    fun saveBarcodeRegex(barcodeRegex: String) {
        prefs.putString(KEY_BARCODE_REGEX, barcodeRegex)
        logger.i("SaveBarcodeRegex securely (length=${barcodeRegex.length})")
    }

    fun getBarcodeRegex(): String? {
        val id = prefs.getString(KEY_BARCODE_REGEX)
        logger.d("getBarcodeRegex retrieved (exists=${id != null})")
        return id
    }

    fun setKeyBucketList(bucketList: List<String>) {
        val json = gson.toJson(bucketList)
        prefs.putString(KEY_BUCKET_LIST, json)
        logger.i("Saved bucket list (size=${bucketList.size})")
    }

    fun getBucketList(): List<String> {
        val json = prefs.getString(KEY_BUCKET_LIST) ?: return emptyList()
        return try {
            gson.fromJson(json, Array<String>::class.java).toList()
        } catch (e: Exception) {
            logger.e("Failed to parse bucket list, returning empty list", e, event = LogEvent.CACHE_READ_FAILED)
            emptyList()
        }
    }

    // ─────────────────────────── HL7 CONFIG ───────────────────────────

    fun saveHl7Config(pmsHost: String, pillCounterHost: String) {
        prefs.putString(KEY_HL7_PMS_HOST, pmsHost)
        prefs.putString(KEY_HL7_PILLCOUNTER_HOST, pillCounterHost)
        prefs.putBoolean(KEY_HL7_CONFIG_FETCHED, true)
        logger.i("Saved HL7 config to prefs")
    }

    fun getHl7PmsHost(): String =
        prefs.getString(KEY_HL7_PMS_HOST) ?: ""

    fun getHl7PillCounterHost(): String =
        prefs.getString(KEY_HL7_PILLCOUNTER_HOST) ?: ""

    // ─────────────────────────── TERMINALS ───────────────────────────

    /**
     * Saves the list of terminals as JSON.
     * @param terminals List of Terminal objects to persist.
     */
    fun saveTerminals(terminals: List<Terminal>) {
        val json = gson.toJson(terminals)
        prefs.putString(KEY_TERMINALS, json)
        logger.i("Saved terminals list (size=${terminals.size})")
    }

    /**
     * Retrieves the saved list of terminals.
     * @return List of Terminal objects, or empty list if none found.
     */
    fun getTerminals(): List<Terminal> {
        val json = prefs.getString(KEY_TERMINALS, null) ?: run {
            logger.d("No terminals found in preferences")
            return emptyList()
        }
        return try {
            gson.fromJson(json, Array<Terminal>::class.java).toList()
        } catch (e: Exception) {
            logger.e("Failed to parse cached terminals, returning empty list", e, event = LogEvent.CACHE_READ_FAILED)
            emptyList()
        }
    }

    /**
     * Saves the selected terminal ID.
     * @param terminalId The ID of the selected terminal.
     */
    fun saveSelectedTerminalId(terminalId: String) {
        prefs.putString(KEY_SELECTED_TERMINAL_ID, terminalId)
        logger.i("Saved selected terminal ID: $terminalId")
    }

    /**
     * Retrieves the selected terminal ID.
     * @return The selected terminal ID, or null if not set.
     */
    fun getSelectedTerminalId(): String? {
        val id = prefs.getString(KEY_SELECTED_TERMINAL_ID, null)
        logger.d("Retrieved selected terminal ID: $id")
        return id
    }

    /**
     * Saves the selected terminal name.
     * @param terminalName The name of the selected terminal.
     */
    fun saveSelectedTerminalName(terminalName: String) {
        prefs.putString(KEY_SELECTED_TERMINAL_NAME, terminalName)
        logger.i("Saved selected terminal name: $terminalName")
    }

    /**
     * Retrieves the selected terminal name.
     * @return The selected terminal name, or null if not set.
     */
    fun getSelectedTerminalName(): String? {
        val name = prefs.getString(KEY_SELECTED_TERMINAL_NAME, null)
        logger.d("Retrieved selected terminal name: $name")
        return name
    }

    /**
     * Saves the selected pharmacy type (api value).
     * @param pharmacyType The api value of the selected pharmacy type.
     */
    fun savePharmacyType(pharmacyType: String) {
        prefs.putString(KEY_PHARMACY_TYPE, pharmacyType)
        logger.i("Saved pharmacy type: $pharmacyType")
    }

    /**
     * Retrieves the selected pharmacy type (api value).
     * @return The selected pharmacy type, or null if not set.
     */
    fun getPharmacyType(): String? {
        val value = prefs.getString(KEY_PHARMACY_TYPE, null)
        logger.d("Retrieved pharmacy type: $value")
        return value
    }

    /**
     * Saves the list of selectable pharmacy types fetched from `/users/pharmacy-types`,
     * so the profile screen's dropdown can be populated without re-fetching every launch.
     */
    fun savePharmacyTypes(pharmacyTypes: List<PharmacyTypeOption>) {
        val json = gson.toJson(pharmacyTypes)
        prefs.putString(KEY_PHARMACY_TYPES_LIST, json)
        logger.i("Saved pharmacy types list (size=${pharmacyTypes.size})")
    }

    /**
     * Retrieves the cached list of selectable pharmacy types.
     * @return List of [PharmacyTypeOption], or empty list if never fetched.
     */
    fun getPharmacyTypes(): List<PharmacyTypeOption> {
        val json = prefs.getString(KEY_PHARMACY_TYPES_LIST) ?: return emptyList()
        return try {
            gson.fromJson(json, Array<PharmacyTypeOption>::class.java)?.toList() ?: emptyList()
        } catch (e: Exception) {
            logger.e("Failed to parse cached pharmacy types, returning empty list", e, event = LogEvent.CACHE_READ_FAILED)
            emptyList()
        }
    }

    // ─────────────────────────── HAZARDOUS DRUG ───────────────────────────

    fun setHazardousDrugEnabled(enabled: Boolean) {
        prefs.putBoolean(KEY_HAZARDOUS_DRUG, enabled)
        logger.i("Hazardous drug enabled set to: $enabled")
    }

    fun isHazardousDrugEnabled(): Boolean {
        val enabled = prefs.getBoolean(KEY_HAZARDOUS_DRUG, true)
        logger.d("isHazardousDrugEnabled: $enabled")
        return enabled
    }

    // ─────────────────────────── TRAY COLOR CLASSIFICATION ───────────────────────────

    fun getHazardousTrayColor(): String? {
        val color = prefs.getString(KEY_HAZARDOUS_TRAY_COLOR)
        logger.d("getHazardousTrayColor: $color")
        return color
    }

    fun setHazardousTrayColor(colorName: String) {
        prefs.putString(KEY_HAZARDOUS_TRAY_COLOR, colorName)
        logger.i("Set hazardous tray color: $colorName")
    }

    fun clearAllTrayColorLists() {
        prefs.remove(KEY_HAZARDOUS_TRAY_COLOR)
        logger.i("Cleared hazardous tray color classification")
    }

    fun isHl7ConfigFetched(): Boolean =
        prefs.getBoolean(KEY_HL7_CONFIG_FETCHED, false)

    fun clearHl7Config() {
        prefs.remove(KEY_HL7_PMS_HOST)
        prefs.remove(KEY_HL7_PILLCOUNTER_HOST)
        prefs.putBoolean(KEY_HL7_CONFIG_FETCHED, false)
        logger.w("Cleared HL7 config from prefs")
    }

    // ─────────────────────────── HL7 VERSION ───────────────────────────

    /**
     * Saves the HL7 specification version used by the parser and builder.
     * Common values: "2.3", "2.4", "2.5", "2.5.1".
     * Defaults to [DEFAULT_HL7_VERSION] when not set.
     */
    fun saveHl7Version(version: String) {
        prefs.putString(KEY_HL7_VERSION, version)
        logger.i("Saved HL7 version: $version")
    }

    /**
     * Returns the persisted HL7 version, defaulting to "2.3.1" if not yet configured.
     */
    fun getHl7Version(): String {
        val version = prefs.getString(KEY_HL7_VERSION) ?: DEFAULT_HL7_VERSION
        logger.d("Retrieved HL7 version: $version")
        return version
    }

    // ─────────────────────────── HL7 TLS BYPASS ───────────────────────────

    /**
     * When enabled, HL7 MLLP connections skip TLS certificate verification
     * (trust-all), regardless of build type. Intended for pharmacies whose
     * PMS cannot present a valid/pinned certificate.
     */
    fun setBypassTlsEnabled(enabled: Boolean) {
        prefs.putBoolean(KEY_BYPASS_TLS, enabled)
        logger.i("Bypass TLS set to: $enabled")
    }

    fun isBypassTlsEnabled(): Boolean {
        val enabled = prefs.getBoolean(KEY_BYPASS_TLS, true)
        logger.d("isBypassTlsEnabled: $enabled")
        return enabled
    }

    // ─────────────────────────── HL7 FORMAT ───────────────────────────

    /**
     * Saves the HL7 sending-application format used when composing outbound
     * messages. One of [Hl7Format.DISPENSESURE_STANDARD], [Hl7Format.DISPENSESURE_NATIVE],
     * [Hl7Format.EYECON], [Hl7Format.VIVID].
     */
    fun saveHl7Format(format: Hl7Format) {
        prefs.putString(KEY_HL7_FORMAT, format.name)
        logger.i("Saved HL7 format: ${format.name}")
    }

    /** Returns the persisted HL7 format, defaulting to [Hl7Format.DEFAULT] if not yet configured.
     *  Legacy persisted value "DISPENSESURE" migrates to [Hl7Format.DISPENSESURE_STANDARD]. */
    fun getHl7Format(): Hl7Format {
        val name = prefs.getString(KEY_HL7_FORMAT)
            ?.let { if (it == "DISPENSESURE") "DISPENSESURE_STANDARD" else it }
        val format = name?.let { runCatching { Hl7Format.valueOf(it) }.getOrNull() } ?: Hl7Format.DEFAULT
        logger.d("Retrieved HL7 format: $format")
        return format
    }

    // ─────────────────────────── COUNTRIES REFERENCE DATA ───────────────────────────

    /**
     * Saves the reference list of countries (with nested states) as JSON.
     * @param countries List of Country objects to persist.
     */
    fun saveCountries(countries: List<Country>) {
        val json = gson.toJson(countries)
        prefs.putString(KEY_COUNTRIES, json)
        logger.i("Saved countries list (size=${countries.size})")
    }

    /**
     * Retrieves the cached reference list of countries.
     * @return List of Country objects, or empty list if none cached yet.
     */
    fun getCountries(): List<Country> {
        val json = prefs.getString(KEY_COUNTRIES, null) ?: run {
            logger.d("No countries found in preferences")
            return emptyList()
        }
        return try {
            gson.fromJson(json, Array<Country>::class.java).toList()
        } catch (e: Exception) {
            logger.e("Failed to parse cached countries, returning empty list", e, event = LogEvent.CACHE_READ_FAILED)
            emptyList()
        }
    }

    // ─────────────────────────── HEALTH / OFFLINE SESSION ───────────────────────────

    /**
     * Persists the timestamp (device wall-clock ms) at which the most recent successful
     * `/health` response was observed.
     *
     * Description:
     * The offline-session timer is measured against this value; a value of `0L` means
     * `/health` has never succeeded on this install (fresh install or cleared prefs).
     *
     * @param timestampMs Epoch milliseconds captured at the moment the healthy response arrived.
     *
     * Example Usage:
     * preferenceHelper.setLastHealthCheckedAt(System.currentTimeMillis())
     */
    fun setLastHealthCheckedAt(timestampMs: Long) {
        prefs.putLong(KEY_LAST_HEALTH_CHECKED_AT, timestampMs)
        logger.i("Saved lastHealthCheckedAt=$timestampMs")
    }

    /**
     * Returns the stored last-successful-`/health` timestamp.
     *
     * @return Epoch milliseconds of the last successful health check, or `0L` if none.
     *
     * Example Usage:
     * val elapsed = System.currentTimeMillis() - preferenceHelper.getLastHealthCheckedAt()
     */
    fun getLastHealthCheckedAt(): Long {
        val ts = prefs.getLong(KEY_LAST_HEALTH_CHECKED_AT, 0L)
        logger.d("Retrieved lastHealthCheckedAt=$ts")
        return ts
    }

    /**
     * Persists the server-supplied offline-session threshold in seconds.
     *
     * Description:
     * The threshold is the maximum time the user is allowed to keep working offline
     * before being forced back to the Login screen. Sourced from
     * `mobile/get/settings.offline_session_threshold_seconds`.
     *
     * @param seconds Threshold duration in seconds. Non-positive values are ignored.
     */
    fun setOfflineSessionThresholdSeconds(seconds: Long) {
        if (seconds <= 0L) {
            logger.w("Ignoring non-positive offline threshold=$seconds")
            return
        }
        prefs.putLong(KEY_OFFLINE_SESSION_THRESHOLD_SECONDS, seconds)
        logger.i("Saved offlineSessionThresholdSeconds=$seconds")
    }

    /**
     * Returns the stored offline-session threshold in seconds, defaulting to
     * [DEFAULT_OFFLINE_SESSION_THRESHOLD_SECONDS] (24h) when the server value
     * has not been received yet.
     *
     * @return Threshold in seconds.
     */
    fun getOfflineSessionThresholdSeconds(): Long {
        val seconds = prefs.getLong(KEY_OFFLINE_SESSION_THRESHOLD_SECONDS, DEFAULT_OFFLINE_SESSION_THRESHOLD_SECONDS)
        logger.d("Retrieved offlineSessionThresholdSeconds=$seconds")
        return seconds
    }

    /**
     * Persists the wall-clock timestamp (ms) at which the user completed a successful login.
     *
     * Description:
     * Used as the fallback anchor for offline-expiry evaluation when `/health` has never
     * succeeded yet (fresh install + immediate network loss). Cleared on logout / expiry
     * teardown so the anchor only exists while a session is active.
     *
     * @param timestampMs Epoch milliseconds captured at the moment the login succeeded.
     *
     * Example Usage:
     * preferenceHelper.setLoggedInAt(System.currentTimeMillis())
     */
    fun setLoggedInAt(timestampMs: Long) {
        prefs.putLong(KEY_LOGGED_IN_AT, timestampMs)
        logger.i("Saved loggedInAt=$timestampMs")
    }

    /**
     * Returns the stored login-success timestamp, or `0L` when no active session anchor exists.
     *
     * @return Epoch milliseconds of the most recent successful login, or `0L`.
     */
    fun getLoggedInAt(): Long {
        val ts = prefs.getLong(KEY_LOGGED_IN_AT, 0L)
        logger.d("Retrieved loggedInAt=$ts")
        return ts
    }

    /** Removes the persisted login-success anchor. Called on logout or expiry teardown. */
    fun clearLoggedInAt() {
        prefs.remove(KEY_LOGGED_IN_AT)
        logger.i("Cleared loggedInAt")
    }

    /** When the open offline period began; kept so a relaunch can close it for the audit log. */
    fun setOfflineStartedAt(timestampMs: Long) {
        prefs.putLong(KEY_OFFLINE_STARTED_AT, timestampMs)
    }

    /** @return Epoch ms the open offline period began, or `0L` when none is open. */
    fun getOfflineStartedAt(): Long = prefs.getLong(KEY_OFFLINE_STARTED_AT, 0L)

    fun clearOfflineStartedAt() {
        prefs.remove(KEY_OFFLINE_STARTED_AT)
    }


    // ─────────────────────────── PMS CONNECTION ───────────────────────────

    fun setUseStaticPmsConnection(enabled: Boolean) {
        prefs.putBoolean(KEY_USE_STATIC_PMS_CONNECTION, enabled)
        logger.i("Set useStaticPmsConnection: $enabled")
    }

    fun isUseStaticPmsConnection(): Boolean =
        prefs.getBoolean(KEY_USE_STATIC_PMS_CONNECTION, false)

    fun savePmsIP(pmsIP: String) {
        prefs.putString(KEY_PMS_IP, pmsIP)
        logger.i("Saved PMS IP")
    }

    fun clearPmsIP() {
        prefs.remove(KEY_PMS_IP)
        logger.i("Cleared PMS IP")
    }

    fun getPmsIP(): String? =
        prefs.getString(KEY_PMS_IP)

    fun savePmsPort(pmsPort: Int) {
        prefs.putInt(KEY_PMS_PORT, pmsPort)
        logger.i("Saved PMS port: $pmsPort")
    }

    fun clearPmsPort() {
        prefs.remove(KEY_PMS_PORT)
        logger.i("Cleared PMS port")
    }

    fun getPmsPort(): Int =
        prefs.getInt(KEY_PMS_PORT, 0)

    /** Key used for [KEY_PMS_IP] change notifications via [registerOnChangeListener]. */
    val pmsIpKey: String get() = KEY_PMS_IP

    /** Key used for [KEY_PMS_PORT] change notifications via [registerOnChangeListener]. */
    val pmsPortKey: String get() = KEY_PMS_PORT

    /** Key used for [KEY_USE_STATIC_PMS_CONNECTION] change notifications via [registerOnChangeListener]. */
    val useStaticPmsConnectionKey: String get() = KEY_USE_STATIC_PMS_CONNECTION

    /** Key used for [KEY_USER_LOGGED_IN] change notifications via [registerOnChangeListener]. */
    val userLoggedInKey: String get() = KEY_USER_LOGGED_IN

    /** Key used for [KEY_FACE_LOCK_ENABLED] change notifications via [registerOnChangeListener]. */
    val faceLockEnabledKey: String get() = KEY_FACE_LOCK_ENABLED

    val regionKey: String get() = KEY_REGION

    fun registerOnChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.registerOnChangeListener(listener)
    }

    fun unregisterOnChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.unregisterOnChangeListener(listener)
    }



    companion object {
        /** Default HL7 spec version used by parser and builder when not explicitly configured. */
        const val DEFAULT_HL7_VERSION = "2.3.1"
    }
}
