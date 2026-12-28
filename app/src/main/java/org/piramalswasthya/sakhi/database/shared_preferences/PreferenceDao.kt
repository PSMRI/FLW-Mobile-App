package org.piramalswasthya.sakhi.database.shared_preferences

import android.content.Context
import android.net.Uri
import com.google.gson.Gson
import dagger.hilt.android.qualifiers.ApplicationContext
import org.piramalswasthya.sakhi.BuildConfig
import org.piramalswasthya.sakhi.R
import org.piramalswasthya.sakhi.helpers.Konstants
import org.piramalswasthya.sakhi.helpers.Languages
import org.piramalswasthya.sakhi.model.GamificationAccess
import org.piramalswasthya.sakhi.model.LocationRecord
import org.piramalswasthya.sakhi.model.User
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PreferenceDao @Inject constructor(@ApplicationContext private val context: Context) {

    private val pref = PreferenceManager.getInstance(context)

    private val plainPrefs = context.getSharedPreferences("sakhi_plain_prefs", Context.MODE_PRIVATE)
    fun deleteAmritToken() {
        val editor = pref.edit()
        val prefKey = context.getString(R.string.PREF_D2D_API_KEY)
        editor.remove(prefKey)
        editor.apply()
    }

    fun deleteJWTToken() {
        val editor = pref.edit()
        val prefKey = context.getString(R.string.PREF_primary_JWT_API_KEY)
        editor.remove(prefKey)
        editor.apply()
    }

    fun getAmritToken(): String? {
        val prefKey = context.getString(R.string.PREF_primary_API_KEY)
        return pref.getString(prefKey, null)
    }

    fun registerAmritToken(token: String) {
        val editor = pref.edit()
        val prefKey = context.getString(R.string.PREF_primary_API_KEY)
        editor.putString(prefKey, token)
        editor.apply()
    }


    fun getJWTAmritToken(): String? {
        val prefKey = context.getString(R.string.PREF_primary_JWT_API_KEY)
        return pref.getString(prefKey, null)
    }

    fun registerJWTAmritToken(token: String)    {
        val editor = pref.edit()
        val prefKey = context.getString(R.string.PREF_primary_JWT_API_KEY)
        editor.putString(prefKey, token)
        editor.commit()
    }

    fun registerRefreshToken(token: String) {
        val editor = pref.edit()
        val prefKey = context.getString(R.string.PREF_primary_REFRESH_TOKEN)
        editor.putString(prefKey, token)
        editor.commit()
    }

    fun getRefreshToken(): String? {
        val prefKey = context.getString(R.string.PREF_primary_REFRESH_TOKEN)
        return pref.getString(prefKey, null)
    }

    fun registerLoginCred(userName: String, password: String) {
        val editor = pref.edit()
        val prefUserKey = context.getString(R.string.PREF_rem_me_uname)
        val prefUserPwdKey = context.getString(R.string.PREF_rem_me_pwd)
//        val prefUserStateKey = context.getString(R.string.PREF_rem_me_state)
        editor.putString(prefUserKey, userName)
        editor.putString(prefUserPwdKey, password)
//        editor.putString(prefUserStateKey, state)
        editor.apply()
    }

    fun deleteForLogout() {
        pref.edit().clear().apply()
    }

    fun deleteLoginCred() {
        val editor = pref.edit()
        val prefUserKey = context.getString(R.string.PREF_rem_me_uname)
        val prefUserPwdKey = context.getString(R.string.PREF_rem_me_pwd)
        editor.remove(prefUserKey)
        editor.remove(prefUserPwdKey)
        editor.apply()
    }

    fun getRememberedUserName(): String? {
        val key = context.getString(R.string.PREF_rem_me_uname)
        return pref.getString(key, null)
    }

    fun getRememberedPassword(): String? {
        val key = context.getString(R.string.PREF_rem_me_pwd)
        return pref.getString(key, null)
    }

    fun getRememberedState(): String? {
        val key = context.getString(R.string.PREF_rem_me_state)
        return pref.getString(key, null)
    }

    fun saveLocationRecord(locationRecord: LocationRecord) {
        val editor = pref.edit()
        val prefKey = context.getString(R.string.PREF_location_record_entry)
        val locationRecordJson = Gson().toJson(locationRecord)
        editor.putString(prefKey, locationRecordJson)
        editor.apply()
    }

    fun getLocationRecord(): LocationRecord? {
        val prefKey = context.getString(R.string.PREF_location_record_entry)
        val json = pref.getString(prefKey, null)
        return Gson().fromJson(json, LocationRecord::class.java)
    }

    fun setLastSyncedTimeStamp(lastSaved: Long) {
        val editor = pref.edit()
        val prefKey = context.getString(R.string.PREF_full_load_pull_progress)
        editor.putLong(prefKey, lastSaved)
        editor.apply()
    }

    fun getLastSyncedTimeStamp(): Long {
        val prefKey = context.getString(R.string.PREF_full_load_pull_progress)
        return pref.getLong(prefKey, Konstants.defaultTimeStamp)
    }

    fun setFirstSyncLastSyncedPage(page: Int) {
        val editor = pref.edit()
        val prefKey = context.getString(R.string.PREF_first_pull_amrit_last_synced_page)
        editor.putInt(prefKey, page)
        editor.apply()
    }

    fun getFirstSyncLastSyncedPage(): Int {
        val prefKey = context.getString(R.string.PREF_first_pull_amrit_last_synced_page)
        return pref.getInt(prefKey, 0)
    }


    fun saveSetLanguage(language: Languages) {
        val key = context.getString(R.string.PREF_current_saved_language)
        plainPrefs.edit().putString(key, language.symbol).apply()
    }

    fun getCurrentLanguage(): Languages {
        val key = context.getString(R.string.PREF_current_saved_language)
        var saved = plainPrefs.getString(key, null)
        if (saved == null) {
            saved = try {
                pref.getString(key, null)
            } catch (e: Exception) {
                Timber.e(e, "Failed to read legacy encrypted language pref")
                null
            }
            if (saved != null) {
                plainPrefs.edit().putString(key, saved).apply()
            }
        }
        return when (saved) {
            Languages.ASSAMESE.symbol -> Languages.ASSAMESE
            Languages.HINDI.symbol -> Languages.HINDI
            Languages.ENGLISH.symbol -> Languages.ENGLISH
            Languages.BANGLA.symbol -> Languages.BANGLA
            else -> Languages.ENGLISH
        }
    }

    fun saveProfilePicUri(uri: Uri?) {

        val key = context.getString(R.string.PREF_current_dp_uri)
        val editor = pref.edit()
        editor.putString(key, uri?.toString())
        editor.apply()
        Timber.d("Saving profile pic @ $uri")
    }

    fun getProfilePicUri(): Uri? {
        val key = context.getString(R.string.PREF_current_dp_uri)
        val uriString = pref.getString(key, null)
        return uriString?.let { Uri.parse(it) }
    }

    fun savePublicKeyForAbha(publicKey: String) {
        val key = "AUTH_CERT"
        val editor = pref.edit()
        editor.putString(key, publicKey)
        editor.apply()
    }

    fun getPublicKeyForAbha(): String? {
        val key = "AUTH_CERT"
        return pref.getString(key, null)
    }

    fun registerUser(user: User) {
        val editor = pref.edit()
        val prefKey = context.getString(R.string.PREF_user_entry)
        val userJson = Gson().toJson(user)
        editor.putString(prefKey, userJson)
        editor.apply()
    }

    fun getLoggedInUser(): User? {
        val prefKey = context.getString(R.string.PREF_user_entry)
        val json = pref.getString(prefKey, null)
        return Gson().fromJson(json, User::class.java)
    }

    fun lastUpdatedAmritToken(currentTimeMillis: Long) {

    }

    fun saveStateId(villageId: Int) {
        pref.edit().putInt("PREF_VILLAGE_ID", villageId).apply()
    }
    fun getStateId(): Int {
        return pref.getInt("PREF_VILLAGE_ID", -1)
    }

    var isFullPullComplete: Boolean
        get() = pref.getBoolean("FIRST TIME FULL PULL DONE", false)
        set(value) {
            pref.edit().putBoolean("FIRST TIME FULL PULL DONE", value).apply()
        }

    /**
     * Badges: whether the first evaluation on this install has finished.
     *
     * That first run awards everything the ASHA's existing records already earned — a
     * backfill of history, not a series of achievements — so it is the one run that must
     * stay silent. Recorded explicitly rather than inferred from an empty BADGE_EARNED
     * table, because those two are only the same thing until somebody's genuine first badge
     * arrives on an empty table and gets swallowed as history.
     */
    var isBadgeBackfillDone: Boolean
        get() = pref.getBoolean("BADGES FIRST EVALUATION DONE", false)
        set(value) {
            pref.edit().putBoolean("BADGES FIRST EVALUATION DONE", value).apply()
        }

    /**
     * FLW-1251: the last gamification switches the server sent (inside getUserDetail),
     * stored with the userId they belong to. The drawer logout keeps prefs, so readers
     * must check that userId against the logged-in user. Cleared by [deleteForLogout].
     */
    fun saveGamificationAccess(access: GamificationAccess) {
        pref.edit().putString(GAMIFICATION_ACCESS_KEY, Gson().toJson(access)).apply()
    }

    fun getGamificationAccess(): GamificationAccess? = try {
        pref.getString(GAMIFICATION_ACCESS_KEY, null)
            ?.let { Gson().fromJson(it, GamificationAccess::class.java) }
    } catch (e: Exception) {
        Timber.w(e, "Gamification: saved access unreadable, treating as none")
        null
    }

    /**
     * FLW-1251: developer override on debug/UAT builds ("ON" / "OFF"); null = follow the
     * server. Only read by GamificationConfigProvider, which ignores it on release builds.
     */
    var gamificationDebugOverride: String?
        get() = pref.getString(GAMIFICATION_DEBUG_OVERRIDE_KEY, null)
        set(value) {
            pref.edit().putString(GAMIFICATION_DEBUG_OVERRIDE_KEY, value).apply()
        }

    /**
     * Monthly Recap: earliest moment THIS INSTALL can be considered to have been
     * accumulating the ASHA's records locally. The recap counts rows in the local
     * database, so a snapshot may only be frozen for a month this install was
     * present for; see [org.piramalswasthya.sakhi.helpers.recapFreezeBlocker].
     *
     * Stamped once, then stable. Seeded from the package's first-install time so
     * devices that have been in use for months are NOT blocked when this build
     * lands, while a re-install (which resets first-install time) correctly reads
     * as a new device. A bogus/future value is clamped to [nowMillis].
     *
     * Cleared with everything else by [deleteForLogout], which the sign-in flow
     * pairs with clearAllTables() — so the marker and the database it describes
     * are wiped together.
     */
    private val recapLocalDataSinceKey = "MONTHLY RECAP LOCAL DATA SINCE"

    fun recapLocalDataSince(nowMillis: Long): Long {
        val stored = pref.getLong(recapLocalDataSinceKey, 0L)
        if (stored > 0L) return stored
        val seed = firstInstallTimeMillis()?.takeIf { it in 1..nowMillis } ?: nowMillis
        pref.edit().putLong(recapLocalDataSinceKey, seed).apply()
        return seed
    }

    private fun firstInstallTimeMillis(): Long? = try {
        context.packageManager.getPackageInfo(context.packageName, 0).firstInstallTime
    } catch (e: Exception) {
        Timber.w(e, "Monthly Recap: first-install time unavailable; treating install as new")
        null
    }

    var isDevModeEnabled: Boolean
        get() = pref.getBoolean("DEV-MODE", false)
        set(value) {
            pref.edit().putBoolean("DEV-MODE", value).apply()
        }

    var lastAmritTokenFetchTimestamp: Long
        get() = pref.getLong("last amrit token timestamp ", 0L)
        set(value) {
            pref.edit().putLong("last amrit token timestamp ", value).apply()
        }

    var lastIncentivePullTimestamp: Long
        get() = pref.getLong("last incentive update timestamp ", Konstants.defaultTimeStamp)
        set(value) {
            pref.edit().putLong("last incentive update timestamp ", value).apply()
        }

    var lastAshaPullTimestamp: Long
        get() = pref.getLong("last asha update timestamp ", Konstants.defaultTimeStamp)
        set(value) {
            pref.edit().putLong("last asha update timestamp ", value).apply()
        }

    fun saveUserGender(gender: String) {
        pref.edit().putString("PREF_USER_GENDER", gender).apply()
    }

    fun getUserGender(): String? {
        return pref.getString("PREF_USER_GENDER", null)
    }

    fun saveUserDob(dob: String) {
        pref.edit().putString("PREF_USER_DOB", dob).apply()
    }

    fun getUserDob(): String? {
        return pref.getString("PREF_USER_DOB", null)
    }

    fun saveUserMobile(mobile: String) {
        pref.edit().putString("PREF_USER_MOBILE", mobile).apply()
    }

    fun getUserMobile(): String? {
        return pref.getString("PREF_USER_MOBILE", null)
    }

    fun saveEmployeeId(mobile: String) {
        pref.edit().putString("PREF_EMPID", mobile).apply()
    }

    fun getEmployeeId(): String? {
        return pref.getString("PREF_EMPID", null)
    }

    fun saveUserEmail(email: String) {
        pref.edit().putString("PREF_USER_EMAIL", email).apply()
    }

    fun getUserEmail(): String? {
        return pref.getString("PREF_USER_EMAIL", null)
    }

    fun saveSupervisorName(name: String?) {
        pref.edit().putString("PREF_SUPERVISOR_NAME", name).apply()
    }

    fun getSupervisorName(): String? {
        return pref.getString("PREF_SUPERVISOR_NAME", null)
    }

    fun saveSupervisorEmpID(name: String?) {
        pref.edit().putString("PREF_SUPERVISOR_EMPID", name).apply()
    }

    fun getSupervisorEmpID(): String? {
        return pref.getString("PREF_SUPERVISOR_EMPID", null)
    }

    fun saveSupervisorContact(name: String?) {
        pref.edit().putString("PREF_SUPERVISOR_Contact", name).apply()
    }

    fun getSupervisorContact(): String? {
        return pref.getString("PREF_SUPERVISOR_Contact", null)
    }

    fun saveSupervisorId(id: Int) {
        pref.edit().putInt("PREF_SUPERVISOR_ID", id).apply()
    }

    fun getSupervisorId(): Int {
        return pref.getInt("PREF_SUPERVISOR_ID", -1)
    }

    fun saveSupervisorDistrict(district: String?) {
        pref.edit().putString("PREF_SUPERVISOR_DISTRICT", district).apply()
    }

    fun getSupervisorDistrict(): String? {
        return pref.getString("PREF_SUPERVISOR_DISTRICT", "")
    }

    fun saveSupervisorBlock(block: String?) {
        pref.edit().putString("PREF_SUPERVISOR_BLOCK", block).apply()
    }

    fun getSupervisorBlock(): String? {
        return pref.getString("PREF_SUPERVISOR_BLOCK", "")
    }

    fun saveSupervisorState(state: String?) {
        pref.edit().putString("PREF_SUPERVISOR_STATE", state).apply()
    }

    fun getSupervisorState(): String? {
        return pref.getString("PREF_SUPERVISOR_STATE", "")
    }


    fun saveSupervisorSubcenter(subcenter: String?) {
        pref.edit().putString("PREF_SUPERVISOR_SUBCENTER", subcenter).apply()
    }

    fun getSupervisorSubcenter(): String? {
        return pref.getString("PREF_SUPERVISOR_SUBCENTER", "")
    }

    fun saveSupervisorFacilityType(type: String?) {
        pref.edit().putString("PREF_SUPERVISOR_FACILITY_TYPE", type).apply()
    }

    fun getSupervisorFacilityType(): String? {
        return pref.getString("PREF_SUPERVISOR_FACILITY_TYPE", "")
    }

    /**
     * DPDP consent getAll (FLW-1263): toDate of the last successful call, per user, so the next
     * call asks only for later changes. Null until the first success. Cleared by [deleteForLogout].
     */
    fun getConsentPullToDate(userId: Int): Long? =
        pref.getLong("consent_pull_to_date_$userId", -1L).takeIf { it > 0 }

    fun setConsentPullToDate(userId: Int, toDate: Long) {
        pref.edit().putLong("consent_pull_to_date_$userId", toDate).apply()
    }

    fun saveFacilityId(facilityId: Int) {
        pref.edit().putInt("facilityId", facilityId).apply()
    }

    fun getFacilityId(): Int {
        return pref.getInt("facilityId", -1)
    }

    fun saveDesignationId(designationId: Int) {
        pref.edit().putInt("designation_id", designationId).apply()
    }

    fun getDesignationId(): Int {
        return pref.getInt("designation_id", -1)
    }
    fun saveLocationType(locationType: String) {
        pref.edit().putString("location_type", locationType).apply()
    }

    fun getLocationType(): String {
        return pref.getString("location_type", "") ?: ""
    }

    fun saveDistrict(district: String) {
        pref.edit().putString("district", district).apply()
    }

    fun getDistrict(): String {
        return pref.getString("district", "") ?: ""
    }

    fun saveBlock(block: String) {
        pref.edit().putString("block", block).apply()
    }

    fun getBlock(): String {
        return pref.getString("block", "") ?: ""
    }
    fun saveState(state: String) {
        pref.edit().putString("state", state).apply()
    }

    fun getState(): String {
        return pref.getString("state", "") ?: ""
    }

    fun saveChoList(data: String) {
        pref.edit().putString("CHO_LIST", data).apply()
    }

    fun saveAnmList(data: String) {
        pref.edit().putString("ANM_LIST", data).apply()
    }

    // ---------------- GET ----------------

    fun getChoList(): String {
        return pref.getString("CHO_LIST", "") ?: ""
    }

    fun getAnmList(): String {
        return pref.getString("ANM_LIST", "") ?: ""
    }

    private companion object {
        const val GAMIFICATION_ACCESS_KEY = "GAMIFICATION ACCESS"
        const val GAMIFICATION_DEBUG_OVERRIDE_KEY = "GAMIFICATION DEBUG OVERRIDE"
    }
}