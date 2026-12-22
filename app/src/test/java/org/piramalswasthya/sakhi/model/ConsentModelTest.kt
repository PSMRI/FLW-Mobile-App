package org.piramalswasthya.sakhi.model

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import io.mockk.mockkClass
import io.mockk.unmockkAll
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.piramalswasthya.sakhi.database.room.SyncState
import org.piramalswasthya.sakhi.repositories.ConsentRepo
import org.piramalswasthya.sakhi.repositories.MergedPurposeDecision
import org.piramalswasthya.sakhi.ui.home_activity.consent.ConsentCaptureViewModel
import java.io.File
import java.lang.reflect.Constructor
import java.lang.reflect.InvocationTargetException

class ConsentModelTest {

    private val MARKER = "kotlin.jvm.internal.DefaultConstructorMarker"

    @After
    fun tearDown() {
        unmockkAll()
    }

    private val record = ConsentRecordCache(
        consentLocalId = "c1",
        beneficiaryId = 42L,
        benRegId = 1001L,
        context = ConsentContext.REGISTRATION,
        eventType = "NEW",
        consentingParty = ConsentParty.GUARDIAN,
        projectId = 1,
        configVersion = 2,
        noticeVersionId = 3L,
        languageCode = "en",
        textHash = "hash",
        mode = ConsentMode.WITNESSED,
        declarationText = "text",
        declarationWording = ConsentDeclarationWording.REPRESENTATIVE,
        workerConfirmed = true,
        representativeName = "Rekha",
        representativeRelationship = "Mother",
        capturedBy = 11,
        capturedAt = 100L,
        syncState = SyncState.UNSYNCED,
        witnessName = "W",
        witnessRelationship = "Neighbour",
        guardianType = ConsentGuardianType.PARENT,
        guardianPhone = "9876543210",
        guardianVerification = ConsentGuardianVerification.ID_SIGHTED,
        notifyBySms = true,
        serverConsentId = "S1",
        syncErrorCode = "E",
        syncErrorMessage = "M",
        syncErrorPurposeCode = "P",
    )

    private val notice = ConsentNoticeCache(
        context = ConsentContext.REGISTRATION,
        languageCode = "en",
        languageName = "English",
        projectId = 1,
        noticeVersionId = 7L,
        body = "Body",
        textHash = "hash",
        dataItems = "d",
        retention = "r",
        recipients = "rc",
        withdrawalInfo = "w",
        grievanceInfo = "g",
        declaration = "I agree",
        representativeDeclaration = "On behalf",
        purposesJson = "[]",
        grievanceJson = "{}",
        fetchedAt = 5L,
    )

    private val config = ConsentConfigCache(ConsentContext.REGISTRATION, 1, 2, "{}", 3L)

    private val configDto = ConsentConfigDto(
        enabled = true,
        mandatory = true,
        modes = listOf(ConsentConfigModeDto(ConsentMode.SELF_READ, 1)),
        defaultMode = ConsentMode.SELF_READ,
        purposes = listOf(ConsentConfigPurposeDto("P", true, 1, true)),
        languages = listOf("en"),
    )

    private fun jsonObject() = JsonObject().apply { addProperty("k", "v") }

    private fun jsonArray() = JsonArray().apply { add("v") }

    private fun syncBody() = ConsentSyncBody(
        beneficiaryRegId = 1L,
        eventType = "NEW",
        consentingParty = ConsentParty.SELF,
        noticeVersionId = 2L,
        languageCode = "en",
        textHash = "h",
        channel = "FACILITY",
        mode = ConsentMode.SELF_READ,
        deviceId = "dev",
        capturedAt = "2026-01-01T00:00:00Z",
        decisions = listOf(ConsentSyncDecision("P", "GRANT")),
        evidenceIds = listOf("EV"),
        proof = ConsentSyncProof(true, "w", "r"),
        guardian = ConsentSyncGuardian("PARENT", "n", "r", "p", "v", "w"),
        declaration = ConsentSyncDeclaration("t", "en", 2L, "PATIENT"),
        notify = ConsentSyncNotify("SMS", "9876543210"),
        providerServiceMapId = 1,
        facilityId = 2,
        projectId = 3,
        configVersion = 4,
    )

    private fun samples(): List<Any> = listOf(
        ConsentAccessResult(false, ConsentAccessReason.DENIED),
        config,
        notice,
        record,
        ConsentPurposeDecisionCache("c1", "P", "GRANT", true),
        ConsentRecordWithDecisions(record, listOf(ConsentPurposeDecisionCache("c1", "P", "GRANT", true))),
        ConsentEvidenceCache(
            evidenceLocalId = "e1",
            consentLocalId = "c1",
            type = ConsentEvidenceType.VOICE_CLIP,
            filePath = "/x",
            mimeType = "audio/mp4",
            sha256 = "sha",
            sizeBytes = 10L,
            durationSec = 40,
            idempotencyKey = "k",
            serverEvidenceId = "s",
            syncState = SyncState.SYNCED,
            createdAt = 1L,
            uploadedAt = 2L,
            uploadFailed = true,
            uploadErrorCode = "c",
            uploadErrorMessage = "m",
        ),
        ConsentPurposeStatusCache(1L, "P", "Name", true, false, "GRANTED", "2026-01-01", 1),
        ConsentEventCache("id", 1L, "NEW", "SELF", 2L, "en", "SELF_READ", 3, "at", "FLW", "[]", "why"),
        ConsentPendingActionCache(5L, 1L, "LEGACY", "[]", "since"),
        ConsentConfigRequest("FLW", 11, 1, 2, 3, 4, ConsentContext.REGISTRATION),
        ConsentConfigResponseData(1, 2, "ctx", jsonObject()),
        ConsentNoticeLanguageDto("en", "English"),
        ConsentNoticeDto(1L, "en", "ctx", "b", "h", "d", "r", "rc", "w", "g", jsonArray(), "dec", "rep", jsonObject()),
        ConsentConfigModeDto("SELF_READ", 1),
        ConsentConfigPurposeDto("P", true, 1, false),
        configDto,
        ConsentNoticePurposeDto("P", "n", "d", true, false, 30),
        ConsentGrievanceDto("o", "p", "e", "a", "h"),
        ConsentPurpose("P", "n", "d", true),
        ConsentSyncRow(
            localId = "l",
            type = "CONSENT",
            consent = syncBody(),
            preference = ConsentSyncPreference(listOf("P"), "DENY", mapOf("P" to 1), "dev"),
            withdrawal = ConsentSyncWithdrawal(listOf("P"), mapOf("P" to 1), "why", "dev"),
            beneficiaryRegId = 1L,
            capturedAt = "at",
        ),
        ConsentSyncPreference(listOf("P"), "DENY", mapOf("P" to 1), "dev"),
        ConsentSyncWithdrawal(listOf("P"), mapOf("P" to 1), "why", "dev"),
        syncBody(),
        ConsentSyncDecision("P", "GRANT"),
        ConsentSyncProof(true, "w", "r"),
        ConsentSyncGuardian("PARENT", "n", "r", "p", "v", "w"),
        ConsentSyncDeclaration("t", "en", 2L, "PATIENT"),
        ConsentSyncNotify("SMS", "9876543210"),
        ConsentSyncResult("l", "SAVED", "c", "e", "m", "p"),
        ConsentGetAllRequest(1, 2L, 3L, 4),
        ConsentGetAllBeneficiary(
            1L,
            listOf(ConsentGetAllPurpose("P", "n", true, true, "GRANTED", "v", 1)),
            listOf(ConsentGetAllEvent("c", "NEW", "SELF", 1L, "en", "m", 2, "at", "FLW", jsonArray(), "r")),
            listOf(ConsentGetAllPendingAction("LEGACY", listOf("P"), "since")),
        ),
        ConsentGetAllPurpose("P", "n", true, true, "GRANTED", "v", 1),
        ConsentGetAllEvent("c", "NEW", "SELF", 1L, "en", "m", 2, "at", "FLW", jsonArray(), "r"),
        ConsentGetAllPendingAction("LEGACY", listOf("P"), "since"),
        MergedPurposeDecision("P", "GRANT", true, true, "n", 1L, true, true, "v"),
        ConsentRepo.DownloadResult.Failed("reason"),
        ConsentRepo.Capture(
            beneficiaryId = 1L,
            notice = notice,
            config = config,
            mode = ConsentMode.SELF_READ,
            purposes = listOf(ConsentPurpose("P", "n", null, true)),
            grantedPurposeCodes = setOf("P"),
            declarationText = "d",
            isRepresentative = true,
            workerConfirmed = true,
            representativeName = "n",
            representativeRelationship = "r",
            guardianType = "PARENT",
            guardianPhone = "p",
            guardianVerification = "v",
            witnessName = "w",
            witnessRelationship = "wr",
            notifyBySms = true,
            recording = File("rec.m4a"),
            recordingDurationSec = 40,
        ),
        ConsentCaptureViewModel.GuardianPrefill("n", "r", "p"),
        ConsentCaptureViewModel.Content.Ready(config, configDto, listOf(notice), listOf(ConsentMode.SELF_READ)),
        ConsentCaptureViewModel.SaveState.Saved("id"),
        ConsentCaptureViewModel.Selection(
            languageCode = "en",
            noticeKey = "k",
            noticeRead = true,
            granted = setOf("P"),
            mode = ConsentMode.WITNESSED,
            agreed = true,
            guardian = true,
            representativeName = "n",
            representativeRelationship = "r",
            guardianType = "PARENT",
            guardianPhone = "p",
            guardianVerification = "v",
            witnessName = "w",
            witnessRelationship = "wr",
            readAloudAnswer = true,
            recording = File("rec.m4a"),
            recordingDurationSec = 40,
            notifyBySms = true,
        ),
    )

    @Test
    fun everyDataClass_behavesAsAValueType() {
        samples().forEach { exercise(it) }
    }

    @Test
    fun defaults_areApplied() {
        val access = ConsentAccessResult(true)
        assertNull(access.reason)
        val shortRecord = ConsentRecordCache(
            "c", null, null, "ctx", "NEW", "SELF", 0, 0, 0L, "en", "h", "m", "d", "PATIENT",
            false, null, null, 0, 0L, SyncState.UNSYNCED
        )
        assertNull(shortRecord.witnessName)
        assertNull(shortRecord.guardianType)
        assertFalse(shortRecord.notifyBySms)
        assertNull(shortRecord.serverConsentId)
        assertNull(shortRecord.syncErrorPurposeCode)
        val shortEvidence = ConsentEvidenceCache(
            "e", "c", "VOICE_CLIP", "/f", "audio/mp4", "s", 1L, null, "k", null, SyncState.UNSYNCED, 0L
        )
        assertNull(shortEvidence.uploadedAt)
        assertFalse(shortEvidence.uploadFailed)
        assertNull(shortEvidence.uploadErrorCode)
        assertEquals(0L, ConsentPendingActionCache(benRegId = 1L, reason = "r", purposeCodesJson = "[]", dueSince = null).id)
        val request = ConsentConfigRequest(stateId = 1, districtId = 2, blockId = 3, serviceProviderId = null, context = "c")
        assertEquals("FLW", request.serviceLine)
        assertEquals(11, request.serviceLineId)
        val row = ConsentSyncRow(localId = "l", type = "CONSENT")
        assertNull(row.consent)
        assertNull(row.preference)
        assertNull(row.withdrawal)
        assertNull(row.beneficiaryRegId)
        assertNull(row.capturedAt)
        assertNull(ConsentSyncWithdrawal(listOf("P"), emptyMap(), deviceId = null).reason)
        assertEquals("SMS", ConsentSyncNotify(phone = "1").channel)
        val body = syncBody()
        val defaultChannel = ConsentSyncBody(
            body.beneficiaryRegId, body.eventType, body.consentingParty, body.noticeVersionId, body.languageCode,
            body.textHash, mode = body.mode, deviceId = body.deviceId, capturedAt = body.capturedAt,
            decisions = body.decisions, evidenceIds = body.evidenceIds, proof = body.proof, guardian = null,
            declaration = null, notify = null, providerServiceMapId = null, facilityId = null, projectId = null,
            configVersion = null,
        )
        assertEquals("FACILITY", defaultChannel.channel)
        val merged = MergedPurposeDecision("P", "GRANT", false, false, null, 0L, false)
        assertFalse(merged.fromServer)
        assertNull(merged.serverValidUntil)
        val prefill = ConsentCaptureViewModel.GuardianPrefill("n", "r")
        assertEquals("", prefill.phone)
        val selection = ConsentCaptureViewModel.Selection()
        assertNull(selection.languageCode)
        assertFalse(selection.noticeRead)
        assertTrue(selection.granted.isEmpty())
        assertEquals(0, selection.recordingDurationSec)
        assertNull(ConsentRepo.Capture(
            notice = notice, config = config, mode = "m", purposes = emptyList(), grantedPurposeCodes = emptySet(),
            declarationText = "d", isRepresentative = false, workerConfirmed = true, representativeName = null,
            representativeRelationship = null, guardianType = null, guardianPhone = null, guardianVerification = null,
            witnessName = null, witnessRelationship = null, notifyBySms = false, recording = null,
            recordingDurationSec = null,
        ).beneficiaryId)
    }

    @Test
    fun constantObjects_exposeTheirValues() {
        assertNotNull(ConsentContext)
        assertNotNull(ConsentAccessReason)
        assertNotNull(ConsentEvidenceType)
        assertNotNull(ConsentParty)
        assertNotNull(ConsentDeclarationWording)
        assertNotNull(ConsentGuardianType)
        assertNotNull(ConsentGuardianVerification)
        assertEquals("REGISTRATION", ConsentContext.REGISTRATION)
        assertEquals("CONSENT_NOT_FOUND", ConsentAccessReason.NOT_FOUND)
        assertEquals("GUARDIAN_REQUIRED", ConsentAccessReason.GUARDIAN_REQUIRED)
        assertEquals(listOf("SELF_READ", "READ_ALOUD", "WITNESSED"), ConsentMode.SUPPORTED)
        assertEquals(setOf("SELF_READ", "READ_ALOUD"), ConsentMode.NEEDS_VOICE_CLIP)
        assertEquals("VOICE_CLIP", ConsentEvidenceType.VOICE_CLIP)
        assertEquals("GUARDIAN", ConsentParty.GUARDIAN)
        assertEquals("REPRESENTATIVE", ConsentDeclarationWording.REPRESENTATIVE)
        assertEquals("DISABILITY_GUARDIAN", ConsentGuardianType.DISABILITY_GUARDIAN)
        assertEquals("UNVERIFIED", ConsentGuardianVerification.UNVERIFIED)
        assertEquals(ConsentRepo.DownloadResult.Success, ConsentRepo.DownloadResult.Success)
        assertNotNull(ConsentCaptureViewModel.Content.Loading)
        assertNotNull(ConsentCaptureViewModel.Content.Unavailable)
        assertNotNull(ConsentCaptureViewModel.SaveState.Idle)
        assertNotNull(ConsentCaptureViewModel.SaveState.Saving)
        assertNotNull(ConsentCaptureViewModel.SaveState.Failed)
        assertEquals(
            listOf("IDLE", "WAITING", "RUNNING"),
            ConsentCaptureViewModel.DownloadState.values().map { it.name }
        )
        assertEquals(
            ConsentCaptureViewModel.DownloadState.RUNNING,
            ConsentCaptureViewModel.DownloadState.valueOf("RUNNING")
        )
    }

    private fun exercise(sample: Any) {
        val cls = sample.javaClass
        val ctor = primaryConstructor(cls)
        val n = ctor.parameterCount
        val values = (1..n).map { i ->
            cls.getDeclaredMethod("component$i").apply { isAccessible = true }.invoke(sample)
        }

        val rebuilt = ctor.newInstance(*values.toTypedArray())
        assertEquals(sample, rebuilt)
        assertEquals(sample.hashCode(), rebuilt.hashCode())
        assertEquals(sample.toString(), rebuilt.toString())
        assertTrue(sample == sample)
        assertFalse(sample.equals(null))
        assertFalse(sample.equals(Any()))

        ctor.parameterTypes.forEachIndexed { index, type ->
            variantsFor(type, values[index]).forEach { (variant, comparable) ->
                val args = values.toMutableList()
                args[index] = variant
                val other = try {
                    ctor.newInstance(*args.toTypedArray())
                } catch (e: InvocationTargetException) {
                    null
                } ?: return@forEach
                if (comparable) {
                    assertNotEquals(sample, other)
                    assertNotEquals(other, sample)
                } else {
                    sample.equals(other)
                    other.equals(sample)
                }
                other.hashCode()
                assertTrue(other.toString().isNotEmpty())
            }
        }

        val copy = cls.declaredMethods.first { it.name == "copy" && it.parameterCount == n }
        copy.isAccessible = true
        assertEquals(sample, copy.invoke(sample, *values.toTypedArray()))

        val copyDefault = cls.declaredMethods.firstOrNull { it.name == "copy\$default" }
        if (copyDefault != null) {
            copyDefault.isAccessible = true
            val masks = copyDefault.parameterCount - n - 2
            val blanks = ctor.parameterTypes.map { zeroOf(it) }
            assertEquals(
                sample,
                copyDefault.invoke(null, sample, *blanks.toTypedArray(), *Array<Any?>(masks) { -1 }, null)
            )
            assertEquals(
                sample,
                copyDefault.invoke(null, sample, *values.toTypedArray(), *Array<Any?>(masks) { 0 }, null)
            )
        }

        val defaultsCtor = cls.declaredConstructors.firstOrNull {
            it.parameterTypes.lastOrNull()?.name == MARKER
        }
        if (defaultsCtor != null) {
            defaultsCtor.isAccessible = true
            val masks = defaultsCtor.parameterCount - n - 1
            assertNotNull(defaultsCtor.newInstance(*values.toTypedArray(), *Array<Any?>(masks) { -1 }, null))
            assertEquals(sample, defaultsCtor.newInstance(*values.toTypedArray(), *Array<Any?>(masks) { 0 }, null))
        }
    }

    private fun primaryConstructor(cls: Class<*>): Constructor<*> =
        cls.declaredConstructors
            .filter { c -> c.parameterTypes.none { it.name == MARKER } }
            .maxByOrNull { it.parameterCount }!!
            .apply { isAccessible = true }

    private fun variantsFor(type: Class<*>, old: Any?): List<Pair<Any?, Boolean>> {
        val variants = mutableListOf<Pair<Any?, Boolean>>()
        if (!type.isPrimitive && old != null) variants += null to true
        variants += different(type, old)
        return variants
    }

    private fun different(type: Class<*>, old: Any?): Pair<Any?, Boolean> = when {
        type == String::class.java -> ((old as String?)?.plus("_d") ?: "d") to true
        type == Long::class.javaPrimitiveType || type == Long::class.javaObjectType ->
            (((old as Long?) ?: 0L) + 1L) to true
        type == Int::class.javaPrimitiveType || type == Int::class.javaObjectType ->
            (((old as Int?) ?: 0) + 1) to true
        type == Boolean::class.javaPrimitiveType || type == Boolean::class.javaObjectType ->
            (!((old as Boolean?) ?: false)) to true
        type.isEnum -> type.enumConstants.first { it != old } to true
        List::class.java.isAssignableFrom(type) ->
            (if ((old as List<*>?).isNullOrEmpty()) listOf("d") else emptyList<Any>()) to true
        Set::class.java.isAssignableFrom(type) ->
            (if ((old as Set<*>?).isNullOrEmpty()) setOf("d") else emptySet<Any>()) to true
        Map::class.java.isAssignableFrom(type) ->
            (if ((old as Map<*, *>?).isNullOrEmpty()) mapOf("d" to 1) else emptyMap<Any, Any>()) to true
        type == JsonObject::class.java -> JsonObject().apply { addProperty("d", "d") } to true
        type == JsonArray::class.java -> JsonArray().apply { add("d") } to true
        type == File::class.java -> File("variant.m4a") to true
        else -> mockkClass(type.kotlin, relaxed = true) to false
    }

    private fun zeroOf(type: Class<*>): Any? = when (type) {
        Long::class.javaPrimitiveType -> 0L
        Int::class.javaPrimitiveType -> 0
        Boolean::class.javaPrimitiveType -> false
        Double::class.javaPrimitiveType -> 0.0
        Float::class.javaPrimitiveType -> 0f
        Short::class.javaPrimitiveType -> 0.toShort()
        Byte::class.javaPrimitiveType -> 0.toByte()
        Char::class.javaPrimitiveType -> ' '
        else -> null
    }
}
