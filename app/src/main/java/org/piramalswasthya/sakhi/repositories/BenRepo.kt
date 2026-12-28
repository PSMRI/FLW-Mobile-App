package org.piramalswasthya.sakhi.repositories

import android.app.Application
import android.net.Uri
import android.widget.Toast
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.piramalswasthya.sakhi.database.room.BeneficiaryIdsAvail
import org.piramalswasthya.sakhi.database.room.SyncState
import org.piramalswasthya.sakhi.database.room.dao.BenDao
import org.piramalswasthya.sakhi.database.room.dao.BeneficiaryIdsAvailDao
import org.piramalswasthya.sakhi.database.room.dao.GeneralOpdDao
import org.piramalswasthya.sakhi.database.room.dao.HouseholdDao
import org.piramalswasthya.sakhi.database.room.dao.dynamicSchemaDao.CUFYFormResponseJsonDao
import org.piramalswasthya.sakhi.database.room.dao.dynamicSchemaDao.FormResponseJsonDao
import org.piramalswasthya.sakhi.database.shared_preferences.PreferenceDao
import org.piramalswasthya.sakhi.helpers.ImageUtils
import org.piramalswasthya.sakhi.helpers.Konstants
import org.piramalswasthya.sakhi.helpers.sortedByLifo
import org.piramalswasthya.sakhi.model.*
import org.piramalswasthya.sakhi.network.*
import org.piramalswasthya.sakhi.ui.home_activity.all_ben.new_ben_registration.ben_form.NewBenRegViewModel
import org.piramalswasthya.sakhi.work.WorkerUtils
import timber.log.Timber
import java.io.File
import java.lang.Long.min
import java.net.SocketTimeoutException
import java.text.SimpleDateFormat
import java.util.Locale
import javax.inject.Inject

class BenRepo @Inject constructor(
    private val context: Application,
    private val benDao: BenDao,
    private val householdDao: HouseholdDao,
    private val benIdGenDao: BeneficiaryIdsAvailDao,
    private val infantRegRepo: InfantRegRepo,
    private val preferenceDao: PreferenceDao,
    private val userRepo: UserRepo,
    private val generalOpdDao: GeneralOpdDao,
    private val tmcNetworkApiService: AmritApiService,
    private val formResponseJsonDao: FormResponseJsonDao,
    private val provideCUFYFormResponseJsonDao: CUFYFormResponseJsonDao,
) {

    private suspend fun persistDownsyncHouseholds(households: List<HouseholdCache>) {
        households.forEach { household ->
            if (householdDao.getHousehold(household.householdId) == null) {
                householdDao.upsert(household)
            } else {
                householdDao.update(household)
            }
        }
    }

    private val processNewBenMutex = Mutex()
    private enum class UploadResult { SUCCESS, FAILED, PAYLOAD_TOO_LARGE }

    companion object {
        // Max beneficiaries pushed to Amrit in a single request. Large batches
        private const val BEN_SYNC_BATCH_SIZE = 50
        private val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.ENGLISH)
        private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.ENGLISH)
        fun getCurrentDate(millis: Long = System.currentTimeMillis()): String {
            val dateString = dateFormat.format(millis)
            val timeString = timeFormat.format(millis)
            return "${dateString}T${timeString}.000Z"
        }

        fun getLongFromDateStr(dateString: String): Long {
            val f = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.ENGLISH)
            val date = f.parse(dateString)
            return date?.time ?: throw IllegalStateException("Invalid date for dateReg")
        }
    }

    suspend fun updateBenToSync(householdId: Long, unsynced: SyncState) {
        withContext(Dispatchers.IO) {
            benDao.updateBenToSync(householdId = householdId,unsynced,"U",2)
        }
    }

    suspend fun updateHousehold(householdId: Long, unsynced: SyncState) {
        withContext(Dispatchers.IO) {
            benDao.updateHofSpouseAdded(householdId = householdId,unsynced,"U",2)
        }
    }
    suspend fun updateBeneficiarySpouseAdded(householdId: Long,benID: Long,unsynced: SyncState) {
        withContext(Dispatchers.IO) {
            benDao.updateBeneficiarySpouseAdded(householdId = householdId, benId = benID,unsynced,"U",2)
        }
    }

    suspend fun updateFatherInChildren(benName: String, householdId: Long, parentName: String, unsynced: SyncState) {
        withContext(Dispatchers.IO) {
            benDao.updateFatherInChildren(benName = benName, householdId = householdId, parentName = parentName, unsynced, "U", 2)
        }
    }

    suspend fun updateMotherInChildren(benName: String, householdId: Long, parentName: String, unsynced: SyncState) {
        withContext(Dispatchers.IO) {
            benDao.updateMotherInChildren(benName = benName, householdId = householdId, parentName = parentName, unsynced, "U", 2)
        }
    }

    suspend fun updateSpouseOfHoF(benName: String, householdId: Long, spouseName: String, unsynced: SyncState) {
        withContext(Dispatchers.IO) {
            benDao.updateSpouseOfHoF(benName = benName, householdId = householdId, spouseName = spouseName, unsynced, "U", 2)
        }
    }

    suspend fun updateFather(benName: String, householdId: Long, parentName: String, unsynced: SyncState) {
        withContext(Dispatchers.IO) {
            benDao.updateFather(benName = benName, householdId = householdId, parentName = parentName, unsynced, "U", 2)
        }
    }

    suspend fun updateMother(benName: String, householdId: Long, parentName: String, unsynced: SyncState) {
        withContext(Dispatchers.IO) {
            benDao.updateMother(benName = benName, householdId = householdId, parentName = parentName, unsynced, "U", 2)
        }
    }

    suspend fun updateMarriageAgeOfWife(marriageDate: Long, ageAtMarriage: Int, householdId: Long, spouseName: String, unsynced: SyncState) {
        withContext(Dispatchers.IO) {
            benDao.updateMarriageAgeOfWife(marriageDate = marriageDate, ageAtMarriage = ageAtMarriage, householdId = householdId, spouseName = spouseName, unsynced, "U", 2)
        }
    }

    suspend fun updateMarriageAgeOfHusband(marriageDate: Long, ageAtMarriage: Int, householdId: Long, spouseName: String, unsynced: SyncState) {
        withContext(Dispatchers.IO) {
            benDao.updateMarriageAgeOfHusband(marriageDate = marriageDate, ageAtMarriage = ageAtMarriage, householdId = householdId, spouseName = spouseName, unsynced, "U", 2)
        }
    }

    suspend fun updateBabyName(babyName: String, householdId: Long, parentName: String, unsynced: SyncState) {
        withContext(Dispatchers.IO) {
            benDao.updateBabyName(babyName = babyName, householdId = householdId, parentName = parentName, unsynced, "U", 2)
        }
    }

    suspend fun updateSpouse(benName: String, householdId: Long, spouseName: String, unsynced: SyncState) {
        withContext(Dispatchers.IO) {
            benDao.updateSpouse(benName = benName, householdId = householdId, spouseName = spouseName, unsynced, "U", 2)
        }
    }

    suspend fun updateChildrenLastName(lastName: String, householdId: Long, parentName: String, unsynced: SyncState) {
        withContext(Dispatchers.IO) {
            benDao.updateChildrenLastName(lastName = lastName, householdId = householdId, parentName = parentName, unsynced, "U", 2)
        }
    }

    suspend fun updateSpouseLastName(lastName: String, householdId: Long, spouseName: String, unsynced: SyncState) {
        withContext(Dispatchers.IO) {
            benDao.updateSpouseLastName(lastName = lastName, householdId = householdId, spouseName = spouseName, unsynced, "U", 2)
        }
    }

    suspend fun updateBeneficiaryChildrenAdded(
        householdId: Long,
        benID: Long,
        unsynced: SyncState

    ) {
        withContext(Dispatchers.IO) {
            benDao.updateBeneficiaryChildrenAdded(householdId = householdId, benId = benID,unsynced,"U",2)
        }
    }
    // 1. Pregnancy death check
    suspend fun hasPregnancyDeath(benId: Long): Boolean {
        return benDao.checkPregnancyDeath(benId)
    }

    // 2. Abortion death check
    suspend fun hasAbortionDeath(benId: Long): Boolean {
        return benDao.checkAbortionDeath(benId)
    }

    // 3. Delivery death check
    suspend fun hasDeliveryDeath(benId: Long): Boolean {
        return benDao.checkDeliveryDeath(benId)
    }

    // 4. PNC death check
    suspend fun hasPncDeath(benId: Long): Boolean {
        return benDao.checkPncDeath(benId)
    }

    suspend fun isPncCauseOfDeathAccident(benId: Long,cause: String): Boolean{
        return  benDao.isDeathByCause(benId,cause)
    }

    suspend fun isAncCauseOfDeathAccident(benId: Long, cause:String): Boolean{
        return benDao.isDeathByCauseAnc(benId,cause)
    }


    fun getBenBasicListFromHousehold(hhId: Long): Flow<List<BenBasicDomain>> {
        return benDao.getAllBasicBenForHousehold(hhId).map { it.sortedByLifo().map { it.asBasicDomainModel() } }

    }

    suspend fun getBenListFromHousehold(hhId: Long): List<BenRegCache> {
        return benDao.getAllBenForHousehold(hhId)

    }

    suspend fun getChildCountForBen(benId: Long): Int {
        return benDao.getChildCountForBen(benId)
    }

    suspend fun getChildBenListFromHousehold(
        hhId: Long,
        selectedbenIdFromArgs: Long,
        firstName: String?
    ): List<BenRegCache> {
        return benDao.getChildBenForHousehold(hhId,selectedbenIdFromArgs,firstName)

    }

    suspend fun getChildBelow15(
        hhId: Long,
        selectedbenIdFromArgs: Long,
        firstName: String?
    ): Int {
        return benDao.getBelow15Count(hhId,selectedbenIdFromArgs,firstName)

    }

    suspend fun getChildAbove15(
        hhId: Long,
        selectedbenIdFromArgs: Long,
        firstName: String?
    ): Int {
        return benDao.get15aboveCount(hhId,selectedbenIdFromArgs,firstName)

    }

    suspend fun isBenDead(benId: Long): Boolean {
        return benDao.isBenDead(benId)
    }

    suspend fun getBenFromId(benId: Long): BenRegCache? {
        return withContext(Dispatchers.IO) {
            benDao.getBen(benId)
        }
    }


    suspend fun getBenWithHRPT(benId: Long): BenWithHRPTrackingCache {
        return withContext(Dispatchers.IO) {
            benDao.getHRPTrackingPregForBen(benId)
        }
    }

    suspend fun substituteBenIdForDraft(ben: BenRegCache) {
        val extract = extractBenId()
        ben.beneficiaryId = extract.benId
        ben.isDraft = false
    }

    suspend fun persistRecord(ben: BenRegCache) {
        withContext(Dispatchers.IO) {

            val originalImagePath = ben.userImage
            val finalImagePath = originalImagePath?.let { imagePath ->
                val uri = Uri.parse(imagePath)

                // Check if image is already in permanent storage (filesDir)
                val isAlreadyPermanent = uri.scheme == "file" && uri.path?.let {
                    File(it).absolutePath.startsWith(context.filesDir.absolutePath)
                } == true

                if (isAlreadyPermanent) {
                    imagePath
                } else {
                    // Save to permanent storage (handles both content:// and file:// URIs)
                    val savedPath = ImageUtils.saveBenImageFromCameraToStorage(
                        context = context,
                        uriString = imagePath,
                        benId = ben.beneficiaryId
                    )

                    if (savedPath.isNullOrBlank()) {
                        Timber.e("Image compression/save failed for beneficiaryId=${ben.beneficiaryId}")

                        // Cleanup orphaned cache file if it's a file URI
                        if (uri.scheme == "file") {
                            uri.path?.let { File(it) }?.let { file ->
                                runCatching { file.delete() }
                                    .onFailure { Timber.w(it, "Failed to delete orphaned cache image") }
                            }
                        }

                        throw IllegalStateException("Failed to save beneficiary image")
                    }

                    savedPath
                }
            }
            ben.userImage = finalImagePath
            benDao.upsert(ben)
        }
    }


    suspend fun updateRecord(ben: BenRegCache) {
        withContext(Dispatchers.IO) {
            benDao.updateBen(ben)
        }
    }

    suspend fun linkBeneficiaryToHousehold(benId: Long, householdId: Long, relation: String, relationPosition: Int) {
        withContext(Dispatchers.IO) {
            val ben = benDao.getBen(benId) ?: return@withContext
            if (householdDao.getHousehold(0L) == null) {
                preferenceDao.getLocationRecord()?.let { location ->
                    householdDao.upsert(
                        HouseholdCache(
                            householdId = 0L,
                            ashaId = preferenceDao.getLoggedInUser()?.userId ?: 0,
                            locationRecord = location,
                            processed = "P",
                            isDraft = true
                        )
                    )
                }
            }
            ben.householdId = householdId
            ben.familyHeadRelation = relation
            ben.familyHeadRelationPosition = relationPosition
            if (relationPosition == 5 || relationPosition == 6) {
                val hof = getBenListFromHousehold(householdId)
                    .firstOrNull { it.familyHeadRelationPosition == 19 }
                if (hof != null) {
                    val genDetails = ben.genDetails ?: BenRegGen()
                    genDetails.maritalStatus = "Married"
                    genDetails.maritalStatusId = 2
                    genDetails.spouseName = hof.firstName
                    ben.genDetails = genDetails
                    ben.isMarried = true
                    ben.isSpouseAdded = true

                    val hofGenDetails = hof.genDetails ?: BenRegGen()
                    hofGenDetails.maritalStatus = "Married"
                    hofGenDetails.maritalStatusId = 2
                    hofGenDetails.spouseName = ben.firstName
                    hof.genDetails = hofGenDetails
                    hof.isMarried = true
                    hof.isSpouseAdded = true
                    hof.processed = "U"
                    hof.serverUpdatedStatus = 2
                    hof.syncState = SyncState.UNSYNCED
                    benDao.updateBen(hof)
                }
            }
            ben.isDraft = false
            ben.processed = "U"
            ben.serverUpdatedStatus = 2
            ben.syncState = SyncState.UNSYNCED
            benDao.updateBen(ben)
            if (relationPosition == 19) {
                householdDao.getHousehold(householdId)?.let { household ->
                    val family = household.family ?: HouseholdFamily()
                    family.familyHeadName = ben.firstName
                    family.familyName = ben.lastName
                    family.familyHeadPhoneNo = ben.contactNumber
                    household.family = family
                    household.processed = "U"
                    household.serverUpdatedStatus = 2
                    householdDao.update(household)
                }
            }
        }
    }

    suspend fun getHousehold(hhId: Long): HouseholdCache? {
        return withContext(Dispatchers.IO) {
            householdDao.getHousehold(hhId)
        }

    }

    suspend fun getBeneficiaryRecord(benId: Long, hhId: Long): BenRegCache? {
        return withContext(Dispatchers.IO) {
            if (benId == 0L)
                return@withContext null
            benDao.getBen(hhId, benId)
        }

    }

    private suspend fun extractBenId(): BeneficiaryIdsAvail {
        return withContext(Dispatchers.IO) {
            val user =
                preferenceDao.getLoggedInUser()
                    ?: throw IllegalStateException("No user logged in!!")

            val benIdObj = benIdGenDao.getEntry(user.userId)
            benIdGenDao.delete(benIdObj)
            benIdObj
        }

    }

    suspend fun getBenIdsGeneratedFromServer(maxCount: Int = Konstants.benIdCapacity) {
        val user =
            preferenceDao.getLoggedInUser() ?: throw IllegalStateException("No user logged in!!")
        val benIdCount = benIdGenDao.count()
        if (benIdCount > Konstants.benIdWorkerTriggerLimit) return
        val count = maxCount - benIdCount
        getBenIdsFromLocal(count, user.userId)
//        getBenIdsFromServer(count, user)


    }

    private suspend fun getBenIdsFromLocal(count: Int, userId: Int) {
        val minBenId = min(benDao.getMinBenId() ?: -1L, -1L)
        val benIdList = mutableListOf<BeneficiaryIdsAvail>()
        for (benId in minBenId - count until minBenId) {
            benIdList.add(
                BeneficiaryIdsAvail(
                    userId = userId, benId = benId, benRegId = 0
                )
            )
        }
        benIdGenDao.insert(*benIdList.toTypedArray())
    }

    private suspend fun createBenIdAtServerByBeneficiarySending(
        ben: BenRegCache, user: User, locationRecord: LocationRecord
    ): Boolean {

        val sendingData = ben.asNetworkSendingModel(user, locationRecord, context)
        Timber.d("Amrit push beneficiary registration: benId=${ben.beneficiaryId}, hhId=${ben.householdId}")
        try {
            val response = tmcNetworkApiService.getBenIdFromBeneficiarySending(sendingData)
            val statusCode = response.code()
            val responseString = response.body()?.string()
            Timber.d("Amrit push beneficiary registration response: httpStatus=$statusCode, benId=${ben.beneficiaryId}")
            if (responseString != null) {
                val jsonObj = JSONObject(responseString)
                val errorMessage = jsonObj.optString("errorMessage", "")
                val responseStatusCode: Int = jsonObj.getInt("statusCode")
                if (responseStatusCode == 200) {
                    val jsonObjectData: JSONObject = jsonObj.getJSONObject("data")
                    val response = jsonObjectData.getString("response")
                    val newBenId = jsonObjectData.getString("benGenId").toLong()
                    val newBenRegId = jsonObjectData.getString("benRegId").toLong()
                    Timber.d("Amrit push beneficiary registration success: oldBenId=${ben.beneficiaryId}, newBenId=$newBenId, benRegId=$newBenRegId")
                    //FIX TO UPDATE IMAGE-NAME WITH NEW BEN-ID
                    val infantReg = infantRegRepo.getInfantRegFromChildBenId(ben.beneficiaryId)
                    infantReg?.let {
                        it.childBenId = newBenId
                        it.syncState = SyncState.UNSYNCED
                        if (it.processed != "N") it.processed = "U"
                        it.updatedDate = System.currentTimeMillis()
                    }
                    infantReg?.let { infantRegRepo.update(it) }
                    val photoUri = ImageUtils.renameImage(context, ben.beneficiaryId, newBenId)
                    // The DPDP consent captured at registration is re-keyed in the same
                    // transaction, so it cannot be left on the temporary id.
                    benDao.updateToFinalBenIdWithConsent(
                        hhId = ben.householdId,
                        oldId = ben.beneficiaryId,
                        newId = newBenId,
                        imageUri = photoUri,
                        newBenRegId = newBenRegId
                    )
                    formResponseJsonDao.updateVisitBenId(
                        oldBenId = ben.beneficiaryId,
                        newBenId = newBenId
                    )
                    //FIX TO MAP UPDATED BEN-ID FOR HOF
                    householdDao.getHousehold(ben.householdId)
                        ?.takeIf { it.benId == ben.beneficiaryId }?.let {
                            it.benId = newBenId
                            householdDao.update(it)
                        }
                    ben.beneficiaryId = newBenId
                    //FIX TO UPDATE INFANT-REG CHILD BEN ID

                    return true
                }
                Timber.e("Amrit push beneficiary registration failed: statusCode=$responseStatusCode, error=$errorMessage, benId=${ben.beneficiaryId}")
                if (responseStatusCode == 5002 || responseStatusCode ==401) {
                    if (userRepo.refreshTokenTmc(
                            user.userName, user.password
                        )
                    ) throw SocketTimeoutException("Refreshed Token")
                }
            } else {
                Timber.e("Amrit push beneficiary registration failed: response body is null, httpStatus=$statusCode, benId=${ben.beneficiaryId}")
            }
            throw IllegalStateException("Response undesired!")
        } catch (se: SocketTimeoutException) {
            if (se.message == "Refreshed Token") {
                return createBenIdAtServerByBeneficiarySending(ben, user, locationRecord)
            }
            Timber.e("Amrit push beneficiary registration timeout: benId=${ben.beneficiaryId}, error=$se")
            return false
        } catch (e: java.lang.Exception) {
            benDao.setSyncState(ben.householdId, ben.beneficiaryId, SyncState.UNSYNCED)
            Timber.e("Amrit push beneficiary registration error: benId=${ben.beneficiaryId}, error=$e")
            return false
        }
    }

    suspend fun processNewBen(): Boolean = processNewBenMutex.withLock {
        withContext(Dispatchers.IO) {
            val user =
                preferenceDao.getLoggedInUser()
                    ?: throw IllegalStateException("No user logged in!!")

            val benList = benDao.getAllUnsyncedBen()
            Timber.d("YTR 420 $benList")
            Timber.d("YTR 420 ${benList.size}")

            benList.forEach {
                Timber.d("START: ${it.beneficiaryId}")

                createBenIdAtServerByBeneficiarySending(it, user, it.locationRecord)
                Timber.d("YTR 429 $it")
//                Timber.d("END: ${it.beneficiaryId} result=$result")
            }

            val updateBenList = benDao.getAllBenForSyncWithServer()

            // CHUNKED PUSH: uploading every unsynced beneficiary in one request
            // overflows the server body-size limit once records
            // accumulate, permanently stalling sync. Split into fixed-size
            // batches so each batch uploads independently and one oversized/
            // failed batch can't block the rest.
            var totalSucceeded = 0
            var totalFailed = 0
            // FLW-1250: households whose migration log is already in a batch of this run, so
            // the same log is not sent twice when a household's members span batches.
            val migrationLogAttached = mutableSetOf<Long>()
            updateBenList.chunked(BEN_SYNC_BATCH_SIZE).forEach { chunk ->
                val (succeeded, failed) = uploadBenBatch(chunk, user, migrationLogAttached)
                totalSucceeded += succeeded
                totalFailed += failed
            }
            pushMemberlessMigrantHouseholds(user)
            // The worker still returns true (failed records are marked via
            // benSyncWithServerFailed and retry on the next cycle).
            Timber.d("Beneficiary sync complete: $totalSucceeded succeeded, $totalFailed failed out of ${updateBenList.size}")
            return@withContext true
        }
    }

    /**
     * Uploads a single batch of beneficiaries (with their correlated household
     * and kid records). On HTTP 413 the batch is split in half and retried
     * recursively; a single record that is still too large is marked failed and
     * logged. Returns (succeeded, failed) beneficiary counts.
     */
    private suspend fun uploadBenBatch(
        benCacheList: List<BenRegCache>,
        user: User,
        migrationLogAttached: MutableSet<Long> = mutableSetOf(),
    ): Pair<Int, Int> {
        if (benCacheList.isEmpty()) return 0 to 0
        val attachedHere = mutableSetOf<Long>()
        val migrationLogIds = mutableListOf<Long>()

        val benNetworkPostList = mutableSetOf<BenPost>()
        val householdNetworkPostList = mutableSetOf<HouseholdNetwork>()
        val kidNetworkPostList = mutableSetOf<BenRegKidNetwork>()

        benCacheList.forEach {
            benDao.setSyncState(it.householdId, it.beneficiaryId, SyncState.SYNCING)
            benNetworkPostList.add(it.asNetworkPostModel(context, user))
            if (it.householdId != 0L && householdNetworkPostList.none { h -> h.householdId == it.householdId.toString() })
                householdDao.getHousehold(it.householdId)?.let { household ->
                    // FLW-1250: the household's unsynced migration status changes go out once per run
                    val history = householdDao.getMigrationLog(household.householdId)
                    val log = if (migrationLogAttached.add(household.householdId)) {
                        attachedHere.add(household.householdId)
                        history.filter { l -> l.syncState == SyncState.UNSYNCED }
                            .also { logs -> migrationLogIds.addAll(logs.map { l -> l.id }) }
                    } else emptyList()
                    householdNetworkPostList.add(household.asNetworkModel(user, log, history))
                }
            try {
                if (it.ageUnitId != 3 || it.age < 15) kidNetworkPostList.add(
                    it.asKidNetworkModel(user)
                )
            } catch (e: java.lang.Exception) {
                Timber.e("caught error in adding kidDetails : $e")
            }
        }

        val benIds = benNetworkPostList.map { it.benId }.toLongArray()

        return when (postDataToAmritServer(
            benNetworkPostList, householdNetworkPostList, kidNetworkPostList
        )) {
            UploadResult.SUCCESS -> {
                if (migrationLogIds.isNotEmpty()) householdDao.markMigrationLogSynced(migrationLogIds)
                Timber.d("Beneficiary batch push succeeded: ${benNetworkPostList.size} ben records, ${householdNetworkPostList.size} household records")
                benNetworkPostList.size to 0
            }

            UploadResult.FAILED -> {
                // Logs stay unsynced; let a later batch of this run carry them.
                migrationLogAttached.removeAll(attachedHere)
                if (benIds.isNotEmpty()) benDao.benSyncWithServerFailed(*benIds)
                Timber.e("Beneficiary batch push FAILED: ${benNetworkPostList.size} ben records, ${householdNetworkPostList.size} household records")
                0 to benNetworkPostList.size
            }

            UploadResult.PAYLOAD_TOO_LARGE -> {
                if (benCacheList.size <= 1) {
                    migrationLogAttached.removeAll(attachedHere)
                    // Cannot split further — a single record exceeds the limit.
                    if (benIds.isNotEmpty()) benDao.benSyncWithServerFailed(*benIds)
                    Timber.e("Beneficiary push FAILED: single record exceeds server payload limit (HTTP 413), benIds=${benIds.toList()}")
                    return 0 to benCacheList.size
                }
                val mid = benCacheList.size / 2
                Timber.w("Beneficiary batch too large (HTTP 413), splitting ${benCacheList.size} -> ${mid} + ${benCacheList.size - mid}")
                migrationLogAttached.removeAll(attachedHere)
                val (s1, f1) = uploadBenBatch(benCacheList.subList(0, mid), user, migrationLogAttached)
                val (s2, f2) = uploadBenBatch(benCacheList.subList(mid, benCacheList.size), user, migrationLogAttached)
                (s1 + s2) to (f1 + f2)
            }
        }
    }

    /**
     * FLW-1250: a migrant household with no registered member (or whose members are not
     * being pushed) never goes out with the beneficiary push. Send it on its own, with
     * an empty beneficiary list, together with its unsynced migration status changes.
     */
    private suspend fun pushMemberlessMigrantHouseholds(user: User) {
        val households = householdDao.getMemberlessMigrantHouseholdsToPush()
        households.chunked(BEN_SYNC_BATCH_SIZE).forEach { chunk ->
            val logIds = mutableListOf<Long>()
            val networkSet = chunk.map { household ->
                val history = householdDao.getMigrationLog(household.householdId)
                val log = history.filter { it.syncState == SyncState.UNSYNCED }
                logIds.addAll(log.map { it.id })
                household.asNetworkModel(user, log, history)
            }.toMutableSet()
            val result = postDataToAmritServer(mutableSetOf(), networkSet, mutableSetOf())
            if (result == UploadResult.SUCCESS) {
                if (logIds.isNotEmpty()) householdDao.markMigrationLogSynced(logIds)
            } else {
                Timber.e("Memberless migrant household push failed: $result, hhIds=${chunk.map { it.householdId }}")
            }
        }
    }

    private suspend fun postDataToAmritServer(
        benNetworkPostSet: MutableSet<BenPost>,
        householdNetworkPostSet: MutableSet<HouseholdNetwork>,
        kidNetworkPostSet: MutableSet<BenRegKidNetwork>,
        retryCount: Int = 3,
    ): UploadResult {
        if (benNetworkPostSet.isEmpty() && householdNetworkPostSet.isEmpty() && kidNetworkPostSet.isEmpty()) return UploadResult.SUCCESS
        val benIds = benNetworkPostSet.map { it.benId }
        val hhIds = householdNetworkPostSet.map { it.householdId }
        Timber.d("Amrit push syncDataToAmrit: sending ${benNetworkPostSet.size} ben(s) $benIds, ${householdNetworkPostSet.size} hh(s) $hhIds, ${kidNetworkPostSet.size} kid(s)")
        val rmnchData = SendingRMNCHData(
            householdNetworkPostSet.toList(),
            benNetworkPostSet.toList(),
            emptyList(),
            kidNetworkPostSet.toList()
        )
        try {
            val response = tmcNetworkApiService.submitRmnchDataAmrit(rmnchData)
            val statusCode = response.code()
            Timber.d("Amrit push syncDataToAmrit response: httpStatus=$statusCode")

            if (statusCode == 200) {

                val responseString: String? = response.body()?.string()
                if (responseString != null) {
                    val jsonObj = JSONObject(responseString)
                    val responseStatusCode = jsonObj.getInt("statusCode")
                    val errorMessage = jsonObj.optString("errorMessage", "")
                    if (responseStatusCode == 200) {
                        Timber.d("Amrit push syncDataToAmrit success: $jsonObj")
                        val benToUpdateList =
                            benNetworkPostSet.takeIf { it.isNotEmpty() }?.map { it.benId }
                                ?.toTypedArray()?.toLongArray()
                        val hhToUpdateList = householdNetworkPostSet.takeIf { it.isNotEmpty() }
                            ?.map { it.householdId.toLong() }?.toTypedArray()?.toLongArray()
                        Timber.d("Amrit push syncDataToAmrit marking synced: benIds=${benToUpdateList?.toList()}, hhIds=${hhToUpdateList?.toList()}")
                        benToUpdateList?.let {
                            benDao.benSyncedWithServer(*it)
                            Timber.d("Amrit push syncDataToAmrit DB updated: benIds=${it.toList()}")
                        }
                        hhToUpdateList?.let { householdDao.householdSyncedWithServer(*it) }
                        return UploadResult.SUCCESS
                    } else if (responseStatusCode == 5002 || responseStatusCode ==401)  {
                        val user = preferenceDao.getLoggedInUser()
                            ?: throw IllegalStateException("User not logged in according to db")
                        if (userRepo.refreshTokenTmc(
                                user.userName, user.password
                            )
                        ) throw SocketTimeoutException("Refreshed Token!")
                        else throw IllegalStateException("User seems to be logged out and refresh token not working!!!!")
                    }
                    Timber.e("Amrit push syncDataToAmrit failed: statusCode=$responseStatusCode, error=$errorMessage")
                } else {
                    Timber.e("Amrit push syncDataToAmrit failed: response body is null, httpStatus=$statusCode")
                }
            } else if (statusCode == 413) {
                // Payload Too Large — signal the caller to split this batch.
                Timber.w("Amrit push syncDataToAmrit payload too large: httpStatus=413, ${benNetworkPostSet.size} ben(s)")
                return UploadResult.PAYLOAD_TOO_LARGE
            }
            Timber.w("Amrit push syncDataToAmrit bad response: httpStatus=$statusCode, benIds=$benIds")
            return UploadResult.FAILED
        } catch (e: SocketTimeoutException) {
            Timber.e("Amrit push syncDataToAmrit timeout: benIds=$benIds, error=$e")
            if (retryCount > 0) return postDataToAmritServer(
                benNetworkPostSet, householdNetworkPostSet, kidNetworkPostSet, retryCount - 1
            )
            Timber.e("Amrit push syncDataToAmrit: max retries exhausted")
            return UploadResult.FAILED
        } catch (e: JSONException) {
            Timber.e("Amrit push syncDataToAmrit JSON error: benIds=$benIds, error=$e")
            return UploadResult.FAILED
        } catch (e: java.lang.Exception) {
            Timber.e("Amrit push syncDataToAmrit error: benIds=$benIds, error=$e")
            return UploadResult.FAILED
        }
    }


    suspend fun deactivateHouseHold(
        benNetworkPostSet: List<BenRegCache>,
        householdNetworkPostSet: HouseholdNetwork,
        retryCount: Int = 3,
    ): Boolean {
        val user = preferenceDao.getLoggedInUser() ?: throw IllegalStateException("No user logged in!!")
        val benNetworkPostList: List<BenPost> =
            benNetworkPostSet.map {
                it.asNetworkPostModel(context, user)
            }


        val rmnchData = SendingRMNCHData(
            listOf(householdNetworkPostSet),
            benNetworkPostList
        )
        try {
            val response = tmcNetworkApiService.submitRmnchDataAmrit(rmnchData)
            val statusCode = response.code()

            if (statusCode == 200) {

                val responseString: String? = response.body()?.string()
                if (responseString != null) {
                    val jsonObj = JSONObject(responseString)
                    val responseStatusCode = jsonObj.getInt("statusCode")
                    val errorMessage = jsonObj.optString("errorMessage", "")
                    if (responseStatusCode == 200) {
                        Timber.d("response : $jsonObj")
                        WorkerUtils.triggerAmritPullWorker(context)
                        return true
                    } else if (responseStatusCode == 5002) {
                        val user = preferenceDao.getLoggedInUser()
                            ?: throw IllegalStateException("User not logged in according to db")
                        if (userRepo.refreshTokenTmc(
                                user.userName, user.password
                            )
                        ) throw SocketTimeoutException("Refreshed Token!")
                        else throw IllegalStateException("User seems to be logged out and refresh token not working!!!!")
                    }
                }
            }
            Timber.w("Bad Response from server, need to check $householdNetworkPostSet")
            return false
        } catch (e: SocketTimeoutException) {
            Timber.e("Caught exception $e here")
            if (retryCount > 0) return deactivateHouseHold(
                benNetworkPostSet, householdNetworkPostSet, retryCount - 1
            )
            Timber.e("deactivateHouseHold: max retries exhausted")
            return false
        } catch (e: JSONException) {
            Timber.e("Caught exception $e here")
            return false
        } catch (e: java.lang.Exception) {
            Timber.e("Caught exception $e here")
            return false
        }
    }

    suspend fun deactivateBeneficiary(
        benNetworkPostSet: List<BenRegCache>,
        retryCount: Int = 3,
    ): Boolean {
        val user = preferenceDao.getLoggedInUser() ?: throw IllegalStateException("No user logged in!!")
        val benNetworkPostList: List<BenPost> =
            benNetworkPostSet.map {
                it.asNetworkPostModel(context, user)
            }


        val rmnchData = SendingRMNCHData(
            //   listOf(householdNetworkPostSet),
            benficieryRegistrationData= benNetworkPostList
        )
        try {
            val response = tmcNetworkApiService.submitRmnchDataAmrit(rmnchData)
            val statusCode = response.code()

            if (statusCode == 200) {

                val responseString: String? = response.body()?.string()
                if (responseString != null) {
                    val jsonObj = JSONObject(responseString)
                    val responseStatusCode = jsonObj.getInt("statusCode")
                    val errorMessage = jsonObj.optString("errorMessage", "")
                    if (responseStatusCode == 200) {
                        Timber.d("response : $jsonObj")
                        WorkerUtils.triggerAmritPullWorker(context)
                        return true
                    } else if (responseStatusCode == 5002) {
                        val user = preferenceDao.getLoggedInUser()
                            ?: throw IllegalStateException("User not logged in according to db")
                        if (userRepo.refreshTokenTmc(
                                user.userName, user.password
                            )
                        ) throw SocketTimeoutException("Refreshed Token!")
                        else throw IllegalStateException("User seems to be logged out and refresh token not working!!!!")
                    }
                }
            }
            Timber.w("Bad Response from server, need to check $benNetworkPostList")
            return false
        } catch (e: SocketTimeoutException) {
            Timber.e("Caught exception $e here")
            if (retryCount > 0) return deactivateBeneficiary(
                benNetworkPostSet, retryCount - 1
            )
            Timber.e("deactivateBeneficiary: max retries exhausted")
            return false
        } catch (e: JSONException) {
            Timber.e("Caught exception $e here")
            return false
        } catch (e: java.lang.Exception) {
            Timber.e("Caught exception $e here")
            return false
        }
    }

    suspend fun getBeneficiariesFromServerForWorker(pageNumber: Int): Int {
        Timber.d("=====1234:getBeneficiariesFromServerForWorker : $pageNumber")
        return withContext(Dispatchers.IO) {
            val user =
                preferenceDao.getLoggedInUser()
                    ?: throw IllegalStateException("No user logged in!!")
            val lastTimeStamp = preferenceDao.getLastSyncedTimeStamp()
            try {
                val response = tmcNetworkApiService.getBeneficiaries(
                    GetDataPaginatedRequest(
                        user.userId,
                        pageNumber,
                        getCurrentDate(lastTimeStamp),
                        getCurrentDate()
                    )
                )
                val statusCode = response.code()
                if (statusCode == 200) {
                    val responseString = response.body()?.string()
                    if (responseString != null) {
                        val jsonObj = JSONObject(responseString)

                        val errorMessage = jsonObj.optString("errorMessage", "")
                        val responseStatusCode = jsonObj.getInt("statusCode")
                        Timber.d("Pull from amrit page $pageNumber response status : $responseStatusCode")
                        when (responseStatusCode) {
                            200 -> {

                                val dataObj = jsonObj.getJSONObject("data")
                                val pageSize = dataObj.getInt("totalPage")

//                                HelperUtil.allPagesContent.append("Page $pageNumber:\n")
//                                HelperUtil.allPagesContent.append(responseString)
//                                HelperUtil.allPagesContent.append("\n")

                                try {
                                    persistDownsyncHouseholds(
                                        getHouseholdCacheFromServerResponse(responseString)
                                    )
                                } catch (e: Exception) {
                                    Timber.d("HouseHold entries not synced $e")
                                    return@withContext 0
                                }
                                val benCacheList = getBenCacheFromServerResponse(responseString)

                                benDao.upsert(*benCacheList.toTypedArray())
                                // FLW-1250: registered members never exceed the total
                                householdDao.raiseTotalsToRegisteredCount()

                                Timber.d("GeTBenDataList: $pageSize")
                                return@withContext pageSize
                            }

                            401,5002 -> {
                                if (pageNumber == 0 && userRepo.refreshTokenTmc(
                                        user.userName, user.password
                                    )
                                ) throw SocketTimeoutException("Refreshed Token!")
                                else throw IllegalStateException("User Logged out!!")
                            }

                            5000 -> {
                                // HelperUtil.saveApiResponseToDownloads(context, "9864880049_getBeneficiaryData_response.txt", HelperUtil.allPagesContent.toString())

                                if (errorMessage == "No record found") return@withContext 0
                            }

                            else -> {
                                throw IllegalStateException("$responseStatusCode received, dont know what todo!?")
                            }
                        }
                    }
                }

            } catch (e: SocketTimeoutException) {
                Timber.e("get_ben error : $e")
                return@withContext -2

            } catch (e: java.lang.IllegalStateException) {
                Timber.e("get_ben error : $e")
                return@withContext -1
            }
            -1
        }
    }


    suspend fun getBeneficiariesFromServer(pageNumber: Int): Pair<Int, MutableList<BenBasicDomain>> {
        return withContext(Dispatchers.IO) {
            val benDataList = mutableListOf<BenBasicDomain>()
            val user =
                preferenceDao.getLoggedInUser()
                    ?: throw IllegalStateException("No user logged in!!")
            try {
                val response = tmcNetworkApiService.getBeneficiaries(
                    GetDataPaginatedRequest(
                        user.userId,
                        pageNumber,
                        "2020-10-20T15:50:45.000Z",
                        getCurrentDate()
                    )
                )
                val statusCode = response.code()
                if (statusCode == 200) {
                    val responseString = response.body()?.string()
                    if (responseString != null) {
                        val jsonObj = JSONObject(responseString)

                        val errorMessage = jsonObj.optString("errorMessage", "")
                        val responseStatusCode = jsonObj.getInt("statusCode")
                        if (responseStatusCode == 200) {
                            val dataObj = jsonObj.getJSONObject("data")
                            val jsonArray = dataObj.getJSONArray("data")
                            val pageSize = dataObj.getInt("totalPage")

                            if (jsonArray.length() != 0) {

                                for (i in 0 until jsonArray.length()) {
                                    val jsonObject = jsonArray.getJSONObject(i)
                                    val houseDataObj = jsonObject.getJSONObject("householdDetails")
                                    val benDataObj = jsonObject.getJSONObject("beneficiaryDetails")

                                    val benId =
                                        if (jsonObject.has("benficieryid")) jsonObject.getLong("benficieryid") else -1L
                                    val hhId =
                                        if (jsonObject.has("houseoldId")) jsonObject.getLong("houseoldId") else -1L
                                    if (hhId == -1L || benId == -1L) {
                                        continue
                                    }
                                    val benExists = benDao.getBen(hhId, benId) != null

                                    benDataList.add(
                                        BenBasicDomain(
                                            benId = jsonObject.getLong("benficieryid"),
                                            hhId = jsonObject.getLong("houseoldId"),
                                            isDeath = if (jsonObject.has("isDeath")) jsonObject.optBoolean(
                                                "isDeath"
                                            ) else false,

                                            isDeathValue = jsonObject.optString("isDeath", null)
                                                .takeIf { !it.isNullOrEmpty() },

                                            dateOfDeath = jsonObject.optString("dateOfDeath", null)
                                                .takeIf { !it.isNullOrEmpty() },

                                            timeOfDeath = jsonObject.optString("timeOfDeath", null)
                                                .takeIf { !it.isNullOrEmpty() },

                                            reasonOfDeath = jsonObject.optString(
                                                "reasonOfDeath",
                                                null
                                            ).takeIf { !it.isNullOrEmpty() },

                                            reasonOfDeathId = if (jsonObject.has("reasonOfDeathId")) {
                                                jsonObject.optInt("reasonOfDeathId")
                                                    .takeIf { it != 0 } ?: -1
                                            } else -1,

                                            placeOfDeath = jsonObject.optString(
                                                "placeOfDeath",
                                                null
                                            ).takeIf { !it.isNullOrEmpty() },

                                            placeOfDeathId = if (jsonObject.has("placeOfDeathId")) {
                                                jsonObject.optInt("placeOfDeathId")
                                                    .takeIf { it != 0 } ?: -1
                                            } else -1,

                                            otherPlaceOfDeath = jsonObject.optString(
                                                "otherPlaceOfDeath",
                                                null
                                            ).takeIf { !it.isNullOrEmpty() },


                                            regDate = benDataObj.getString("registrationDate"),
                                            benName = benDataObj.getString("firstName"),
                                            benSurname = benDataObj.getString("lastName"),
                                            gender = benDataObj.getString("gender"),
                                            age = benDataObj.getInt("age").toString(),
                                            mobileNo = benDataObj.getString("contact_number"),
                                            fatherName = benDataObj.getString("fatherName"),
                                            familyHeadName = houseDataObj.optString("familyHeadName", ""),
                                            rchId = benDataObj.getString("rchid"),
                                            hrpStatus = benDataObj.getBoolean("hrpStatus"),
                                            syncState = if (benExists) SyncState.SYNCED else SyncState.SYNCING,
                                            dob = 0L,
                                            relToHeadId = 0,
                                            isConsent = false,
                                            isSpouseAdded = false,
                                            isChildrenAdded = false,
                                            isMarried = false,
                                            reproductiveStatusId =  benDataObj.getInt("reproductiveStatusId"),
                                            createdDate = try {
                                                if (benDataObj.has("createdDate") && !benDataObj.isNull("createdDate"))
                                                    getLongFromDate(benDataObj.getString("createdDate")) else null
                                            } catch (_: Exception) { null },
                                            updatedDate = try {
                                                if (benDataObj.has("updatedDate") && !benDataObj.isNull("updatedDate"))
                                                    getLongFromDate(benDataObj.getString("updatedDate")) else null
                                            } catch (_: Exception) { null },
                                            regDateMillis = try {
                                                if (benDataObj.has("registrationDate") && !benDataObj.isNull("registrationDate"))
                                                    getLongFromDate(benDataObj.getString("registrationDate")) else 0L
                                            } catch (_: Exception) { 0L },
                                        )
                                    )
                                }
                                try {
                                    persistDownsyncHouseholds(
                                        getHouseholdCacheFromServerResponse(responseString)
                                    )
                                } catch (e: Exception) {
                                    Timber.d("HouseHold entries not synced $e")
                                    return@withContext Pair(0, benDataList)
                                }
                                val benCacheList = getBenCacheFromServerResponse(responseString)
                                benDao.upsert(*benCacheList.toTypedArray())
                                // FLW-1250: registered members never exceed the total
                                householdDao.raiseTotalsToRegisteredCount()

                                benDataList.sortByDescending { it.lifoMillis() }
                                Timber.d("GeTBenDataList: $pageSize $benDataList")
                                return@withContext Pair(pageSize, benDataList)
                            }
                            throw IllegalStateException("Response code !-100")
                        } else {
                            Timber.e("getBenData() returned error message : $errorMessage")
                            throw IllegalStateException("Response code !-100")
                        }
                    }
                }

            } catch (e: Exception) {
                Timber.e("get_ben error : $e")
            }
            Timber.d("get_ben data : $benDataList")
            Pair(0, benDataList)
        }
    }

    suspend fun getGeneralOPDBeneficiariesFromServertoWorker(pageNumber: Int): Int {
        Timber.d("=====1234:getBeneficiariesFromServerForWorker : $pageNumber")
        return withContext(Dispatchers.IO) {
            val user =
                preferenceDao.getLoggedInUser()
                    ?: throw IllegalStateException("No user logged in!!")
            val lastTimeStamp = preferenceDao.getLastSyncedTimeStamp()
            try {
                val response = tmcNetworkApiService.getgeneralOPDBeneficiaries(
                    GetDataPaginatedRequestForGeneralOPD(
                        user.userId,
                        user.villages[0].id,
                        user.userName,
                        user.userId,
                        pageNumber,
                        getCurrentDate(lastTimeStamp),
                        getCurrentDate(),

                        )
                )
                val statusCode = response.code()
                if (statusCode == 200) {
                    val responseString = response.body()?.string()
                    if (responseString != null) {
                        val jsonObj = JSONObject(responseString)

                        val errorMessage = jsonObj.optString("errorMessage", "")
                        if (!jsonObj.has("statusCode")) {
                            Timber.e("GeneralOPD response missing statusCode. Raw response: $responseString")
                            return@withContext -1
                        }
                        val responseStatusCode = jsonObj.optInt("statusCode", -1)
                        Timber.d("Pull from amrit page $pageNumber response status : $responseStatusCode")
                        when (responseStatusCode) {
                            200 -> {
                                try {
                                    val dataObj = jsonObj.getJSONObject("data")
                                    val entriesArray = dataObj.getJSONArray("entries")
                                    saveGeneralOPDData(entriesArray)
                                } catch (e: Exception) {
                                    Timber.d("GeneralOPD data not synced $e")
                                    return@withContext 0
                                }

                                return@withContext 1
                            }

                            5002 -> {
                                if (pageNumber == 0 && userRepo.refreshTokenTmc(
                                        user.userName, user.password
                                    )
                                ) throw SocketTimeoutException("Refreshed Token!")
                                else throw IllegalStateException("User Logged out!!")
                            }

                            5000 -> {
                                return@withContext 0
                            }

                            else -> {
                                Timber.e("GeneralOPD unexpected statusCode: $responseStatusCode, response: $responseString")
                                throw IllegalStateException("$responseStatusCode received, dont know what todo!?")
                            }
                        }
                    }
                }

            } catch (e: SocketTimeoutException) {
                Timber.e("get_ben error : $e")
                return@withContext -2
            } catch (e: JSONException) {
                Timber.e("JSON parsing error for GeneralOPD data: $e")
                return@withContext -1
            } catch (e: java.lang.IllegalStateException) {
                Timber.e("get_ben error : $e")
                return@withContext -1
            } catch (e: Exception) {
                Timber.e("get_general_opd unexpected error : $e")
                return@withContext -1
            }
            -1
        }
    }

    private suspend fun saveGeneralOPDData(dataObj: JSONArray) {
        val gson = Gson()
        val type = object : TypeToken<List<GeneralOPDNetwork>>() {}.type
        val networkList: List<GeneralOPDNetwork> = gson.fromJson(dataObj.toString(), type)
        val entityList = networkList.map { it.asGeneralCacheModel() }
        generalOpdDao.insertAll(entityList)

    }

    /** FLW-1250: migrant fields of a pulled household; null when the server did not send them. */
    private data class ServerMigration(
        val totalFamilyMembers: Int,
        val isMigrant: Boolean,
        val status: String?,
        val date: Long?,
    )

    private fun parseServerMigration(houseDataObj: JSONObject): ServerMigration? {
        if (houseDataObj.isNull("isMigrantHousehold")) return null // missing or null
        val isMigrant = houseDataObj.optBoolean("isMigrantHousehold", false)
        val status = if (!isMigrant) null
        else MigrationStatus.fromServer(houseDataObj.optString("migrationStatus", "")) ?: MigrationStatus.IN
        val dateKey = if (status == MigrationStatus.OUT) "migrantOutDate" else "migrantInDate"
        val date = if (isMigrant && !houseDataObj.isNull(dateKey))
            parseServerDate(houseDataObj.getString(dateKey)) else null
        return ServerMigration(
            totalFamilyMembers = houseDataObj.optInt("totalHhMembers", 0).coerceAtLeast(0),
            isMigrant = isMigrant,
            status = status,
            date = date,
        )
    }

    /** Server dates come as "MMM dd, yyyy HH:mm:ss a" (as createdDate) or as ISO. */
    private fun parseServerDate(value: String): Long? {
        listOf("MMM dd, yyyy HH:mm:ss a", "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", "yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd")
            .forEach { pattern ->
                try {
                    SimpleDateFormat(pattern, Locale.ENGLISH).parse(value)?.let { return it.time }
                } catch (_: java.text.ParseException) {
                }
            }
        return null
    }

    private fun getLongFromDate(date: String): Long {
        val formatter = SimpleDateFormat("MMM dd, yyyy HH:mm:ss a", Locale.ENGLISH)
        val localDateTime = formatter.parse(date)
        return localDateTime?.time ?: 0
    }

    var count = 0
    private suspend fun getBenCacheFromServerResponse(response: String): MutableList<BenRegCache> {
        val jsonObj = JSONObject(response)
        val result = mutableListOf<BenRegCache>()

        val responseStatusCode = jsonObj.getInt("statusCode")
        if (responseStatusCode == 200) {
            val dataObj = jsonObj.getJSONObject("data")
            val jsonArray = dataObj.getJSONArray("data")

            if (jsonArray.length() != 0) {
                for (i in 0 until jsonArray.length()) {
                    val jsonObject = jsonArray.getJSONObject(i)
                    val benDataObj = jsonObject.getJSONObject("beneficiaryDetails")
                    val abhaHealthDetailsObj = jsonObject.getJSONObject("abhaHealthDetails")

                    val childDataObj = jsonObject.getJSONObject("bornbirthDeatils")
                    val benId =
                        if (jsonObject.has("benficieryid")) jsonObject.getLong("benficieryid") else -1L
                    val hhId =
                        if (jsonObject.has("houseoldId")) jsonObject.getLong("houseoldId") else -1L

                    if(benId == 700623622919L){
                        Timber.d("====5224::BenPull benId=$benId | benExists=${benDao.getBen(hhId, benId) != null} | has doYouHavechildren=${jsonObject.has("doYouHavechildren")} val=${jsonObject.optBoolean("doYouHavechildren")} | has isMarried=${jsonObject.has("isMarried")} val=${jsonObject.optBoolean("isMarried")} | has isSpouseAdded=${jsonObject.has("isSpouseAdded")} val=${jsonObject.optBoolean("isSpouseAdded")} | has isChildrenAdded=${jsonObject.has("isChildrenAdded")} val=${jsonObject.optBoolean("isChildrenAdded")} | has noOfchildren=${jsonObject.has("noOfchildren")} val=${jsonObject.optInt("noOfchildren")}")
                    }

                    if (benId == -1L || hhId == -1L) continue
                    val benExists = benDao.getBen(hhId, benId) != null

                    if (benExists) {
                        continue
                    }
                    // Non-household beneficiaries use householdId = 0. Recreate the
                    // local placeholder household after a reinstall so the foreign key
                    // remains valid when the beneficiary is inserted.
                    if (hhId == 0L && householdDao.getHousehold(0L) == null) {
                        val location = preferenceDao.getLocationRecord()
                        if (location != null) {
                            householdDao.upsert(
                                HouseholdCache(
                                    householdId = 0L,
                                    ashaId = preferenceDao.getLoggedInUser()?.userId ?: 0,
                                    locationRecord = location,
                                    processed = "P",
                                    isDraft = true
                                )
                            )
                        }
                    }

                    val hhExists = hhId == 0L || householdDao.getHousehold(hhId) != null

                    if (!hhExists) {
                        continue
                    }

                    try {
                        result.add(
                            BenRegCache(
                                householdId = jsonObject.getLong("houseoldId"),
                                beneficiaryId = jsonObject.getLong("benficieryid"),
                                isDeath = if (jsonObject.has("isDeath")) jsonObject.optBoolean("isDeath") else false,
                                isDeathValue = jsonObject.optString("isDeath", null)
                                    .takeIf { !it.isNullOrEmpty() },
                                dateOfDeath = jsonObject.optString("dateOfDeath", null)
                                    .takeIf { !it.isNullOrEmpty() },
                                timeOfDeath = jsonObject.optString("timeOfDeath", null)
                                    .takeIf { !it.isNullOrEmpty() },
                                reasonOfDeath = jsonObject.optString("reasonOfDeath", null)
                                    .takeIf { !it.isNullOrEmpty() },
                                reasonOfDeathId = if (jsonObject.has("reasonOfDeathId")) {
                                    jsonObject.optInt("reasonOfDeathId").takeIf { it != 0 } ?: -1
                                } else -1,

                                placeOfDeath = jsonObject.optString("placeOfDeath", null)
                                    .takeIf { !it.isNullOrEmpty() },

                                placeOfDeathId = if (jsonObject.has("placeOfDeathId")) {
                                    jsonObject.optInt("placeOfDeathId").takeIf { it != 0 } ?: -1
                                } else -1,

                                otherPlaceOfDeath = jsonObject.optString("otherPlaceOfDeath", null)
                                    .takeIf { !it.isNullOrEmpty() },


                                ashaId = jsonObject.getInt("ashaId"),
                                benRegId = jsonObject.getLong("BenRegId"),
                                isNewAbha = if (abhaHealthDetailsObj.has("isNewAbha")) abhaHealthDetailsObj.getBoolean(
                                    "isNewAbha"
                                ) else false,
                                age = benDataObj.getInt("age"),
                                isDeactivate = if (benDataObj.has("isDeactivate")) benDataObj.getBoolean("isDeactivate") else false,
                                ageUnit = if (benDataObj.has("gender")) {
                                    when (benDataObj.getString("age_unit")) {
                                        "Years" -> AgeUnit.YEARS
                                        "Months" -> AgeUnit.MONTHS
                                        "Days" -> AgeUnit.DAYS
                                        else -> AgeUnit.YEARS
                                    }
                                } else null,
                                ageUnitId = when (benDataObj.getString("age_unit")) {
                                    "Years" -> 3
                                    "Months" -> 2
                                    "Days" -> 1
                                    else -> 3
                                },
                                isKid = !(benDataObj.getString("age_unit") == "Years" && benDataObj.getInt(
                                    "age"
                                ) > 14),
                                isAdult = (benDataObj.getString("age_unit") == "Years" && benDataObj.getInt(
                                    "age"
                                ) > 14),
                                regDate = if (benDataObj.has("registrationDate")) getLongFromDate(
                                    benDataObj.getString("registrationDate")
                                ) else 0,
                                firstName = if (benDataObj.has("firstName")) benDataObj.getString("firstName") else null,
                                lastName = if (benDataObj.has("lastName")) benDataObj.getString("lastName") else null,
                                genderId = benDataObj.getInt("genderId"),
                                gender = if (benDataObj.has("gender")) {
                                    when (benDataObj.getInt("genderId")) {
                                        1 -> Gender.MALE
                                        2 -> Gender.FEMALE
                                        3 -> Gender.TRANSGENDER
                                        else -> Gender.MALE
                                    }
                                } else null,
                                dob = getLongFromDate(benDataObj.getString("dob")),

                                fatherName = if (benDataObj.has("fatherName")) benDataObj.getString(
                                    "fatherName"
                                ) else null,
                                motherName = if (benDataObj.has("motherName")) benDataObj.getString(
                                    "motherName"
                                ) else null,
                                familyHeadRelation = if (benDataObj.has("familyHeadRelation")) benDataObj.getString(
                                    "familyHeadRelation"
                                ) else null,
                                familyHeadRelationPosition = benDataObj.getInt("familyHeadRelationPosition"),
                                mobileNoOfRelation = if (benDataObj.has("mobilenoofRelation")) benDataObj.getString(
                                    "mobilenoofRelation"
                                ) else null,
                                mobileNoOfRelationId = if (benDataObj.has("mobilenoofRelationId")) benDataObj.getInt(
                                    "mobilenoofRelationId"
                                ) else 0,
                                mobileOthers = if (benDataObj.has("mobileOthers") && benDataObj.getString(
                                        "mobileOthers"
                                    ).isNotEmpty()
                                ) benDataObj.getString(
                                    "mobileOthers"
                                ) else null,
                                contactNumber = if (benDataObj.has("contact_number")) benDataObj.getString(
                                    "contact_number"
                                ).toLong() else 0,
                                literacyId = if (benDataObj.has("literacyId")) benDataObj.getInt("literacyId") else 0,
                                communityId = if (benDataObj.has("communityId")) benDataObj.getInt("communityId") else 0,
                                community = if (benDataObj.has("community")) benDataObj.getString("community") else null,
                                religion = if (benDataObj.has("religion")) benDataObj.getString("religion") else null,
                                religionId = if (benDataObj.has("religionID")) benDataObj.getInt("religionID") else 0,
                                religionOthers = if (benDataObj.has("religionOthers") && benDataObj.getString(
                                        "religionOthers"
                                    ).isNotEmpty()
                                ) benDataObj.getString(
                                    "religionOthers"
                                ) else null,
                                rchId = if (benDataObj.has("rchid")) benDataObj.getString("rchid") else null,
                                latitude = benDataObj.getDouble("latitude"),
                                longitude = benDataObj.getDouble("longitude"),
                                aadharNum = if (benDataObj.has("aadhaNo")) benDataObj.getString("aadhaNo") else null,
                                aadharNumId = benDataObj.getInt("aadha_noId"),
                                hasAadhar = if (benDataObj.has("aadhaNo")) benDataObj.getString("aadhaNo") != "" else false,
                                hasAadharId = if (benDataObj.getInt("aadha_noId") == 1) 1 else 0,
                                bankAccount = if (benDataObj.has("bankAccount")) benDataObj.getString(
                                    "bankAccount"
                                ) else null,
                                nameOfBank = if (benDataObj.has("nameOfBank")) benDataObj.getString(
                                    "nameOfBank"
                                ) else null,
                                ifscCode = if (benDataObj.has("ifscCode")) benDataObj.getString("ifscCode") else null,
                                needOpCareId = if (benDataObj.has("need_opcareId")) benDataObj.getInt(
                                    "need_opcareId"
                                ) else 0,
                                ncdPriority = if (benDataObj.has("ncd_priority")) benDataObj.getInt(
                                    "ncd_priority"
                                ) else 0,
                                guidelineId = if (benDataObj.has("guidelineId")) benDataObj.getString(
                                    "guidelineId"
                                ) else null,
                                isHrpStatus = if (benDataObj.has("hrpStatus")) benDataObj.getBoolean(
                                    "hrpStatus"
                                ) else false,
                                locationRecord = LocationRecord(
                                    country = preferenceDao.getLocationRecord()!!.country,
                                    state = LocationEntity(
                                        benDataObj.getInt("stateId"),
                                        benDataObj.getString("stateName"),
                                    ),
                                    district = LocationEntity(
                                        benDataObj.getInt("districtid"),
                                        benDataObj.getString("districtname"),
                                    ),
                                    block = LocationEntity(
                                        benDataObj.getInt("blockId"),
                                        benDataObj.getString("blockName"),
                                    ),
                                    village = LocationEntity(
                                        benDataObj.getInt("villageId"),
                                        benDataObj.getString("villageName"),
                                    ),
                                ),
                                processed = "P",
                                serverUpdatedStatus = 1,
                                createdBy = benDataObj.getString("createdBy"),
                                updatedBy = if (benDataObj.has("updatedBy")) benDataObj.getString("updatedBy") else benDataObj.getString(
                                    "createdBy"
                                ),
                                createdDate = getLongFromDate(benDataObj.getString("createdDate")),
                                updatedDate = getLongFromDate(
                                    if (benDataObj.has("updatedDate")) benDataObj.getString("updatedDate") else benDataObj.getString(
                                        "createdDate"
                                    )
                                ),
                                userImage = if (benDataObj.has("user_image"))
                                    ImageUtils.saveBenImageFromServerToStorage(
                                        context,
                                        benDataObj.getString("user_image"),
                                        benId
                                    ) else null,
                                kidDetails = if (childDataObj.length() == 0) null else BenRegKid(
                                    childRegisteredAWCId = if (benDataObj.has("childRegisteredAWCID")) benDataObj.getInt(
                                        "childRegisteredAWCID"
                                    ) else 0,
                                    childRegisteredSchoolId = if (benDataObj.has("childRegisteredSchoolID")) benDataObj.getInt(
                                        "childRegisteredSchoolID"
                                    ) else 0,
                                    typeOfSchoolId = if (benDataObj.has("typeofSchoolID")) benDataObj.getInt(
                                        "typeofSchoolID"
                                    ) else 0,
                                    birthPlace = if (childDataObj.has("birthPlace")) childDataObj.getString(
                                        "birthPlace"
                                    ) else null,
                                    birthPlaceId = if (childDataObj.has("birthPlaceid")) childDataObj.getInt(
                                        "birthPlaceid"
                                    ) else 0,
                                    facilityName = if (childDataObj.has("facilityName")) childDataObj.getString(
                                        "facilityName"
                                    ) else null,
                                    facilityId = if (childDataObj.has("facilityid")) childDataObj.getInt(
                                        "facilityid"
                                    ) else 0,
                                    facilityOther = if (childDataObj.has("facilityOther")) childDataObj.getString(
                                        "facilityOther"
                                    ) else null,
                                    placeName = if (childDataObj.has("placeName")) childDataObj.getString(
                                        "placeName"
                                    ) else null,
                                    conductedDelivery = if (childDataObj.has("conductedDelivery")) childDataObj.getString(
                                        "conductedDelivery"
                                    ) else null,
                                    conductedDeliveryId = if (childDataObj.has("conductedDeliveryid")) childDataObj.getInt(
                                        "conductedDeliveryid"
                                    ) else 0,
                                    conductedDeliveryOther = if (childDataObj.has("conductedDeliveryOther")) childDataObj.getString(
                                        "conductedDeliveryOther"
                                    ) else null,
                                    deliveryType = if (childDataObj.has("deliveryType")) childDataObj.getString(
                                        "deliveryType"
                                    ) else null,
                                    deliveryTypeId = if (childDataObj.has("deliveryTypeid")) childDataObj.getInt(
                                        "deliveryTypeid"
                                    ) else 0,
                                    complications = if (childDataObj.has("complecations")) childDataObj.getString(
                                        "complecations"
                                    ) else null,
                                    complicationsId = if (childDataObj.has("complecationsid")) childDataObj.getInt(
                                        "complecationsid"
                                    ) else 0,
                                    complicationsOther = if (childDataObj.has("complicationsOther")) childDataObj.getString(
                                        "complicationsOther"
                                    ) else null,
                                    term = if (childDataObj.has("term")) childDataObj.getString("term") else null,
                                    termId = if (childDataObj.has("termid")) childDataObj.getInt("termid") else 0,
                                    gestationalAgeId = if (childDataObj.has("gestationalAgeid")) childDataObj.getInt(
                                        "gestationalAgeid"
                                    ) else 0,
                                    corticosteroidGivenMotherId = if (childDataObj.has("corticosteroidGivenMotherid")) childDataObj.getInt(
                                        "corticosteroidGivenMotherid"
                                    ) else 0,
                                    criedImmediately = if (childDataObj.has("criedImmediately")) childDataObj.getString(
                                        "criedImmediately"
                                    ) else null,
                                    criedImmediatelyId = if (childDataObj.has("criedImmediatelyid")) childDataObj.getInt(
                                        "criedImmediatelyid"
                                    ) else 0,
                                    birthDefects = if (childDataObj.has("birthDefects")) childDataObj.getString(
                                        "birthDefects"
                                    ) else null,
                                    birthDefectsId = if (childDataObj.has("birthDefectsid")) childDataObj.getInt(
                                        "birthDefectsid"
                                    ) else 0,
                                    birthDefectsOthers = if (childDataObj.has("birthDefectsOthers")) childDataObj.getString(
                                        "birthDefectsOthers"
                                    ) else null,
                                    heightAtBirth = if (childDataObj.has("heightAtBirth")) childDataObj.getDouble(
                                        "heightAtBirth"
                                    ) else 0.0,
                                    weightAtBirth = if (childDataObj.has("weightAtBirth")) childDataObj.getDouble(
                                        "weightAtBirth"
                                    ) else 0.0,
                                    feedingStarted = if (childDataObj.has("feedingStarted")) childDataObj.getString(
                                        "feedingStarted"
                                    ) else null,
                                    feedingStartedId = if (childDataObj.has("feedingStartedid")) childDataObj.getInt(
                                        "feedingStartedid"
                                    ) else 0,
                                    birthDosage = if (childDataObj.has("birthDosage")) childDataObj.getString(
                                        "birthDosage"
                                    ) else null,
                                    birthDosageId = if (childDataObj.has("birthDosageid")) childDataObj.getInt(
                                        "birthDosageid"
                                    ) else 0,
                                    opvBatchNo = if (childDataObj.has("opvBatchNo")) childDataObj.getString(
                                        "opvBatchNo"
                                    ) else null,
                                    bcdBatchNo = if (childDataObj.has("bcdBatchNo")) childDataObj.getString(
                                        "bcdBatchNo"
                                    ) else null,
                                    hptBatchNo = if (childDataObj.has("hptdBatchNo")) childDataObj.getString(
                                        "hptdBatchNo"
                                    ) else null,
                                    vitaminKBatchNo = if (childDataObj.has("vitaminkBatchNo")) childDataObj.getString(
                                        "vitaminkBatchNo"
                                    ) else null,
                                    deliveryTypeOther = if (childDataObj.has("deliveryTypeOther")) childDataObj.getString(
                                        "deliveryTypeOther"
                                    ) else null,

                                    birthBCG = if (childDataObj.has("birthBCG")) childDataObj.getBoolean(
                                        "birthBCG"
                                    ) else false,
                                    birthHepB = if (childDataObj.has("birthHepB")) childDataObj.getBoolean(
                                        "birthHepB"
                                    ) else false,
                                    birthOPV = if (childDataObj.has("birthOPV")) childDataObj.getBoolean(
                                        "birthOPV"
                                    ) else false,
                                    birthCertificateFileBackView = if (childDataObj.has("birthOPV")) childDataObj.getString(
                                        "birthOPV"
                                    ) else "",
                                    birthCertificateFileFrontView = if (childDataObj.has("birthOPV")) childDataObj.getString(
                                        "birthOPV"
                                    ) else ""
                                ),
                                genDetails = if (childDataObj.length() != 0) null else BenRegGen(
                                    maritalStatus = if (benDataObj.has("maritalstatus")) benDataObj.getString(
                                        "maritalstatus"
                                    ) else null,
                                    maritalStatusId = if (benDataObj.has("maritalstatusId")) benDataObj.getInt(
                                        "maritalstatusId"
                                    ) else 0,
                                    spouseName = if (benDataObj.has("spousename")) benDataObj.getString(
                                        "spousename"
                                    ) else null,
                                    ageAtMarriage = if (benDataObj.has("ageAtMarriage")) benDataObj.getInt(
                                        "ageAtMarriage"
                                    ) else 0,
                                    marriageDate = if (benDataObj.has("marriageDate")) getLongFromDate(
                                        benDataObj.getString("marriageDate")
                                    ) else null,
                                    /**
                                     * part of reproductive status id mapping on @since Aug 7
                                     */
                                    reproductiveStatus = if (benDataObj.has("reproductiveStatus")) benDataObj.getString(
                                        "reproductiveStatus"
                                    ) else null,
                                    reproductiveStatusId = if (benDataObj.has("reproductiveStatusId")) {
                                        val idFromServer = benDataObj.getInt(
                                            "reproductiveStatusId"
                                        )
                                        when (idFromServer) {
                                         /*   0 -> 0
                                            1 -> 1
                                            2, 3 -> 2
                                            4 -> 3
                                            5 -> 4
                                            6 -> 5
                                            else -> 5*/

                                            0 -> 0
                                            1 -> 1
                                            2 -> 2
                                            3 -> 3
                                            4 -> 4
                                            5 -> 5
                                            6 -> 6
                                            else -> 5
                                        }
                                    } else 0,
                                ),
                                healthIdDetails = if (abhaHealthDetailsObj != null && abhaHealthDetailsObj.length() > 0) {
                                    BenHealthIdDetails(
                                        healthIdNumber = abhaHealthDetailsObj.getString("HealthIdNumber"),
                                        isNewAbha = if (abhaHealthDetailsObj.has("isNewAbha")) abhaHealthDetailsObj.getBoolean(
                                            "isNewAbha"
                                        ) else false,
                                        healthId = abhaHealthDetailsObj.getString("HealthID")
                                    )

                                } else null,
                                syncState = SyncState.SYNCED,
                                isDraft = false,
                                isConsent = false,
                                isSpouseAdded = if (jsonObject.has("isSpouseAdded")) jsonObject.optBoolean("isSpouseAdded") else false,
                                isChildrenAdded = if (jsonObject.has("isChildrenAdded")) jsonObject.optBoolean("isChildrenAdded") else false,
                                isMarried = if (jsonObject.has("isMarried")) jsonObject.optBoolean("isMarried") else false,
                                doYouHavechildren = if (jsonObject.has("doYouHavechildren")) jsonObject.optBoolean("doYouHavechildren") else false,
                                noOfAliveChildren = if (jsonObject.has("noofAlivechildren")) jsonObject.optInt("noofAlivechildren") else 0,
                                noOfChildren = if (jsonObject.has("noOfchildren")) jsonObject.optInt("noOfchildren") else 0,
                                // Non-household beneficiary details returned by the downsync API.
                                livingPlace = benDataObj.optString("placeOfCurrentLiving", null)
                                    ?.takeIf { it.isNotBlank() && it != "null" },
                                institutionName = benDataObj.optString("institutionName", null)
                                    ?.takeIf { it.isNotBlank() && it != "null" },
                            )
                        )

//                        if (benDataObj.has("benficieryid")){
//                            count++
//                            Timber.d("====050224,::$count")
//                        }
                    } catch (e: JSONException) {
                        Timber.e("Beneficiary skipped: ${jsonObject.getLong("benficieryid")} with error $e")
                    } catch (e: NumberFormatException) {
                        Timber.e("Beneficiary skipped: ${jsonObject.getLong("benficieryid")} with error $e")
                    }
                }
            }
        }
        return result
    }

    /** Builds the local household from the server's household JSON (both pull APIs use it). */
    private fun buildServerHousehold(
        hhId: Long,
        ashaId: Int,
        benId: Long?,
        houseDataObj: JSONObject,
        location: LocationRecord,
        serverMigration: ServerMigration?,
    ): HouseholdCache =
        HouseholdCache(
            householdId = hhId,
            ashaId = ashaId,
            benId = benId,
            family = HouseholdFamily(
                familyHeadName = houseDataObj.getString("familyHeadName"),
                familyName = if (houseDataObj.has("familyName")) houseDataObj.getString(
                    "familyName"
                ) else null,
                familyHeadPhoneNo = houseDataObj.getString("familyHeadPhoneNo")
                    .toLong(),
                houseNo = if (houseDataObj.has("houseno")) houseDataObj.getString(
                    "houseno"
                )
                    .let { if (it == "null") null else it } else null,
                wardNo = if (houseDataObj.has("wardNo")) houseDataObj.getString(
                    "wardNo"
                )
                    .let { if (it == "null") null else it } else null,
                wardName = if (houseDataObj.has("wardName")) houseDataObj.getString(
                    "wardName"
                )
                    .let { if (it == "null") null else it } else null,
                mohallaName = if (houseDataObj.has("mohallaName")) houseDataObj.getString(
                    "mohallaName"
                )
                    .let { if (it == "null") null else it } else null,
//                                rationCardDetails = houseDataObj.getString("rationCardDetails"),
                povertyLine = houseDataObj.getString("type_bpl_apl"),
                povertyLineId = houseDataObj.getInt("bpl_aplId"),
            ),
            details = HouseholdDetails(
                residentialArea = houseDataObj.getString("residentialArea")
                    .let { if (it == "null") null else it },
                residentialAreaId = houseDataObj.getInt("residentialAreaId"),
                otherResidentialArea = houseDataObj.getString("other_residentialArea"),
                houseType = houseDataObj.getString("houseType"),
                houseTypeId = houseDataObj.getInt("houseTypeId"),
                otherHouseType = houseDataObj.getString("other_houseType"),
                isHouseOwned = houseDataObj.getString("houseOwnerShip"),
                isHouseOwnedId = houseDataObj.getInt("houseOwnerShipId"),
                ),
            amenities = HouseholdAmenities(
                separateKitchen = houseDataObj.getString("seperateKitchen"),
                separateKitchenId = houseDataObj.getInt("seperateKitchenId"),
                fuelUsed = houseDataObj.getString("fuelUsed"),
                fuelUsedId = houseDataObj.getInt("fuelUsedId"),
                otherFuelUsed = houseDataObj.getString("other_fuelUsed"),
                sourceOfDrinkingWater = houseDataObj.getString("sourceofDrinkingWater"),
                sourceOfDrinkingWaterId = houseDataObj.getInt("sourceofDrinkingWaterId"),
                otherSourceOfDrinkingWater = houseDataObj.getString("other_sourceofDrinkingWater"),
                availabilityOfElectricity = houseDataObj.getString("avalabilityofElectricity"),
                availabilityOfElectricityId = houseDataObj.getInt("avalabilityofElectricityId"),
                otherAvailabilityOfElectricity = houseDataObj.getString("other_avalabilityofElectricity"),
                availabilityOfToilet = houseDataObj.getString("availabilityofToilet"),
                availabilityOfToiletId = houseDataObj.getInt("availabilityofToiletId"),
                otherAvailabilityOfToilet = houseDataObj.getString("other_availabilityofToilet"),
            ),
            registrationType = if (houseDataObj.has("registrationType")) houseDataObj.getString(
                "registrationType"
            ) else null,
            locationRecord = location,
            serverUpdatedStatus = houseDataObj.getInt("serverUpdatedStatus"),
            createdBy = houseDataObj.getString("createdBy"),
            createdTimeStamp = getLongFromDate(houseDataObj.getString("createdDate")),
//                            updatedBy = houseDataObj.getString("other_houseType"),
//                            updatedTimeStamp = houseDataObj.getString("other_houseType"),
            processed = "P",
            isDraft = false,
            isDeactivate =  if (houseDataObj.has("isDeactivate")) houseDataObj.getBoolean(
                "isDeactivate"
            ) else false
        ).apply {
            // FLW-1250 (totals of old households are raised to the
            // registered count after the page is saved)
            serverMigration?.let { m ->
                totalFamilyMembers = m.totalFamilyMembers
                isMigrant = m.isMigrant
                migrationStatus = m.status
                migrationStatusDate = m.date
            }
        }

    /**
     * FLW-1250: pulls the ASHA's households themselves. getBeneficiaryData returns a household
     * only through one of its members, so a migrant household at 0/4 would be lost after a
     * reinstall or on a new device. Run it after the beneficiary pull.
     *
     * It never fails the sync: a server that does not have this API yet only means that
     * member-less households are not restored.
     */
    suspend fun pullHouseholdsFromServer() = withContext(Dispatchers.IO) {
        try {
            val user = preferenceDao.getLoggedInUser() ?: return@withContext
            val fromDate = getCurrentDate(preferenceDao.getLastSyncedTimeStamp())
            var page = 0
            var totalPages: Int
            do {
                val response = tmcNetworkApiService.getHouseholds(
                    GetDataPaginatedRequest(user.userId, page, fromDate, getCurrentDate())
                )
                val body = response.body()?.string()
                if (response.code() != 200 || body == null) {
                    Timber.w("Household pull stopped at page $page: httpStatus=${response.code()}")
                    break
                }
                val jsonObj = JSONObject(body)
                if (jsonObj.getInt("statusCode") != 200) {
                    // 5000 "No record found" also ends here
                    Timber.d("Household pull stopped at page $page: ${jsonObj.optString("errorMessage")}")
                    break
                }
                val data = jsonObj.getJSONObject("data")
                totalPages = data.optInt("totalPage", 0)
                val households = data.optJSONArray("data") ?: break
                if (households.length() == 0) break
                for (i in 0 until households.length()) saveServerHousehold(households.getJSONObject(i), user)
                page++
            } while (page <= totalPages)
            householdDao.raiseTotalsToRegisteredCount()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.e(e, "Household pull failed")
        }
    }

    /** One item of getHouseholdData: the household, or a wrapper with it in householdDetails. */
    private suspend fun saveServerHousehold(item: JSONObject, user: User) {
        val house = item.optJSONObject("householdDetails") ?: item
        val hhId = house.optLong("houseoldId", item.optLong("houseoldId", 0L))
        if (hhId == 0L) return // 0 is the shared parent row of non-household beneficiaries
        try {
            val migration = parseServerMigration(house)
            if (householdDao.getHousehold(hhId) != null) {
                migration?.let {
                    householdDao.updateMigrationFromServer(
                        hhId, it.totalFamilyMembers, it.isMigrant, it.status, it.date
                    )
                }
                return
            }
            val saved = preferenceDao.getLocationRecord()
            householdDao.upsert(
                buildServerHousehold(
                    hhId = hhId,
                    ashaId = house.optInt("ashaid", user.userId),
                    benId = null,
                    houseDataObj = house,
                    location = householdLocation(house, user, saved?.country ?: LocationEntity(1, "India")),
                    serverMigration = migration,
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // One bad record must not stop the others.
            Timber.e("Household skipped: $hhId with error $e")
        }
    }

    /** Location from the household's own ids; names it does not carry come from the user. */
    private fun householdLocation(house: JSONObject, user: User, country: LocationEntity): LocationRecord {
        fun entity(idKey: String, nameKey: String, fallback: LocationEntity): LocationEntity {
            val id = house.optInt(idKey, 0).takeIf { it != 0 } ?: return fallback
            val name = if (house.isNull(nameKey)) "" else house.optString(nameKey)
            return LocationEntity(id, name.ifEmpty { if (id == fallback.id) fallback.name else "" })
        }

        val villageId = house.optInt("villageid", 0)
        val userVillage = user.villages.firstOrNull { it.id == villageId } ?: user.villages.first()
        return LocationRecord(
            country = country,
            state = entity("stateid", "state", user.state),
            district = entity("districtid", "districtname", user.district),
            block = entity("blockid", "block", user.block),
            village = entity("villageid", "villages", userVillage),
        )
    }

    private suspend fun getHouseholdCacheFromServerResponse(response: String): MutableList<HouseholdCache> {
        val jsonObj = JSONObject(response)
        val result = mutableListOf<HouseholdCache>()

        val responseStatusCode = jsonObj.getInt("statusCode")
        if (responseStatusCode == 200) {
            val dataObj = jsonObj.getJSONObject("data")
            val jsonArray = dataObj.getJSONArray("data")

            if (jsonArray.length() != 0) {
                for (i in 0 until jsonArray.length()) {
                    val jsonObject = jsonArray.getJSONObject(i)
                    val benId =
                        if (jsonObject.has("benficieryid")) jsonObject.getLong("benficieryid") else -1L
                    val hhId =
                        if (jsonObject.has("houseoldId")) jsonObject.getLong("houseoldId") else -1L
                    if (benId == -1L || hhId == -1L) continue
                    val houseDataObj = jsonObject.getJSONObject("householdDetails")
                    val benDataObj = jsonObject.getJSONObject("beneficiaryDetails")

                    val hhExists =
                        householdDao.getHousehold(hhId) != null || result.map { it.householdId }
                            .contains(hhId)

                    val serverMigration = parseServerMigration(houseDataObj)
                    if (hhExists) {
                        // FLW-1250: take the server's migrant fields for a household that has
                        // no unsynced local change (the query only touches processed = 'P').
                        if (serverMigration != null && result.none { it.householdId == hhId }) {
                            householdDao.updateMigrationFromServer(
                                hhId,
                                serverMigration.totalFamilyMembers,
                                serverMigration.isMigrant,
                                serverMigration.status,
                                serverMigration.date
                            )
                        }
                        continue
                    }
                    Timber.d("HouseHoldList $result")
                    try {
                        result.add(
                            buildServerHousehold(
                                hhId = jsonObject.getLong("houseoldId"),
                                ashaId = jsonObject.getInt("ashaId"),
                                benId = jsonObject.getLong("benficieryid"),
                                houseDataObj = houseDataObj,
                                location = LocationRecord(
                                    country = preferenceDao.getLocationRecord()!!.country,
                                    state = LocationEntity(
                                        benDataObj.getInt("stateId"),
                                        benDataObj.getString("stateName"),
                                    ),
                                    district = LocationEntity(
                                        benDataObj.getInt("districtid"),
                                        benDataObj.getString("districtname"),
                                    ),
                                    block = LocationEntity(
                                        benDataObj.getInt("blockId"),
                                        benDataObj.getString("blockName"),
                                    ),
                                    village = LocationEntity(
                                        benDataObj.getInt("villageId"),
                                        benDataObj.getString("villageName"),
                                    ),
                                ),
                                serverMigration = serverMigration,
                            )
                        )
                    } catch (e: JSONException) {
                        Timber.e("Household skipped: ${jsonObject.getLong("houseoldId")} with error $e")
                    }
                }
            }
        }
        return result
    }


    suspend fun getBeneficiaryWithId(benRegId: Long): BenHealthDetails? {
        try {
            val response = tmcNetworkApiService
                .getBenHealthID(GetBenHealthIdRequest(benRegId, null))
            if (response.isSuccessful) {
                val responseBody = response.body()?.string()

                when (responseBody?.let { JSONObject(it).getInt("statusCode") }) {
                    200 -> {
                        val jsonObj = JSONObject(responseBody)
                        val data = jsonObj.getJSONObject("data").getJSONArray("BenHealthDetails")
                            .toString()
                        val bens = Gson().fromJson(data, Array<BenHealthDetails>::class.java)
                        return if (bens.isNotEmpty()) {
                            bens.last()
                        } else {
                            null
                        }
                    }

                    401,5000, 5002 -> {
                        if (JSONObject(responseBody).getString("errorMessage")
                                .contentEquals("Invalid login key or session is expired")
                        ) {
                            val user = preferenceDao.getLoggedInUser()!!
                            userRepo.refreshTokenTmc(user.userName, user.password)
                            return getBeneficiaryWithId(benRegId)
                        } else {
                            NetworkResult.Error(
                                0,
                                JSONObject(responseBody).getString("errorMessage")
                            )
                        }
                    }

                    else -> {
                        NetworkResult.Error(0, responseBody.toString())
                    }
                }
            }
        } catch (_: java.lang.Exception) {
        }
        return null
    }


    suspend fun sendOtp(mobileNo: String): SendOtpResponse? {
        try {
            var sendOtp = sendOtpRequest(mobileNo)
            val response = tmcNetworkApiService.sendOtp(sendOtp)
            if (response.isSuccessful) {
                val responseBody = response.body()?.string()
                when (responseBody?.let { JSONObject(it).getInt("statusCode") }) {
                    200 -> {
                        val jsonObj = JSONObject(responseBody)
                        val data = jsonObj.getJSONObject("data").toString()
                        val response = Gson().fromJson(data, SendOtpResponse::class.java)
                        Toast.makeText(context,"Otp sent successfully",Toast.LENGTH_SHORT).show()
                        return response
                    }

                    5000, 5002 -> {
                        if (JSONObject(responseBody).getString("errorMessage")
                                .contentEquals("Invalid login key or session is expired")
                        ) {
                            val user = preferenceDao.getLoggedInUser()!!
                            userRepo.refreshTokenTmc(user.userName, user.password)

                        } else {
                            NetworkResult.Error(
                                0,
                                JSONObject(responseBody).getString("errorMessage")
                            )
                        }
                    }

                    else -> {
                        NetworkResult.Error(0, responseBody.toString())
                    }
                }
            }
        } catch (_: java.lang.Exception) {
        }
        return null
    }
    suspend fun resendOtp(mobileNo: String): SendOtpResponse? {
        try {
            var sendOtp = sendOtpRequest(mobileNo)
            val response = tmcNetworkApiService.resendOtp(sendOtp)
            if (response.isSuccessful) {
                val responseBody = response.body()?.string()
                when (responseBody?.let { JSONObject(it).getInt("statusCode") }) {
                    200 -> {
                        val jsonObj = JSONObject(responseBody)
                        val data = jsonObj.getJSONObject("data").toString()
                        val response = Gson().fromJson(data, SendOtpResponse::class.java)
                        Toast.makeText(context,"Otp sent successfully",Toast.LENGTH_SHORT).show()
                        return response
                    }

                    5000, 5002 -> {
                        if (JSONObject(responseBody).getString("errorMessage")
                                .contentEquals("Invalid login key or session is expired")
                        ) {
                            val user = preferenceDao.getLoggedInUser()!!
                            userRepo.refreshTokenTmc(user.userName, user.password)

                        } else {
                            NetworkResult.Error(
                                0,
                                JSONObject(responseBody).getString("errorMessage")
                            )
                        }
                    }

                    else -> {
                        NetworkResult.Error(0, responseBody.toString())
                    }
                }
            }
        } catch (_: java.lang.Exception) {
        }
        return null
    }


    suspend fun getUserDetailsByAyushmanAbhaCardNo(cardNo: String,houseHoldId:String): NetworkResult<List<FamilyMember>> {
        return try {
            val response = tmcNetworkApiService.getUserDetailsByAyushmanCardNo(
                UserDetailsByAyushmanCardNoRequest(cardNo,houseHoldId)
            )
            if (response.isSuccessful) {
                val responseBody = response.body()?.string()
                if (responseBody.isNullOrBlank()) {
                    NetworkResult.Error(response.code(), "Empty response from server")
                } else {
                    Timber.d("getUserDetailsByAyushmanCardNo raw response: $responseBody")
                    parseAyushmanResponse(responseBody)
                }
            } else {
                NetworkResult.Error(response.code(), response.errorBody()?.string() ?: "Unknown error")
            }
        } catch (e: Exception) {
            Timber.e(e, "getUserDetailsByAyushmanAbhaCardNo failed")
            NetworkResult.NetworkError
        }
    }

    private fun parseAyushmanResponse(body: String): NetworkResult<List<FamilyMember>> {
        val gson = Gson()
        return try {
            val root = JSONObject(body.trim())
            val inner = root.optJSONObject("data")
            if (inner != null &&
                (inner.has("message") || inner.has("data") ||
                        inner.has("statusCode") || inner.has("status_code"))
            ) {
                val message = inner.optString("message").takeIf { it.isNotBlank() }
                val memberArray = inner.optJSONArray("data")
                if (memberArray != null && memberArray.length() > 0) {
                    NetworkResult.Success(
                        gson.fromJson(memberArray.toString(), Array<FamilyMember>::class.java).toList()
                    )
                } else {
                    val code = inner.optInt(
                        "statusCode",
                        inner.optString("status_code").toIntOrNull() ?: 0
                    )
                    NetworkResult.Error(code, message ?: "No records found for this card number")
                }
            } else {
                val members = parseFamilyMembers(body)
                if (members.isEmpty()) NetworkResult.Error(0, "No records found for this card number")
                else NetworkResult.Success(members)
            }
        } catch (e: Exception) {
            Timber.e(e, "parseAyushmanResponse failed")
            val members = runCatching { parseFamilyMembers(body) }.getOrDefault(emptyList())
            if (members.isEmpty()) NetworkResult.Error(0, "Unable to parse response")
            else NetworkResult.Success(members)
        }
    }

    private fun parseFamilyMembers(body: String): List<FamilyMember> {
        val gson = Gson()
        val trimmed = body.trim()
        return when {
            trimmed.startsWith("[") ->
                gson.fromJson(trimmed, Array<FamilyMember>::class.java).toList()

            trimmed.startsWith("{") -> {
                val json = JSONObject(trimmed)
                val dataKey = listOf("object_data", "data", "result", "userDetails", "userDetail")
                    .firstOrNull { json.has(it) }
                when (val node = dataKey?.let { runCatching { json.get(it) }.getOrNull() }) {
                    is JSONArray ->
                        gson.fromJson(node.toString(), Array<FamilyMember>::class.java).toList()

                    is JSONObject ->
                        listOf(gson.fromJson(node.toString(), FamilyMember::class.java))

                    else ->
                        if (json.has("cardNo") || json.has("cardno") ||
                            json.has("personName") || json.has("name") ||
                            json.has("abhaId") || json.has("abhId") ||
                            json.has("familyid") || json.has("familyId")
                        ) {
                            listOf(gson.fromJson(trimmed, FamilyMember::class.java))
                        } else {
                            emptyList()
                        }
                }
            }

            else -> emptyList()
        }
    }

    suspend fun verifyOtp(mobileNo: String,otp:Int): ValidateOtpResponse? {
        try {
            val validateOtp = ValidateOtpRequest(otp,mobileNo)
            val response = tmcNetworkApiService.validateOtp(validateOtp)
            if (response.isSuccessful) {
                val responseBody = response.body()?.string()
                val json = JSONObject(responseBody.toString())
                val statusCode = json.getInt("statusCode")
                when (statusCode) {
                    200 -> {
                        val jsonObj = JSONObject(responseBody)
                        val data = jsonObj.getJSONObject("data").toString()
                        val myResponse = Gson().fromJson(responseBody, ValidateOtpResponse::class.java)
                        NewBenRegViewModel.isOtpVerified = true
                        return myResponse
                    }

                    500, 502, 5000, 5002 -> {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Please enter valid OTP.", Toast.LENGTH_SHORT).show()
                        }
                    }

                    else -> {
                        NetworkResult.Error(0, responseBody.toString())
                    }
                }
            }
        } catch (e: Exception) {
            // Offline / DNS / timeout while verifying: report "not verified" instead of crashing
            // the registration form (sendOtp/resendOtp already do the same).
            Timber.e(e, "verifyOtp failed")
        }

        return null
    }



    suspend fun getMinBenId(): Long {
        return withContext(Dispatchers.IO) {
            benDao.getMinBenId() ?: 0L
        }
    }
}
