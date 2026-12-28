package org.piramalswasthya.sakhi.ui.home_activity.maternal_health.pregnant_woment_anc_visits.list

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.Toast
import java.util.Calendar
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import com.google.android.material.datepicker.CalendarConstraints
import com.google.android.material.datepicker.CompositeDateValidator
import com.google.android.material.datepicker.DateValidatorPointBackward
import com.google.android.material.datepicker.DateValidatorPointForward
import com.google.android.material.datepicker.MaterialDatePicker
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.piramalswasthya.sakhi.R
import org.piramalswasthya.sakhi.adapters.AncVisitListAdapter
import org.piramalswasthya.sakhi.contracts.SpeechToTextContract
import org.piramalswasthya.sakhi.database.shared_preferences.PreferenceDao
import org.piramalswasthya.sakhi.databinding.FragmentDisplaySearchRvButtonBinding
import org.piramalswasthya.sakhi.helpers.EcFilterType
import org.piramalswasthya.sakhi.model.BenWithAncListDomain
import org.piramalswasthya.sakhi.repositories.ConsentRepo
import org.piramalswasthya.sakhi.ui.home_activity.consent.navigateWithTreatmentConsent
import org.piramalswasthya.sakhi.ui.asha_supervisor.SupervisorActivity
import org.piramalswasthya.sakhi.ui.home_activity.HomeActivity
import org.piramalswasthya.sakhi.ui.home_activity.eligible_couple.EcFilterBottomSheetFragment
import javax.inject.Inject
import org.piramalswasthya.sakhi.ui.home_activity.maternal_health.pmsma.PmsmaViewModel
import org.piramalswasthya.sakhi.ui.home_activity.maternal_health.pmsma.list.PmsmaBottomSheetFragment
import org.piramalswasthya.sakhi.ui.home_activity.maternal_health.pmsma.list.PmsmaVisitsListViewModel
import org.piramalswasthya.sakhi.ui.home_activity.maternal_health.pregnant_woment_anc_visits.form.PwAncFormViewModel
import org.piramalswasthya.sakhi.utils.RoleConstants
import java.util.Collections.list

@AndroidEntryPoint
class PwAncVisitsListFragment : Fragment() {

    @Inject lateinit var consentRepo: ConsentRepo

    @Inject
    lateinit var prefDao: PreferenceDao

    private var _binding: FragmentDisplaySearchRvButtonBinding? = null
    private val binding: FragmentDisplaySearchRvButtonBinding
        get() = _binding!!

    val args: PwAncVisitsListFragmentArgs by lazy {
        PwAncVisitsListFragmentArgs.fromBundle(requireArguments())
    }

    private val viewModel: PwAncVisitsListViewModel by viewModels()
    private val viewModelListPmsma: PmsmaVisitsListViewModel by viewModels()
    private val bottomSheet: AncBottomSheetFragment by lazy { AncBottomSheetFragment() }
    private var bottomSheetPmsma: PmsmaBottomSheetFragment? = null

    private var  bottomSheetAncHomeVisit : AncHomeVisitBottomSheetFragment ? = null

    private var latestBenList: List<BenWithAncListDomain> = emptyList()

    private val sttContract = registerForActivityResult(SpeechToTextContract()) { value ->
        val lowerValue = value.lowercase()
        _binding?.searchView?.setText(lowerValue)
        _binding?.searchView?.setSelection(lowerValue.length)
        viewModel.filterText(lowerValue)
    }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentDisplaySearchRvButtonBinding.inflate(layoutInflater, container, false)

        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        binding.btnNextPage.visibility = View.GONE
        binding.filterText.visibility = View.VISIBLE
        binding.tvSelectedFilter.text = getString(R.string.filter_newest_first)
        binding.ivFilter.setOnClickListener {
            EcFilterBottomSheetFragment(viewModel.getCurrentSort()) { selected ->
                viewModel.setSortFilter(selected)
                _binding?.tvSelectedFilter?.text = when (selected) {
                    EcFilterType.NEWEST_FIRST   -> getString(R.string.filter_newest_first)
                    EcFilterType.OLDEST_FIRST   -> getString(R.string.filter_oldest_first)
                    EcFilterType.AGE_WISE       -> getString(R.string.filter_age_wise)
                    EcFilterType.SYNCING_FIRST  -> getString(R.string.filter_syncing_first)
                    EcFilterType.UNSYNCED_FIRST -> getString(R.string.filter_unsynced_first)
                }
            }.show(childFragmentManager, "ECFilter")
        }
        viewModel.toggleHighRisk(false)
        val benAdapter = AncVisitListAdapter(
            AncVisitListAdapter.PregnancyVisitClickListener(
                showVisits = {
                    viewModel.showAncBottomSheet(
                        it,
                        PwAncVisitsListViewModel.BottomSheetMode.NORMAL
                    )

                    val bottomSheet = AncBottomSheetFragment().apply {
                        arguments = Bundle().apply {
                            putString(
                                AncBottomSheetFragment.ARG_SOURCE,
                                AncBottomSheetFragment.SOURCE_ANC
                            )
                        }
                    }

                    bottomSheet.show(
                        childFragmentManager,
                        "ANC_BOTTOM_SHEET"
                    )
                },
                addVisit = { benId, hhId, visitNumber ->
                    if (findNavController().currentDestination?.id == R.id.pwAncVisitsFragment) {
                        navigateWithTreatmentConsent(
                            consentRepo,
                            benId,
                            PwAncVisitsListFragmentDirections.actionPwAncVisitsFragmentToPwAncFormFragment(
                                benId, hhId.toString(), visitNumber, false
                            ),
                        )
                    }
                },
                pmsma = { benId, hhId, visitNumber ->
                    if (findNavController().currentDestination?.id == R.id.pwAncVisitsFragment) {
                        navigateWithTreatmentConsent(
                            consentRepo,
                            benId,
                            PwAncVisitsListFragmentDirections.actionPwAncVisitsFragmentToPmsmaFragment(
                                benId, hhId, visitNumber
                            ),
                        )
                    }
                }, showPmsmaVisits = { benId, hhId ->
                    viewModel.showAncBottomSheet(
                        benId,
                        PwAncVisitsListViewModel.BottomSheetMode.PMSMA
                    )
                    if (!bottomSheet.isVisible) bottomSheet.show(
                        childFragmentManager,
                        "ANC_BOTTOM_SHEET"
                    )

                }, callBen = {
                    try {
                        val callIntent = Intent(Intent.ACTION_CALL)
                        callIntent.setData(Uri.parse("tel:${it.ben.mobileNo}"))
                        startActivity(callIntent)
                    } catch (e: Exception) {
                        e.printStackTrace()
                        activity?.let {
                            (it as HomeActivity).askForPermissions()
                        }
                        Toast.makeText(
                            requireContext(),
                            "Please allow permissions first",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
              }, addHomeVisit = {benId ->
                    if (findNavController().currentDestination?.id == R.id.pwAncVisitsFragment) {
                        navigateWithTreatmentConsent(
                            consentRepo,
                            benId,
                            PwAncVisitsListFragmentDirections.actionPwAncVisitsFragmentToPwAncCounsellingFormFragment(
                                benId, 0
                            ),
                        )
                    }

                 },
                showHomeVisit = { benId ->
                    if (bottomSheetAncHomeVisit == null || !bottomSheetAncHomeVisit!!.isVisible) {
                        bottomSheetAncHomeVisit = AncHomeVisitBottomSheetFragment().apply {
                            arguments = Bundle().apply {
                                putLong("benId", benId)
                            }
                        }
                        bottomSheetAncHomeVisit!!.show(childFragmentManager, "HomeVisit")

                    }}
                ),true, prefDao,false,true,
            onDeliveryStatusChanged = { item, isDelivered ->


                if (isDelivered) {

                    showDeliveryDatePicker(item)


                }
            }

        )
        binding.rvAny.adapter = benAdapter
        viewLifecycleOwner.lifecycleScope.launch {
            viewModel.benList.collect {list: List<BenWithAncListDomain> ->
                latestBenList = list

                binding.flEmpty.visibility =
                    if (list.isEmpty()) View.VISIBLE else View.GONE

                val benIds = list.map { it.ben.benId}
                viewModel.loadHomeVisitState(benIds)
               // benAdapter.submitList(list)
            }
        }

        viewModel.homeVisitState.observe(viewLifecycleOwner) { stateMap ->

            val updatedList = latestBenList.map { item ->
                val state = stateMap[item.ben.benId]

                item.copy(
                    showAddHomeVisit = state?.canAddHomeVisit ?: false,
                    showViewHomeVisit = state?.canViewHomeVisit ?: false
                )
            }

            benAdapter.submitList(updatedList)
        }

        binding.ibSearch.visibility = View.VISIBLE
        binding.ibSearch.setOnClickListener { sttContract.launch(Unit) }
        val searchTextWatcher = object : TextWatcher {
            override fun beforeTextChanged(p0: CharSequence?, p1: Int, p2: Int, p3: Int) {

            }

            override fun onTextChanged(p0: CharSequence?, p1: Int, p2: Int, p3: Int) {

            }

            override fun afterTextChanged(p0: Editable?) {
                viewModel.filterText(p0?.toString() ?: "")
            }

        }
        binding.searchView.setOnFocusChangeListener { searchView, b ->
            if (b)
                (searchView as EditText).addTextChangedListener(searchTextWatcher)
            else
                (searchView as EditText).removeTextChangedListener(searchTextWatcher)

        }
    }


    override fun onStart() {
        super.onStart()
        activity?.let {
            if (prefDao.getLoggedInUser()?.role.equals(RoleConstants.ROLE_ASHA_SUPERVISOR, true)) {
                (it as SupervisorActivity).updateActionBar(
                    R.drawable.ic__anc_visit,
                    getString(R.string.icon_title_pmt)
                )
            } else {
                (it as HomeActivity).updateActionBar(
                    R.drawable.ic__anc_visit,
                    getString(R.string.icon_title_pmt)
                )
            }
        }
    }

    private fun showDeliveryDatePicker(item: BenWithAncListDomain) {
        val now = System.currentTimeMillis()
        val endOfToday = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 23)
            set(Calendar.MINUTE, 59)
            set(Calendar.SECOND, 59)
            set(Calendar.MILLISECOND, 999)
        }.timeInMillis
        // A future ANC date (bad data / wrong device clock) leaves no valid delivery date, and
        // CalendarConstraints throws IllegalArgumentException when start is after end.
        if (item.ancDate > endOfToday) {
            Toast.makeText(
                requireContext(),
                getString(R.string.delivery_date_cannot_be_before_last_anc_visit_date),
                Toast.LENGTH_SHORT
            ).show()
            return
        }

        val constraints = CalendarConstraints.Builder()
            .setStart(minOf(item.ancDate, now))
            .setEnd(now)
            .setValidator(
                CompositeDateValidator.allOf(
                listOf(
                    DateValidatorPointForward.from(item.ancDate),
                    DateValidatorPointBackward.before(System.currentTimeMillis() + 1)
                )
            ))
            .build()
        val datePicker = MaterialDatePicker.Builder.datePicker()
            .setTitleText(getString(R.string.do_delivery_date))
            .setCalendarConstraints(constraints)

            .build()





        datePicker.addOnPositiveButtonClickListener { selectedDate ->

            if (selectedDate >= item.ancDate) {

                viewModel.updateDeliveryStatus(
                    benId = item.ben.benId,
                    visitNumber = if (item.anc.isEmpty()) {
                        1
                    } else {
                        item.anc.maxOf { it.visitNumber } + 1
                    },
                    isDelivered = true,
                    deliveryDate = selectedDate
                )

            } else {
                Toast.makeText(
                    requireContext(),
                    getString(R.string.delivery_date_cannot_be_before_last_anc_visit_date),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

        datePicker.show(childFragmentManager, "delivery_date")
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

}
