package org.piramalswasthya.sakhi.model

import android.util.Log
import android.content.Context
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import com.squareup.moshi.JsonClass
import org.piramalswasthya.sakhi.configuration.FormDataModel
import org.piramalswasthya.sakhi.database.room.SyncState
import org.piramalswasthya.sakhi.helpers.Konstants
import org.piramalswasthya.sakhi.helpers.getDateString
import org.piramalswasthya.sakhi.helpers.getTodayMillis
import org.piramalswasthya.sakhi.helpers.getWeeksOfPregnancy
import org.piramalswasthya.sakhi.network.getLongFromDate
import org.piramalswasthya.sakhi.network.getLongFromDateMultipleSupport
import org.piramalswasthya.sakhi.utils.HelperUtil.getDateStringFromLong
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit


data class PregnantWomenVisitCache(
    val benId: Long,
    val name: String,
    val dob: Long,
    val mobileNo: Long,
    val rchId: String? = null,
    val familyHeadName: String? = null,
    val spouseName: String,
    val lmp: Long,
) {
    fun asDomainModel() =
        PregnantWomenVisitDomain(
            benId = benId,
            name = name,
            age = "${BenBasicCache.getAgeFromDob(dob)} Years",
            familyHeadName = familyHeadName ?: "Not Available",
            spouseName = spouseName,
            mobileNo = mobileNo.toString(),
            rchId = rchId?.takeIf { it.isNotBlank() } ?: "Not Available",
            lmp = lmp,
            weeksOfPregnancy = getWeeksOfPregnancy(System.currentTimeMillis(), lmp)
        )

}

data class PregnantWomenVisitDomain(
    val benId: Long,
    val name: String,
    val age: String,
    val familyHeadName: String,
    val spouseName: String,
    val mobileNo: String,
    val rchId: String,
    val lmp: Long,
    val lmpString: String? = getDateString(lmp),
    val edd: Long = lmp + TimeUnit.DAYS.toMillis(280),
    val eddString: String? = getDateString(edd),
    val weeksOfPregnancy: Int,
    val weeksOfPregnancyString: String = if (weeksOfPregnancy <= 40) weeksOfPregnancy.toString() else "NA",
)

data class AncStatus(
    val benId: Long,
    val visitNumber: Int,
    val filledWeek: Int,
    val syncState: SyncState? = null,
    val anyHighRisk: Boolean?,
    val placeOfAncId: Int?
)


data class PMSMAStatus(
    val benId: Long,
    val visitNumber: Int,
    val filledWeek: Int,
    val syncState: SyncState? = null
)

enum class AncFormState {
    ALLOW_FILL,
    ALREADY_FILLED,
    NO_FILL
}

@Entity(
    tableName = "PREGNANCY_REGISTER",
    foreignKeys = [ForeignKey(
        entity = BenRegCache::class,
        parentColumns = arrayOf("beneficiaryId"/* "householdId"*/),
        childColumns = arrayOf("benId" /*"hhId"*/),
        onUpdate = ForeignKey.CASCADE,
        onDelete = ForeignKey.CASCADE
    )],
    indices = [Index(name = "ind_pwc", value = ["benId"/* "hhId"*/])]
)

data class PregnantWomanRegistrationCache(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val benId: Long,
    var dateOfRegistration: Long = System.currentTimeMillis(),
    var mcpCardNumber: Long? = 0,
    var rchId: Long? = 0,
    var lmpDate: Long = 0,
//    var weeksOfPregnancy : String,
//    var weeksOfPregnancyId : Int,
//    var expectedDateOfDelivery : Long,
    var bloodGroup: String? = null,
    var bloodGroupId: Int = 0,
    var weight: Int? = null,
    var height: Int? = null,
    var vdrlRprTestResult: String? = null,
    var vdrlRprTestResultId: Int = 0,
    var dateOfVdrlRprTest: Long? = null,

    var hivTestResult: String? = null,
    var hivTestResultId: Int = 0,
    var dateOfHivTest: Long? = null,

    var hbsAgTestResult: String? = null,
    var hbsAgTestResultId: Int = 0,
    var dateOfHbsAgTest: Long? = null,

    var pastIllness: String? = null,
    var otherPastIllness: String? = null,
    var is1st: Boolean = true,
    var numPrevPregnancy: Int? = null,
    var complicationPrevPregnancy: String? = null,
    var complicationPrevPregnancyId: Int? = null,
    var otherComplication: String? = null,
    var isHrp: Boolean = false,
    var hrpIdBy: String? = null,
    var hrpIdById: Int = 0,
    var active: Boolean = true,
    var tt1: Long? = null,
    var tt2: Long? = null,
    var ttBooster: Long? = null,
    var processed: String? = "N",
    var createdBy: String,
    var createdDate: Long = System.currentTimeMillis(),
    var updatedBy: String,
    var updatedDate: Long = System.currentTimeMillis(),
    var syncState: SyncState
) : FormDataModel {
    fun asPwrPost(): PwrPost {
        return PwrPost(
            benId = benId,
            registrationDate = getDateStringFromLong(dateOfRegistration),
            rchId = rchId,
            mcpCardId = mcpCardNumber,
            lmpDate = getDateStringFromLong(lmpDate),
            bloodGroup = bloodGroup,
            weight = weight,
            height = height,
            rprTestResult = vdrlRprTestResult,
            dateOfRprTest = dateOfVdrlRprTest?.let { getDateStringFromLong(it) },
            hivTestResult = hivTestResult,
            hbsAgTestResult = hbsAgTestResult,
            dateOfHivTest = dateOfHivTest?.let { getDateStringFromLong(it) },
            dateOfHbsAgTest = dateOfHbsAgTest?.let { getDateStringFromLong(it) },
            pastIllness = pastIllness,
            otherPastIllness = otherPastIllness,
            isFirstPregnancyTest = is1st,
            numPrevPregnancy = numPrevPregnancy,
            pregComplication = complicationPrevPregnancy,
            otherComplication = otherComplication,
            tdDose1Date = tt1?.let { getDateStringFromLong(it) },
            tdDose2Date = tt2?.let { getDateStringFromLong(it) },
            tdDoseBoosterDate = ttBooster?.let { getDateStringFromLong(it) },
            isActive = active,
            isHrpCase = isHrp,
            assignedAsHrpBy = hrpIdBy,
            createdDate = getDateStringFromLong(createdDate),
            createdBy = createdBy,
            updatedDate = getDateStringFromLong(updatedDate),
            updatedBy = updatedBy
        )
    }
}

data class BenWithPwrCache(
    @Embedded
    val ben: BenBasicCache,
    @Relation(
        parentColumn = "benId", entityColumn = "benId"
    )
    val pwr: List<PregnantWomanRegistrationCache>,

    ) {
    fun asPwrDomainModel(): BenWithPwrDomain {
        return BenWithPwrDomain(
            ben = ben.asBasicDomainModel(),
            pwr = pwr.firstOrNull { it.active }
        )
    }

    fun asBenBasicDomainModelForHRPPregAssessmentForm(): BenBasicDomainForForm {

        return BenBasicDomainForForm(
            benId = ben.benId,
            hhId = ben.hhId,
            regDate = BenBasicCache.dateFormat.format(Date(ben.regDate)),
            benName = ben.benName.orEmpty(),
            benSurname = ben.benSurname ?: "",
            gender = ben.gender.name,
            dob = ben.dob,
            mobileNo = ben.mobileNo.toString(),
            fatherName = ben.fatherName,
            familyHeadName = ben.familyHeadName ?: "",
            spouseName = ben.spouseName ?: "",
            lastMenstrualPeriod = getDateStringFromLong(ben.lastMenstrualPeriod),
            edd = getEddFromLmp(ben.lastMenstrualPeriod),
//            typeOfList = typeOfList.name,
            rchId = ben.rchId ?: "Not Available",
            hrpStatus = ben.hrpStatus,
            form1Filled = ben.hrppaFilled,
            syncState = ben.hrppaSyncState,
            form2Enabled = true,
            form2Filled = ben.hrpmbpFilled,
            isConsent = false
        )
    }

}

data class BenWithPwrDomain(
//    val benId: Long,
    val ben: BenBasicDomain,
    val pwr: PregnantWomanRegistrationCache?
)

@JsonClass(generateAdapter = true)
data class PwrPost(
    val id: Long = 0,
    val benId: Long = 0,
    val registrationDate: String? = null,
    val rchId: Long? = null,
    val mcpCardId: Long? = null,
    var lmpDate: String? = null,
    val bloodGroup: String? = null,
    val weight: Int? = null,
    val height: Int? = null,
    val rprTestResult: String? = null,
    val dateOfRprTest: String? = null,
    val hivTestResult: String? = null,
    val hbsAgTestResult: String? = null,
    val dateOfHivTest: String? = null,
    val dateOfHbsAgTest: String? = null,
    val pastIllness: String? = null,
    val otherPastIllness: String? = null,
    var isFirstPregnancyTest: Boolean = true,
    val numPrevPregnancy: Int? = null,
    val pregComplication: String? = null,
    val otherComplication: String? = null,
    var isRegistered: Boolean = true,
    var rhNegative: String? = null,
    var homeDelivery: String? = null,
    var badObstetric: String? = null,
    var isHrpCase: Boolean = false,
    var assignedAsHrpBy: String? = null,
    val tdDose1Date: String? = null,
    val tdDose2Date: String? = null,
    val tdDoseBoosterDate: String? = null,
    val isActive: Boolean,
    val createdDate: String? = null,
    val createdBy: String,
    var updatedDate: String? = null,
    var updatedBy: String
) {
    fun toPwrCache(): PregnantWomanRegistrationCache {
        return PregnantWomanRegistrationCache(
            id = id,
            benId = benId,
            dateOfRegistration = getLongFromDate(registrationDate),
            mcpCardNumber = mcpCardId,
            rchId = rchId,
            lmpDate = getLongFromDate(lmpDate),
            bloodGroup = bloodGroup,
//            bloodGroupId =
            weight = weight,
            height = height,
            vdrlRprTestResult = rprTestResult,
//            vdrlRprTestResultId
            dateOfVdrlRprTest = dateOfRprTest?.let { getLongFromDate(it) },
            hivTestResult = hivTestResult,
//            hivTestResultId
            dateOfHivTest = dateOfHivTest?.let { getLongFromDate(it) },
            hbsAgTestResult = hbsAgTestResult,
//            hbsAgTestResultId
            dateOfHbsAgTest = dateOfHbsAgTest?.let { getLongFromDate(it) },
            pastIllness = pastIllness,
            otherPastIllness = otherPastIllness,
            is1st = isFirstPregnancyTest,
            numPrevPregnancy = numPrevPregnancy,
            complicationPrevPregnancy = pregComplication,
            otherComplication = otherComplication,
            isHrp = isHrpCase,
            hrpIdBy = assignedAsHrpBy,
            tt1 = getLongFromDate(tdDose1Date),
            tt2 = getLongFromDate(tdDose2Date),
            ttBooster = getLongFromDate(tdDoseBoosterDate),
            active = isActive,
            processed = "P",
            createdBy = createdBy,
            createdDate = getLongFromDate(createdDate),
            updatedBy = updatedBy,
            updatedDate = getLongFromDate(updatedDate),
            syncState = SyncState.SYNCED
        )
    }
}


@Entity(
    tableName = "PREGNANCY_ANC",
    foreignKeys = [ForeignKey(
        entity = BenRegCache::class,
        parentColumns = arrayOf("beneficiaryId"/* "householdId"*/),
        childColumns = arrayOf("benId" /*"hhId"*/),
        onUpdate = ForeignKey.CASCADE,
        onDelete = ForeignKey.CASCADE
    )],
    indices = [Index(name = "ind_mha", value = ["benId"/* "hhId"*/])],
)

data class PregnantWomanAncCache(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val benId: Long,
    var visitNumber: Int,
    var isActive: Boolean = true,
    var ancDate: Long = 0L,


    var lmpDate: Long? = null,
    var visitDate: Long? = null,
    var weekOfPregnancy: Int? = null,

    var serialNo: String? = null,
    var methodOfTermination: String? = null,
    var methodOfTerminationId: Int? = 0,

    var terminationDoneBy: String? = null,
    var terminationDoneById: Int? = 0,

    var placeOfAnc: String? = null,
    var placeOfAncId: Int? = 0,

    var isPaiucdId: Int? = 0,
    var isYesOrNo: Boolean? = false,
    var isPaiucd: String? = null,
    var dateSterilisation: Long? = null,
    var remarks: String? = null,
    var abortionImg1: String? = null,
    var abortionImg2: String? = null,
    var placeOfDeath: String? = null,
    var placeOfDeathId: Int? = 0,
    var otherPlaceOfDeath: String? = null,

    var isAborted: Boolean = false,
    var abortionType: String? = null,
    var abortionTypeId: Int = 0,
    var abortionFacility: String? = null,
    var abortionFacilityId: Int = 0,
    var abortionDate: Long? = null,
    var weight: Int? = null,
    var bpSystolic: Int? = null,
    var bpDiastolic: Int? = null,
    var pulseRate: String? = null,
    var hb: Double? = null,
    var fundalHeight: Int? = null,
    var urineAlbumin: String? = null,
    var urineAlbuminId: Int = 0,
    var randomBloodSugarTest: String? = null,
    var randomBloodSugarTestId: Int = 0,
    var numFolicAcidTabGiven: Int = 0,
    var numIfaAcidTabGiven: Int = 0,
    var anyHighRisk: Boolean? = null,
    var highRisk: String? = null,
    var highRiskId: Int = 0,
    var otherHighRisk: String? = null,
    var referralFacility: String? = null,
    var referralFacilityId: Int = 0,
    var hrpConfirmed: Boolean? = null,
    var hrpConfirmedBy: String? = null,
    var hrpConfirmedById: Int = 0,
    var maternalDeath: Boolean? = null,
    var maternalDeathProbableCause: String? = null,
    var maternalDeathProbableCauseId: Int = 0,
    var otherMaternalDeathProbableCause: String? = null,
    var deathDate: Long? = null,
    var pregnantWomanDelivered: Boolean? = null,
    var processed: String? = "N",
    var createdBy: String,
    val createdDate: Long = System.currentTimeMillis(),
    var updatedBy: String,
    var updatedDate: Long = System.currentTimeMillis(),
    var syncState: SyncState,
    var frontFilePath : String?,
    var backFilePath : String?
) : FormDataModel {
    fun asPostModel(): ANCPost {
        return ANCPost(
            benId = benId,
            ancDate = getDateStringFromLong(ancDate),
            isActive = true,
            lmpDate = lmpDate?.let { getDateStringFromLong(it) },
            visitDate = visitDate?.let { getDateStringFromLong(it) },
            weekOfPregnancy = weekOfPregnancy,
            serialNo = serialNo,
            methodOfTermination = methodOfTermination,
            methodOfTerminationId = methodOfTerminationId,
            terminationDoneBy = terminationDoneBy,
            terminationDoneById = terminationDoneById,
            placeOfAnc=placeOfAnc,
            placeOfAncId=placeOfAncId,
            isPaiucdId = isPaiucdId,
            isPaiucd = isPaiucd,
            isYesOrNo = isYesOrNo,
            dateSterilisation = dateSterilisation?.let { getDateStringFromLong(it) },
            remarks = remarks,
            abortionImg1 = abortionImg1,
            abortionImg2 = abortionImg2,
            placeOfDeath = placeOfDeath,
            placeOfDeathId = placeOfDeathId,
            otherPlaceOfDeath = otherPlaceOfDeath,

            ancVisit = visitNumber,
            isAborted = isAborted,
            abortionType = abortionType,
            abortionFacility = abortionFacility,
            abortionDate = abortionDate?.let { getDateStringFromLong(it) },
            weightOfPW = weight,
            bpSystolic = bpSystolic,
            bpDiastolic = bpDiastolic,
            pulseRate = if (pulseRate == "null") null else pulseRate?.toInt(),
            hb = hb,
            fundalHeight = fundalHeight,
            urineAlbuminPresent = urineAlbumin == "Present",
            bloodSugarTestDone = randomBloodSugarTest == "Done",
            folicAcidTabs = numFolicAcidTabGiven,
            ifaTabs = numIfaAcidTabGiven,
            isHighRisk = anyHighRisk,
            highRiskCondition = highRisk,
            otherHighRiskCondition = otherHighRisk,
            referralFacility = referralFacility,
            isHrpConfirmed = hrpConfirmed,
            hrpIdentifiedBy = hrpConfirmedBy,
            isMaternalDeath = maternalDeath,
            probableCauseOfDeath = maternalDeathProbableCause,
            otherCauseOfDeath = otherMaternalDeathProbableCause,
            deathDate = deathDate?.let { getDateStringFromLong(it) },
            isBabyDelivered = pregnantWomanDelivered,
            createdDate = getDateStringFromLong(createdDate),
            createdBy = createdBy,
            updatedDate = getDateStringFromLong(updatedDate),
            updatedBy = updatedBy,
            frontFilePath = frontFilePath,
            backFilePath = backFilePath

        )
    }
}

@JsonClass(generateAdapter = true)
data class ANCPost(
    val id: Long = 0,
    val benId: Long = 0,
    val ancDate: String? = null,
    val isActive: Boolean,

    var lmpDate: String? = null,
    var visitDate: String? = null,
    var weekOfPregnancy: Int? = null,
    var serialNo: String? = null,
    var methodOfTermination: String? = null,
    var methodOfTerminationId: Int? = 0,
    var terminationDoneBy: String? = null,
    var terminationDoneById: Int? = 0,
    var placeOfAnc: String? = null,
    var placeOfAncId: Int? = 0,
    var isPaiucdId: Int? = 0,
    var isYesOrNo: Boolean? = false,
    var isPaiucd: String? = null,
    var dateSterilisation: String? = null,
    var remarks: String? = null,
    var abortionImg1: String? = null,
    var abortionImg2: String? = null,
    var placeOfDeath: String? = null,
    var placeOfDeathId: Int? = 0,
    var otherPlaceOfDeath: String? = null,


    val ancVisit: Int,
    val isAborted: Boolean = false,
    val abortionType: String? = null,
    val abortionFacility: String? = null,
    val abortionDate: String? = null,
    val weightOfPW: Int? = null,
    val bpSystolic: Int? = null,
    val bpDiastolic: Int? = null,
    val pulseRate: Int? = null,
    val hb: Double? = null,
    val fundalHeight: Int? = null,
    val urineAlbuminPresent: Boolean? = null,
    val bloodSugarTestDone: Boolean? = null,

    val folicAcidTabs: Int = 0,
    val ifaTabs: Int = 0,
    val isHighRisk: Boolean? = null,
    val highRiskCondition: String? = null,
    val otherHighRiskCondition: String? = null,
    val referralFacility: String? = null,
    val isHrpConfirmed: Boolean? = null,
    val hrpIdentifiedBy: String? = null,
    val isMaternalDeath: Boolean? = null,
    val probableCauseOfDeath: String? = null,
    val otherCauseOfDeath: String? = null,
    val deathDate: String? = null,
    val isBabyDelivered: Boolean? = null,
    val createdDate: String? = null,
    val createdBy: String,
    val updatedDate: String? = null,
    val updatedBy: String,
    var providerServiceMapID: String? = null,
    var frontFilePath : String?,
    var backFilePath : String?
) {
    fun toAncCache(context : Context): PregnantWomanAncCache {
        return PregnantWomanAncCache(
            id = id,
            benId = benId,

            lmpDate = getLongFromDateMultipleSupport(lmpDate),
            visitDate = getLongFromDateMultipleSupport(visitDate),
            weekOfPregnancy = weekOfPregnancy,
            serialNo = serialNo,
            methodOfTermination = methodOfTermination,
            methodOfTerminationId = methodOfTerminationId,
            terminationDoneBy = terminationDoneBy,
            terminationDoneById = terminationDoneById,
            isPaiucdId = isPaiucdId,
            isPaiucd = isPaiucd,
            isYesOrNo = isYesOrNo,
            dateSterilisation = getLongFromDateMultipleSupport(dateSterilisation),
            remarks = remarks,
            abortionImg1 = abortionImg1,
            abortionImg2 = abortionImg2,
            placeOfDeath = placeOfDeath,
            placeOfDeathId = placeOfDeathId,
            otherPlaceOfDeath = otherPlaceOfDeath,
            placeOfAnc = placeOfAnc,
            placeOfAncId = placeOfAncId,



            visitNumber = ancVisit,
            ancDate = getLongFromDate(ancDate),
            isAborted = isAborted,
            abortionType = abortionType,
//            abortionTypeId =
            abortionFacility = abortionFacility,
//            abortionFacilityId
            abortionDate = getLongFromDateMultipleSupport(abortionDate),
            weight = weightOfPW,
            bpSystolic = bpSystolic,
            bpDiastolic = bpDiastolic,
            pulseRate = pulseRate.toString(),
            hb = hb,
            fundalHeight = fundalHeight,
            urineAlbumin = if (urineAlbuminPresent == true) "Present" else "Absent",
//            urineAlbuminId
            randomBloodSugarTest = if (bloodSugarTestDone == true) "Done" else "Not Done",
//            randomBloodSugarTestId
            numFolicAcidTabGiven = folicAcidTabs,
            numIfaAcidTabGiven = ifaTabs,
            anyHighRisk = isHighRisk,
            highRisk = highRiskCondition,
//            highRiskId
            otherHighRisk = otherHighRiskCondition,
            referralFacility = referralFacility,
//            referralFacilityId
            hrpConfirmed = isHrpConfirmed,
            hrpConfirmedBy = hrpIdentifiedBy,
//            hrpConfirmedById
            maternalDeath = isMaternalDeath,
            maternalDeathProbableCause = probableCauseOfDeath,
//            maternalDeathProbableCauseId
            otherMaternalDeathProbableCause = otherCauseOfDeath,
            deathDate = getLongFromDateMultipleSupport(deathDate),
            pregnantWomanDelivered = isBabyDelivered,
            processed = "P",
            createdBy = createdBy,
            createdDate = getLongFromDate(createdDate),
            updatedBy = updatedBy,
            updatedDate = getLongFromDate(updatedDate),
            syncState = SyncState.SYNCED,
            frontFilePath = frontFilePath,
            backFilePath = backFilePath
        )
    }
}


data class BenWithAncVisitCache(
//    @ColumnInfo(name = "benId")
//    val ecBenId: Long,

    @Embedded
    val ben: BenBasicCache,
    @Relation(
        parentColumn = "benId", entityColumn = "benId"
    )
    val pwr: List<PregnantWomanRegistrationCache>,

    @Relation(
        parentColumn = "benId", entityColumn = "benId", entity = PMSMACache::class
    )
    val pmsma: List<PMSMACache>,

    @Relation(
        parentColumn = "benId",
        entityColumn = "benId",
    )
    val savedPmsmaRecords: List<PMSMACache>,

    @Relation(
        parentColumn = "benId", entityColumn = "benId", entity = PregnantWomanAncCache::class
    )
    val savedAncRecords: List<PregnantWomanAncCache>
) {
    companion object {
        private val dateFormat = SimpleDateFormat("EEE, MMM dd yyyy", Locale.ENGLISH)

        private fun getAncVisitedDateFromLong(long: Long, resources: android.content.res.Resources): String {
            val visitedOn = resources.getString(org.piramalswasthya.sakhi.R.string.track_visited_on)
            return "$visitedOn ${dateFormat.format(long)}"
        }
    }

    fun asDomainModel(): BenWithAncListDomain {
        val lastAncRecord = savedAncRecords.maxByOrNull { it.ancDate }
        val activePmsma = pmsma.firstOrNull { it.isActive }
        val activePwrRecord = pwr.firstOrNull { it.active }
        val abortionRecord = savedAncRecords.firstOrNull { it.isAborted }
        val lmpDateToUse = activePwrRecord?.lmpDate
            ?: abortionRecord?.lmpDate
            ?: 0L

        val eddDateToUse = if (lmpDateToUse != 0L) {
            lmpDateToUse + TimeUnit.DAYS.toMillis(280)
        } else 0L

        val weekOfPregnancyToUse = if (lmpDateToUse != 0L) {
            (TimeUnit.MILLISECONDS.toDays(getTodayMillis() - lmpDateToUse) / 7).toInt()
        } else 0
        return BenWithAncListDomain(
            ben = ben.asBasicDomainModel(),
            pwr = activePwrRecord,
            anc = savedAncRecords.filter { it.isActive }.map {
                AncStatus(
                    benId = it.benId,
                    visitNumber = it.visitNumber,
                    filledWeek = if (lmpDateToUse != 0L)
                        (TimeUnit.MILLISECONDS.toDays(it.ancDate - lmpDateToUse) / 7).toInt()
                    else 0,
                    syncState = it.syncState,
                    anyHighRisk = it.anyHighRisk,
                    placeOfAncId = it.placeOfAncId,
                )
            }.sortedBy { it.visitNumber },
            ancDate = lastAncRecord?.ancDate ?: 0L,
            pmsma = if (savedPmsmaRecords.filter { it.isActive }.isEmpty()) {
                listOf(
                    PMSMAStatus(
                        benId = ben.benId,
                        visitNumber = 0,
                        filledWeek = if (activePmsma == null && savedAncRecords.any { it.visitNumber == 1 }) {
                            1
                        } else {
                            0
                        },
                        syncState = SyncState.UNSYNCED
                    )
                )
            } else {
                savedPmsmaRecords.filter { it.isActive }.map {
                    val lastVisitRecord = savedPmsmaRecords.filter { it.isActive }
                        .maxByOrNull { it.visitNumber }

                    var eligibilityFilledWeek = 1

                    if (lastVisitRecord != null) {
                        val today = Calendar.getInstance().timeInMillis
                        val gapDays = lastVisitRecord.visitDate?.let { visitDate ->
                            TimeUnit.MILLISECONDS.toDays(today - visitDate)
                        } ?: 0
                        eligibilityFilledWeek = if (gapDays >= 7) 1 else 0
                    }

                    PMSMAStatus(
                        benId = it.benId,
                        visitNumber = it.visitNumber,
                        filledWeek = eligibilityFilledWeek,
                        syncState = it.syncState
                    )
                }.sortedBy { it.visitNumber }
            }
            ,
            savedAncRecords = savedAncRecords,
            pmsmaFillable = if (activePmsma == null) {
                savedAncRecords.any { it.visitNumber >0 }
            } else true,

            hasPmsma = activePmsma != null,
            showAddAnc = if (activePwrRecord == null) {
                false
            } else if (savedAncRecords.isEmpty()) {
                TimeUnit.MILLISECONDS.toDays(getTodayMillis() - lmpDateToUse) >= Konstants.minAnc1Week * 7
            } else {
                lastAncRecord != null &&
                        (lmpDateToUse + TimeUnit.DAYS.toMillis(840)) >
                        (lastAncRecord.ancDate + TimeUnit.DAYS.toMillis(28)) &&
                        lastAncRecord.visitNumber < 8 &&
                        lastAncRecord.ancDate + TimeUnit.DAYS.toMillis(28) < getTodayMillis()
            },
            syncState = if (activePmsma == null && savedAncRecords.isEmpty()) {
                null
            } else if (activePmsma?.syncState == SyncState.UNSYNCED ||
                savedAncRecords.any { it.syncState != SyncState.SYNCED }
            ) {
                SyncState.UNSYNCED
            } else {
                SyncState.SYNCED
            }
        ).apply {
            if (activePwrRecord == null && abortionRecord != null) {
                lmpDate = lmpDateToUse
                eddDate = eddDateToUse
                weekOfPregnancy = weekOfPregnancyToUse
                abortionDate = abortionRecord.ancDate
            }
        }
    }

}

data class BenWithAncListDomain(
    val ben: BenBasicDomain,
    val pwr: PregnantWomanRegistrationCache?,
    val anc: List<AncStatus>,
    val ancDate: Long = 0L,
    val pmsma: List<PMSMAStatus>,
    val savedAncRecords: List<PregnantWomanAncCache>,


    var lmpDate: Long? = null,
    var eddDate: Long? = null,
    var weekOfPregnancy: Int? = null,
    var abortionDate: Long? = null,

    val showAddHomeVisit: Boolean = false,
    val showViewHomeVisit: Boolean = false,
    val showAddAnc: Boolean,
    val pmsmaFillable: Boolean,
    val hasPmsma: Boolean,
    val showViewAnc: Boolean = anc.isEmpty(),
    val syncState: SyncState?
) {
    val finalLmpDate: Long? get() = pwr?.lmpDate ?: lmpDate
    val finalEddDate: Long? get() =
        pwr?.let { it.lmpDate + TimeUnit.DAYS.toMillis(280) } ?: eddDate

    val finalWeeksOfPregnancy: Int?
        get() = finalLmpDate?.let {
            (TimeUnit.MILLISECONDS.toDays(getTodayMillis() - it) / 7).toInt()
        } ?: weekOfPregnancy

    val lmpString: String? get() = finalLmpDate?.let { getDateString(it) }
    val eddString: String? get() = finalEddDate?.let { getDateString(it) }
    val weeksOfPregnancy: String
        get() = finalWeeksOfPregnancy?.toString() ?: "N/A"



    val abortionDateString: String? get() = abortionDate?.let { getDateString(it) }

    val isAbortionFormFilled: Boolean
        get() = savedAncRecords.any { !it.serialNo.isNullOrBlank() || it.terminationDoneBy != null }

    val isDeliveryButtonVisible: Boolean
        get() = (finalWeeksOfPregnancy ?: 0) > 22
}



