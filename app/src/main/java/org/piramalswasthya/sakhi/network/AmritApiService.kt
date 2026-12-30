package org.piramalswasthya.sakhi.network

import okhttp3.MultipartBody
import okhttp3.RequestBody
import okhttp3.ResponseBody
import org.piramalswasthya.sakhi.model.*
import org.piramalswasthya.sakhi.model.dynamicEntity.FormNCDFollowUpSubmitRequest
import org.piramalswasthya.sakhi.model.dynamicEntity.TBReferralFollowUpRequest
import org.piramalswasthya.sakhi.model.dynamicEntity.GCReferralFollowUpRequest
import org.piramalswasthya.sakhi.model.dynamicEntity.TPTFollowUpApiRequest
import org.piramalswasthya.sakhi.model.dynamicEntity.FormSchemaDto
import org.piramalswasthya.sakhi.model.dynamicEntity.FormSubmitRequest
import org.piramalswasthya.sakhi.model.dynamicEntity.NCDFollowUpResponse
import org.piramalswasthya.sakhi.model.dynamicModel.ApiResponse
import org.piramalswasthya.sakhi.model.dynamicModel.HBNCVisitListResponse
import org.piramalswasthya.sakhi.model.dynamicModel.HBNCVisitRequest
import retrofit2.Response
import retrofit2.http.*

interface AmritApiService {
    @Multipart
    @POST("flw-api/maa-meetings/saveAll")
    suspend fun postMaaMeetingMultipart(
        @Part("villageName") villageName: RequestBody,
        @Part("noOfPragnentWoment") noOfPragnentWoment: RequestBody,
        @Part("noOfLactingMother") noOfLactingMother: RequestBody,
        @Part("mitaninActivityCheckList") mitaninActivityCheckList: RequestBody,
        @Part("meetingDate") meetingDate: RequestBody,
        @Part("place") place: RequestBody,
        @Part("participants") participants: RequestBody,
        @Part("ashaId") ashaId: RequestBody,
        @Part("createdBy") createdBy: RequestBody,
        @Part meetingImages: List<MultipartBody.Part>
    ): Response<ResponseBody>


    @Multipart
    @POST("flw-api/sammelans/saveAll")
    suspend fun postSaasBahuSammelanMultipart(
        @Part("date") meetingDate: RequestBody,
        @Part("place") place: RequestBody,
        @Part("participants") participants: RequestBody,
        @Part("ashaId") ashaId: RequestBody,
        @Part meetingImages: List<MultipartBody.Part>
    ): Response<ResponseBody>

    /* ---------- DPDP consent notice download (FLW-1263) ---------- */

    @POST("common-api/customization/consent/fetchConsentConfig")
    suspend fun fetchConsentConfig(
        @Body request: ConsentConfigRequest
    ): Response<ResponseBody>

    @GET("consent-api/consent/v1/notices/active/languages")
    suspend fun getConsentNoticeLanguages(
        @Query("context") context: String,
        @Query("projectId") projectId: Int?
    ): Response<ResponseBody>

    @GET("consent-api/consent/v1/notices/active")
    suspend fun getActiveConsentNotice(
        @Query("context") context: String,
        @Query("lang") languageCode: String,
        @Query("projectId") projectId: Int?
    ): Response<ResponseBody>

    /* ---------- DPDP consent sync (FLW-1263) ---------- */
    /* These three need the AMRIT session key in Authorization (the interceptor does not add it). */

    /** API 6: one proof file. Reuse [idempotencyKey] when retrying the same file. */
    @Multipart
    @POST("consent-api/consent/v1/evidence")
    suspend fun uploadConsentEvidence(
        @Header("Authorization") authorization: String,
        @Header("Idempotency-Key") idempotencyKey: String,
        @Part file: MultipartBody.Part,
        @Part("type") type: RequestBody,
        @Part("sha256") sha256: RequestBody,
        @Part("durationSec") durationSec: RequestBody?,
    ): Response<ResponseBody>

    /** API 20: a JSON array of 1 to 100 rows. */
    @POST("consent-api/consent/v1/sync/mobile/saveAll")
    suspend fun saveAllConsents(
        @Header("Authorization") authorization: String,
        @Body rows: RequestBody,
    ): Response<ResponseBody>

    /** API 21: consent changes for the ASHA's beneficiaries between fromDate and toDate. */
    @POST("consent-api/consent/v1/sync/mobile/getAll")
    suspend fun getAllConsents(
        @Header("Authorization") authorization: String,
        @Body request: RequestBody,
    ): Response<ResponseBody>

    @POST("flw-api/maa-meetings/getAll")
    suspend fun getMaaMeetings(@Body userDetail: GetDataRequest): Response<ResponseBody>

    @POST("flw-api/sammelans/getAll")
    suspend fun getSaasBahuSammelans(@Body userDetail: GetDataRequest): Response<ResponseBody>

    @Headers("No-Auth: true", "User-Agent: okhttp")
    @POST("common-api/user/userAuthenticate")
    suspend fun getJwtToken(@Body json: TmcAuthUserRequest): Response<ResponseBody>

    @Headers("No-Auth: true","User-Agent: okhttp")
    @POST("common-api/user/refreshToken")
    suspend fun getRefreshToken(@Body json: TmcRefreshTokenRequest): Response<ResponseBody>

    @GET("flw-api/user/getUserDetail")
//    @GET("user/getUserRole")
    suspend fun getUserDetailsById(
        @Query("userId") userId: Int
    ): UserNetworkResponse

    @POST("common-api/firebaseNotification/updateToken")
    suspend fun saveFirebaseToken(@Body json: @JvmSuppressWildcards Map<String, Any>): Response<ResponseBody>

    // NOTE: placeholder — the backend contract for unbinding a device token from a user on
    // logout is not yet confirmed. Path + request body will be reconciled with the AMRIT team.
    @POST("common-api/firebaseNotification/clearUserToken")
    suspend fun clearFirebaseToken(@Body json: @JvmSuppressWildcards Map<String, Any>): Response<ResponseBody>

    // --- In-app notifications (T8) ---
    // NOTE: dummy/placeholder endpoints — the backend contract is not yet confirmed.
    // Paths + request/response shapes will be reconciled when the AMRIT team finalizes it.
    @POST("flw-api/notification/list")
    suspend fun getNotifications(): Response<NotificationListResponse>

    @PUT("flw-api/notification/{notificationId}/read")
    suspend fun markNotificationRead(@Path("notificationId") notificationId: Long): Response<ResponseBody>

    @POST("flw-api/notification/markAllRead")
    suspend fun markAllNotificationsRead(@Body request: NotificationUserRequest): Response<ResponseBody>

    @POST("flw-api/notification/clear")
    suspend fun clearNotifications(@Body request: NotificationIdsRequest): Response<ResponseBody>

    @POST("flw-api/notification/clearAll")
    suspend fun clearAllNotifications(@Body request: NotificationUserRequest): Response<ResponseBody>

    @POST("tm-api/registrar/registrarBeneficaryRegistrationNew")
    suspend fun getBenIdFromBeneficiarySending(@Body beneficiaryDataSending: BeneficiaryDataSending): Response<ResponseBody>

    @POST("hwc-facility-service/registrar/registrarBeneficaryRegistrationNew")
    suspend fun getBenIdFromBeneficiarySending(@Body benCHOPost: BenCHOPost): Response<ResponseBody>

    @POST("identity-api/rmnch/syncDataToAmrit")
    suspend fun submitRmnchDataAmrit(@Body sendingRMNCHData: SendingRMNCHData): Response<ResponseBody>

    @POST("flw-api/asha/editProfile")
    suspend fun submitAshaProfileData(@Body sendAshaPost: ProfileActivityCache): Response<ResponseBody>

    //    @POST("beneficiary/getBeneficiaryData")
    @POST("flw-api/beneficiary/getBeneficiaryData")
    suspend fun getBeneficiaries(@Body userDetail: GetDataPaginatedRequest): Response<ResponseBody>

    // FLW-1250: households of the ASHA, including those without any member
    @POST("flw-api/beneficiary/getHouseholdData")
    suspend fun getHouseholds(@Body userDetail: GetDataPaginatedRequest): Response<ResponseBody>

    @POST("flw-api/generalOpd/getBeneficiaries")
    suspend fun getgeneralOPDBeneficiaries(@Body userDetail: GetDataPaginatedRequestForGeneralOPD): Response<ResponseBody>

    @POST("common-api/beneficiaryConsent/sendConsent")
    suspend fun sendOtp(@Body sendOtpRequest: sendOtpRequest): Response<ResponseBody>

    @POST("common-api/beneficiaryConsent/resendConsent")
    suspend fun resendOtp(@Body sendOtpRequest: sendOtpRequest): Response<ResponseBody>

    @POST("common-api/beneficiaryConsent/validateConsent")
    suspend fun validateOtp(@Body validateOtp: ValidateOtpRequest ): Response<ResponseBody>

    @POST("flw-api/cbac/getAll")
    suspend fun getCbacs(@Body userDetail: GetDataPaginatedRequest): Response<ResponseBody>

    @POST("/hwc-api/NCD/getByUserCbacDetails")
    suspend fun getCbacData(@Body getcbacRequest: GetCBACRequest) : Response<ResponseBody>

    @POST("/hwc-api/common/getBenReferDetailsByCreatedBy")
    suspend fun getCbacReferData(@Body getcbacRequest: GetCBACRequest) : Response<ResponseBody>

//    @POST("flw-api/cbac/saveAll")
    @POST("hwc-api/NCD/save/nurseData")
    suspend fun postCbacs(/*@Url url : String  ="http://192.168.1.94:8081/cbac/saveAll",*/@Body list: CbacRequest): Response<ResponseBody>

    @POST("hwc-api/NCD/save/referDetails")
    suspend fun postRefer(@Body list: ReferralRequest): Response<ResponseBody>


    //    @POST("tb/screening/getAll")
    @POST("flw-api/tb/screening/getAll")
    suspend fun getTBScreeningData(@Body userDetail: GetDataPaginatedRequest): Response<ResponseBody>

    @POST("flw-api/tb/suspected/getAll")
//    @POST("tb/suspected/getAll")
    suspend fun getTBSuspectedData(@Body userDetail: GetDataPaginatedRequest): Response<ResponseBody>

    @GET("flw-api/tb/confirmed/getAll")
    suspend fun getTBConfirmedData(): Response<ResponseBody>


    @POST("flw-api/tb/screening/saveAll")
//    @POST("tb/screening/saveAll")
    suspend fun saveTBScreeningData(@Body tbScreeningRequestDTO: TBScreeningRequestDTO): Response<ResponseBody>

    @POST("flw-api/disease/kalaAzar/saveAll")
    suspend fun saveKalaAzarScreeningData(@Body kalaAzarScreenRequestDTO: KalaAzarScreeningRequestDTO): Response<ResponseBody>

    @POST("flw-api/disease/malaria/saveAll")
    suspend fun saveMalariaScreeningData(@Body malariaScreeningRequestDTO: MalariaScreeningRequestDTO): Response<ResponseBody>

    @POST("flw-api/disease/leprosy/saveAll")
    suspend fun saveLeprosyScreeningData(@Body leprosyScreeningRequestDTO: LeprosyScreeningRequestDTO): Response<ResponseBody>


    @POST("flw-api/disease/aesJe/saveAll")
    suspend fun saveAESScreeningData(@Body aesScreeningRequestDTO: AESScreeningRequestDTO): Response<ResponseBody>

    @POST("flw-api/disease/filaria/saveAll")
    suspend fun saveFilariaScreeningData(@Body filariaScreeningRequestDTO: FilariaScreeningRequestDTO): Response<ResponseBody>

    @POST("flw-api/disease/leprosy/getAll")
    suspend fun getAllLeprosyData(@Body request: GetDataPaginatedRequestForDisease): Response<ResponseBody>

    @POST("flw-api/disease/leprosy/followUp/getAll")
    suspend fun getAllLeprosyFollowUpData(@Body request: GetDataPaginatedRequestForDisease): Response<ResponseBody>

    @POST("flw-api/disease/leprosy/followUp/saveAll")
    suspend fun saveLeprosyFollowUpData(@Body request: List<LeprosyFollowUpDTO>): Response<ResponseBody>

    @POST("flw-api/disease/getAllDisease")
    suspend fun getMalariaScreeningData(@Body userDetail: GetDataPaginatedRequestForDisease): Response<ResponseBody>

    @GET("flw-api/irsRound/list/{householdId}")
    suspend fun getScreeningData(
        @Path("householdId") householdId: Long
    ): Response<ResponseBody>

    @POST("flw-api/adolescentHealth/getAll")
    suspend fun getAdolescentHealthData(@Body userDetail: GetDataPaginatedNewRequest): Response<ResponseBody>

    @POST("flw-api/adolescentHealth/saveAll")
    suspend fun saveAdolescentHealthData(@Body adolescentHealthRequestDTO: AdolescentHealthRequestDTO): Response<ResponseBody>

    @POST("flw-api/tb/suspected/saveAll")
    suspend fun saveTBSuspectedData(@Body tbSuspectedRequestDTO: TBSuspectedRequestDTO): Response<ResponseBody>

    @POST("flw-api/tb/referralFollowUp/save")
    suspend fun saveTBReferralFollowUp(
        @Body request: TBReferralFollowUpRequest
    ): Response<ResponseBody>

    @POST("flw-api/tb/referralFollowUp/getAll")
    suspend fun getTBReferralFollowUps(
        @Body userDetail: GetDataPaginatedRequest
    ): Response<ResponseBody>

    // General Check-up referral follow-up: a list of records per save.
    @POST("flw-api/generalCheckUpFollowUp/saveAll")
    suspend fun saveGCReferralFollowUp(
        @Body request: List<GCReferralFollowUpRequest>
    ): Response<ResponseBody>

    @POST("flw-api/generalCheckUpFollowUp/getAll")
    suspend fun getGCReferralFollowUps(
        @Body userDetail: GetDataPaginatedRequest
    ): Response<ResponseBody>

    @POST("flw-api/tb/tptFollowUp/save")
    suspend fun saveTPTFollowUp(@Body request: TPTFollowUpApiRequest): Response<ResponseBody>

    @POST("flw-api/tb/tptFollowUp/getAll")
    suspend fun getTPTFollowUps(@Body userDetail: GetDataPaginatedRequest): Response<ResponseBody>

    @POST("flw-api/tb/confirmed/save")
    suspend fun saveTBConfirmedData(@Body tbConfirmedRequestDTO: TBConfirmedRequestDTO): Response<ResponseBody>

    @POST("flw-api/follow-up/save")
    suspend fun saveMalariaConfirmedData(@Body malariaConfirmedRequestDTO: MalariaConfirmedRequestDTO): Response<ResponseBody>

    @POST("flw-api/follow-up/get")
    suspend fun getMalariaConfirmedData(@Body malariaConfirmedRequestDTO: GetDataPaginatedRequestForDisease): Response<ResponseBody>

    @POST("flw-api/highRisk/pregnant/assess/getAll")
//    @POST("highRisk/pregnant/assess/getAll")
    suspend fun getHRPAssessData(@Body userDetail: GetDataPaginatedRequest): Response<ResponseBody>

    @POST("flw-api/forms/villageLevel/getAll")
    suspend fun getVLFData(@Body userDetail: GetVHNDRequest): Response<ResponseBody>

    @POST("flw-api/forms/villageLevel/vhnd/saveAll")
    suspend fun saveVHNDData(@Body userDataDTO: UserDataDTO<VHNDDTO>): Response<ResponseBody>

    @POST("flw-api/forms/villageLevel/vhnc/saveAll")
    suspend fun saveVHNCData(@Body userDataDTO: UserDataDTO<VHNCDTO>): Response<ResponseBody>

    @POST("flw-api/forms/villageLevel/phc/saveAll")
    suspend fun savePHCData(@Body userDataDTO: UserDataDTO<PHCReviewDTO>): Response<ResponseBody>

    @POST("flw-api/forms/villageLevel/ahd/saveAll")
    suspend fun saveAHDData(@Body userDataDTO: UserDataDTO<AHDDTO>): Response<ResponseBody>

    @POST("flw-api/forms/villageLevel/deworming/saveAll")
    suspend fun saveDewormingData(@Body userDataDTO: UserDataDTO<DewormingDTO>): Response<ResponseBody>

    @Multipart
    @POST("flw-api/campaign/ors/distribution/saveAll")
    suspend fun saveORSCampaignData(
        @Part campaignData: List<MultipartBody.Part>
    ): Response<ResponseBody>

    @POST("flw-api/campaign/ors/distribution/getAll")
    suspend fun getORSCampaignData(): Response<ResponseBody>

    @Multipart
    @POST("flw-api/campaign/polio/campaign/saveAll")
    suspend fun savePulsePolioCampaignData(
        @Part campaignData: List<MultipartBody.Part>
    ): Response<ResponseBody>

    @POST("flw-api/campaign/polio/campaign/getAll")
    suspend fun getPulsePolioCampaignData(): Response<ResponseBody>

    @POST("flw-api/highRisk/pregnant/assess/saveAll")
//    @POST("highRisk/pregnant/assess/saveAll")
    suspend fun saveHRPAssessData(@Body userDataDTO: UserDataDTO<HRPPregnantAssessDTO>): Response<ResponseBody>

    @POST("flw-api/highRisk/assess/getAll")
//    @POST("highRisk/pregnant/assess/getAll")
    suspend fun getHighRiskAssessData(@Body userDetail: GetDataPaginatedRequest): Response<ResponseBody>

    @GET("flw-api/micro-birthPlan/getAll")
    suspend fun getMicroBirthPlanAssessData(@Query("userId") userId: Int): Response<ResponseBody>

    @POST("flw-api/micro-birthPlan/saveAll")
    suspend fun saveMicroBirthPlanAssessData(@Body userDataDTO: UserDataDTO<HRPMicroBirthPlanDTO>): Response<ResponseBody>


    @POST("flw-api/highRisk/assess/saveAll")
//    @POST("highRisk/pregnant/assess/saveAll")
    suspend fun saveHighRiskAssessData(@Body userDataDTO: UserDataDTO<HighRiskAssessDTO>): Response<ResponseBody>


    @POST("flw-api/highRisk/pregnant/track/getAll")
//    @POST("highRisk/pregnant/track/getAll")
    suspend fun getHRPTrackData(@Body userDetail: GetDataPaginatedRequest): Response<ResponseBody>

    @POST("flw-api/highRisk/pregnant/track/saveAll")
//    @POST("highRisk/pregnant/track/saveAll")
    suspend fun saveHRPTrackData(@Body userDataDTO: UserDataDTO<HRPPregnantTrackDTO>): Response<ResponseBody>

    @POST("flw-api/highRisk/nonPregnant/assess/getAll")
//    @POST("highRisk/nonPregnant/assess/getAll")
    suspend fun getHRNonPAssessData(@Body userDetail: GetDataPaginatedRequest): Response<ResponseBody>

    @POST("flw-api/highRisk/nonPregnant/assess/saveAll")
//    @POST("highRisk/nonPregnant/assess/saveAll")
    suspend fun saveHRNonPAssessData(@Body userDataDTO: UserDataDTO<HRPNonPregnantAssessDTO>): Response<ResponseBody>


    @POST("flw-api/highRisk/nonPregnant/track/getAll")
//    @POST("highRisk/nonPregnant/track/getAll")
    suspend fun getHRNonPTrackData(@Body userDetail: GetDataPaginatedRequest): Response<ResponseBody>

    @POST("flw-api/highRisk/nonPregnant/track/saveAll")
//    @POST("highRisk/nonPregnant/track/saveAll")
    suspend fun saveHRNonPTrackData(@Body userDataDTO: UserDataDTO<HRPNonPregnantTrackDTO>): Response<ResponseBody>

    @POST("identity-api/id/getByBenId")
    suspend fun getBeneficiaryWithId(@Query("benId") benId: Long): Response<ResponseBody>

    @POST("fhir-api/healthIDWithUID/createHealthIDWithUID")
    suspend fun createHid(@Body createHealthIdRequest: CreateHealthIdRequest): Response<ResponseBody>

    @POST("fhir-api/healthID/getBenhealthID")
    suspend fun getBenHealthID(@Body getBenHealthIdRequest: GetBenHealthIdRequest): Response<ResponseBody>

    //@POST("fhir-api/healthID/mapHealthIDToBeneficiary")
    @POST("fhir-api/healthIDRecord/mapHealthIDToBeneficiary")
    suspend fun mapHealthIDToBeneficiary(@Body mapHIDtoBeneficiary: MapHIDtoBeneficiary): Response<ResponseBody>

    @POST("fhir-api/healthIDRecord/addHealthIdRecord")
    suspend fun addHealthIdRecord(@Body addHealthIdRecord: AddHealthIdRecord): Response<ResponseBody>

    @POST("fhir-api/healthIDCard/generateOTP")
    suspend fun generateOtpHealthId(@Body generateOtpHid: GenerateOtpHid): Response<ResponseBody>

    @POST("fhir-api/healthIDCard/verifyOTPAndGenerateHealthCard")
    suspend fun verifyOtpAndGenerateHealthCard(@Body validateOtpHid: ValidateOtpHid): Response<ResponseBody>

    @POST("flw-api/couple/register/saveAll")
    suspend fun postEcrForm(@Body ecrPostList: List<EcrPost>): Response<ResponseBody>

    @POST("flw-api/couple/tracking/saveAll")
    suspend fun postEctForm(@Body ectPostList: List<ECTNetwork>): Response<ResponseBody>

    @POST("flw-api/couple/register/getAll")
    suspend fun getEcrFormData(@Body userDetail: GetDataPaginatedRequest): Response<ResponseBody>

    @POST("flw-api/couple/tracking/getAll")
    suspend fun getEctFormData(@Body userDetail: GetDataPaginatedRequest): Response<ResponseBody>

    @POST("flw-api/maternalCare/deliveryOutcome/saveAll")
    suspend fun postDeliveryOutcomeForm(
        @Body deliveryOutcomeList: List<DeliveryOutcomePost>,
        /*@Url url : String  ="http://192.168.1.105:8081/maternalCare/deliveryOutcome/saveAll"*/
    ): Response<ResponseBody>

    @POST("flw-api/maternalCare/deliveryOutcome/getAll")
    suspend fun getDeliveryOutcomeData(@Body userDetail: GetDataPaginatedRequest): Response<ResponseBody>

    @POST("flw-api/maternalCare/ancVisit/saveAll")
    suspend fun postAncForm(@Body ancPostList: List<ANCPost>): Response<ResponseBody>

    @POST("flw-api/maternalCare/ancVisit/getAll")
    suspend fun getAncVisitsData(@Body userDetail: GetDataPaginatedRequest): Response<ResponseBody>

    @POST("flw-api/maternalCare/pregnantWoman/saveAll")
    suspend fun postPwrForm(@Body pwrPostList: List<PwrPost>): Response<ResponseBody>

    @POST("flw-api/maternalCare/pregnantWoman/getAll")
    suspend fun getPwrData(@Body userDetail: GetDataPaginatedRequest): Response<ResponseBody>

    @POST("flw-api/maternalCare/pmsma/saveAll")
    suspend fun postPmsmaForm(@Body pmsmaPostList: List<PmsmaPost>): Response<ResponseBody>

    @POST("flw-api/maternalCare/pmsma/getAll")
    suspend fun getPmsmaData(@Body userDetail: GetDataPaginatedRequest): Response<ResponseBody>

    @POST("flw-api/maternalCare/infant/saveAll")
    suspend fun postInfantRegForm(@Body deliveryOutcomeList: List<InfantRegPost>): Response<ResponseBody>

    @POST("flw-api/maternalCare/infant/getAll")
    suspend fun getInfantRegData(@Body userDetail: GetDataPaginatedRequest): Response<ResponseBody>

    @POST("flw-api/child-care/vaccination/saveAll")
    suspend fun postChildImmunizationDetails(@Body immunizationList: List<ImmunizationPost>): Response<ResponseBody>

    @POST("flw-api/child-care/vaccination/getAll")
    suspend fun getChildImmunizationDetails(@Body userDetail: GetDataPaginatedRequest): Response<ResponseBody>

    @POST("flw-api/maternalCare/pnc/saveAll")
    suspend fun postPncForm(@Body ancPostList: List<PNCNetwork>): Response<ResponseBody>

    @POST("flw-api/maternalCare/pnc/getAll")
    suspend fun getPncVisitsData(@Body userDetail: GetDataPaginatedRequest): Response<ResponseBody>

    @GET("flw-api/child-care/vaccine/getAll")
    suspend fun getAllChildVaccines(@Query("category") category: String): Response<ResponseBody>

    @POST("flw-api/death-reports/mdsr/saveAll")
    suspend fun postMdsrForm(@Body mdsrPostList: List<MdsrPost>): Response<ResponseBody>

    @POST("flw-api/death-reports/mdsr/getAll")
    suspend fun getMdsrData(@Body userDetail: GetDataPaginatedRequest): Response<ResponseBody>

    @POST("flw-api/death-reports/cdr/saveAll")
    suspend fun postCdrForm(@Body cdrPostList: List<CDRPost>): Response<ResponseBody>

    @POST("flw-api/death-reports/cdr/getAll")
    suspend fun getCdrData(@Body userDetail: GetDataPaginatedRequest): Response<ResponseBody>

    @POST("flw-api/incentive/masterData/getAll")
    suspend fun getAllIncentiveActivities(@Body requestBody: IncentiveActivityListRequest): Response<ResponseBody>

    @GET("/flw-api/asha/getProfile")
    suspend fun getAshaProfileData(@Query("employeeId") userId: Int): Response<ResponseBody>

    @POST("flw-api/incentive/fetchUserData")
    suspend fun getAllIncentiveRecords(@Body requestBody: IncentiveRecordListRequest): Response<ResponseBody>

    @POST("flw-api/child-care/hbncVisit/getAll")
    suspend fun getHBNCDetailsFromServer(@Body getDataPaginatedRequest: GetDataPaginatedRequest): Response<ResponseBody>

    @POST("flw-api/child-care/hbncVisit/saveAll")
    suspend fun pushHBNCDetailsToServer(@Body hbncPostList: List<HBNCPost>): Response<ResponseBody>

    @POST("flw-api/child-care/hbyc/getAll")
    suspend fun getHBYCFromServer(@Body getDataPaginatedRequest: GetDataPaginatedRequest): Response<ResponseBody>

    @POST("flw-api/child-care/hbyc/saveAll")
    suspend fun pushHBYCToServer(@Body hbncPostList: List<HbycPost>): Response<ResponseBody>

    @GET("common-api/dynamicForm/form/{formId}/fields")
    suspend fun fetchFormSchema(
        @Path("formId") formId: String,
        @Query("lang") lang: String
    ): Response<ApiResponse<FormSchemaDto>>


    @POST("flw-api/child-care/hbncVisit/saveAll")
    suspend fun submitForm(
        @Body request: List<FormSubmitRequest>
    ): Response<Unit>

    @POST("flw-api/child-care/{formName}/saveAll")
    suspend fun submitChildCareForm(
        @Path("formName") formName: String,
        @Body request: List<FormSubmitRequest>
    ): Response<Unit>

      @POST("flw-api/disease/cdtfVisit/saveAll")
    suspend fun submitNCDFollowUp(
        @Body request: List<FormNCDFollowUpSubmitRequest>
    ): Response<Unit>

    @POST("flw-api/disease/cdtfVisit/getAll")
    suspend fun getAllFormNCDFollowUp(
        @Body request: HBNCVisitRequest
    ): Response <NCDFollowUpResponse>

    @POST("flw-api/beneficiary/{formName}/saveAll")
    suspend fun submitEyeSurgeryForm(
        @Path("formName") formName: String,
        @Body request: List<FormSubmitRequest>
    ): Response<Unit>

    @POST("flw-api/disease/{formName}/saveAll")
    suspend fun submitDiseaseMosquitoForm(
        @Path("formName") formName: String,
        @Body request: List<FormSubmitRequest>
    ): Response<Unit>


    @POST("flw-api/child-care/hbncVisit/getAll")
    suspend fun getAllHbncVisits(
        @Body request: HBNCVisitRequest
    ): Response<HBNCVisitListResponse>

    @POST("flw-api/child-care/{formName}/getAll")
    suspend fun getAllFormVisits(
        @Path("formName") formName: String,
        @Body request: HBNCVisitRequest
    ): Response<HBNCVisitListResponse>

    @POST("flw-api/beneficiary/{formName}/getAll")
    suspend fun getAllEyeSurgeryFormVisits(
        @Path("formName") formName: String,
        @Body request: HBNCVisitRequest
    ): Response<HBNCVisitListResponse>

    @POST("flw-api/disease/{formName}/getAll")
    suspend fun getAllDiseaseMosquitoFormVisits(
        @Path("formName") formName: String,
        @Body request: HBNCVisitRequest
    ): Response<HBNCVisitListResponse>

    @POST("flw-api/child-care/hbycVisit/saveAll")
    suspend fun submitFormhbyc(
        @Body request: List<FormSubmitRequest>
    ): Response<Unit>

    @POST("flw-api/maternalCare/ancVisit/counselling/saveAll")
    suspend fun  submitFromANC(
        @Body request: List<FormSubmitRequest>
    ): Response<com.google.gson.JsonElement>


    @POST("flw-api/child-care/hbycVisit/getAll")
    suspend fun getAllHbycVisits(
        @Body request: HBNCVisitRequest
    ): Response<HBNCVisitListResponse>

    @POST("flw-api/maternalCare/ancVisit/counselling/getAll")
    suspend fun getAllAncVisits(
        @Body request: HBNCVisitRequest
    ): Response<HBNCVisitListResponse>

    @Multipart
    @POST("flw-api/uwin/session/saveAll")
    suspend fun saveUwinSession(
        @Part("meetingDate") meetingDate: RequestBody,
        @Part("place") place: RequestBody,
        @Part("participants") participants: RequestBody,
        @Part("ashaId") ashaId: RequestBody,
        @Part("createdBy") createdBy: RequestBody,
        @Part images: List<MultipartBody.Part>? = null
    ): Response<ResponseBody>

    // ── General Check-up (FLW-1229) ──────────────────────────────────────────
    // Paths and bodies agreed with the server team in FLW-1228. Referrals and their follow-up
    // use the existing referral and CDTF_001 follow-up APIs.
    // Envelope: { "statusCode": 200, "status": "Success", "errorMessage": ..., "data": ... }.

    /**
     * General Check-up upload: the generic dynamic-form submit, one [FormSubmitRequest] per check-up
     * (formId general_check_up). Response: { statusCode: 200, data: … }; if data carries
     * `saved` / `rejected` lists of { checkupId }, they are applied per record.
     */
    @POST("flw-api/disease/generalCheckUp/saveAll")
    suspend fun saveGeneralCheckups(@Body checkups: List<FormSubmitRequest>): Response<ResponseBody>

    /**
     * General Check-up download, same pattern as the other dynamic forms' getAll: request
     * [HBNCVisitRequest]; data = list of { id, beneficiaryId, houseHoldId, visitDate, fields }.
     */
    @POST("flw-api/disease/generalCheckUp/getAll")
    suspend fun getAllGeneralCheckups(@Body request: HBNCVisitRequest): Response<ResponseBody>

    @POST("flw-api/uwin/session/getAll")
    suspend fun getAllUwinSessions(
        @Body request: UwinGetAllRequest
    ): Response<ResponseBody>

    @POST("flw-api/campaign/filariasis/campaign/getAll")
    suspend fun getFilariaMdaCampaign(): Response<ResponseBody>

    @Multipart
    @POST("flw-api/campaign/filariasis/campaign/saveAll")
    suspend fun saveFilariaMdaCampaign( @Part campaignData: List<MultipartBody.Part>): Response<ResponseBody>


    @POST("flw-api/ashaSupervisor/dashboard")
    suspend fun getAshaSupervisorDashboard(
        @Body body: Map<String, Int>
    ): Response<ResponseBody>

    @POST("flw-api/ashaSupervisor/getSubCenter")
    suspend fun getSubCenterDashboard(
        @Body body: Map<String, Int>
    ): Response<ResponseBody>


    @POST("flw-api/ashaSupervisor/getAshaListByFacility")
    suspend fun getAshaListByFacility(
        @Body body: Map<String, Int>
    ): Response<ResponseBody>

    @POST("flw-api/ashaSupervisor/updateApprovalStatus")
    suspend fun updateApprovalStatus(
        @Body body: Map<String, @JvmSuppressWildcards Any>
    ): Response<ResponseBody>

    @POST("flw-api/incentive/claimedIncentiveByUser")
    suspend fun getClaimedIncentiveByUser(
        @Body requestBody: Map<String, @JvmSuppressWildcards Any>
    ): Response<ResponseBody>

    @POST("flw-api/incentive/AllIncentiveByActivityId")
    suspend fun getActivityDetailRecords(
        @Body requestBody: Map<String, @JvmSuppressWildcards Any>): Response<ResponseBody>

    @POST("flw-api/incentive/updateClaim")
    suspend fun claimAshaIncentive(
        @Body body: Map<String, @JvmSuppressWildcards Any>
    ): Response<ResponseBody>

    @Multipart
    @POST("flw-api/incentive/update")
    suspend fun uploadIncentiveDocuments(
        @Part("id") id: RequestBody,
        @Part("userId") userId: RequestBody,
        @Part("moduleName") moduleName: RequestBody,
        @Part("activityName") activityName : RequestBody,
        @Part images: List<MultipartBody.Part>


    ): Response<UploadResponse>


    @POST("flw-api/UserRegistration/GetUserDetailsByAyushmanCardNo")
    suspend fun getUserDetailsByAyushmanCardNo(
        @Body request: UserDetailsByAyushmanCardNoRequest
    ): Response<ResponseBody>

}
