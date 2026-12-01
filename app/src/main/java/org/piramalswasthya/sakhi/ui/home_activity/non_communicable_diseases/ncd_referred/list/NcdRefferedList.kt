package org.piramalswasthya.sakhi.ui.home_activity.non_communicable_diseases.ncd_referred.list

import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import androidx.lifecycle.repeatOnLifecycle
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import org.piramalswasthya.sakhi.R
import org.piramalswasthya.sakhi.adapters.InfantListAdapter
import org.piramalswasthya.sakhi.adapters.NcdReferListAdapter
import org.piramalswasthya.sakhi.contracts.SpeechToTextContract
import org.piramalswasthya.sakhi.database.shared_preferences.PreferenceDao
import org.piramalswasthya.sakhi.databinding.FragmentDisplaySearchRvButtonBinding
import org.piramalswasthya.sakhi.ui.asha_supervisor.SupervisorActivity
import org.piramalswasthya.sakhi.ui.home_activity.HomeActivity
import org.piramalswasthya.sakhi.utils.RoleConstants
import org.piramalswasthya.sakhi.helpers.Languages
import org.piramalswasthya.sakhi.utils.HelperUtil.getLocalizedResources
import org.piramalswasthya.sakhi.ui.home_activity.child_care.infant_list.InfantListFragmentDirections
import org.piramalswasthya.sakhi.ui.home_activity.non_communicable_diseases.ncd_referred.filter.NCDReferTypeFilter
import javax.inject.Inject
import kotlin.getValue

@AndroidEntryPoint
class NcdRefferedList : Fragment() {

    @Inject
    lateinit var prefDao: PreferenceDao
    private var _binding: FragmentDisplaySearchRvButtonBinding? = null

    private val filterBottomSheet: NCDReferTypeFilter by lazy { NCDReferTypeFilter() }


    private val viewModel: NcdRefferedListViewModel by viewModels()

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
        return FragmentDisplaySearchRvButtonBinding.inflate(layoutInflater).also { _binding = it }.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val binding = _binding ?: return

        binding.btnNextPage.visibility = View.GONE
        binding.filterText.visibility = View.VISIBLE

        val benAdapter =
            NcdReferListAdapter(viewModel.userName, NcdReferListAdapter.NcdReferallickListener { benId ,hhId,referReason,referredDate,referralType,isViewMode->
                if (findNavController().currentDestination?.id == R.id.ncdRefferedList) {
                    if (isPresumptiveTbReferral(referReason)) {
                        findNavController().navigate(
                            NcdRefferedListDirections
                                .actionNcdRefferedListToTBSuspectedFragment(benId)
                        )
                    } else {
                        findNavController().navigate(
                            NcdRefferedListDirections
                                .actionNcdRefferedListToNCDReferalFormFragment(
                                    benId = benId,
                                    hhId = hhId,
                                    referReason = referReason.toString(),
                                    referredDate = referredDate,
                                    referralType = referralType,
                                    isViewMode = isViewMode
                                )
                            )
                    }
                }
            }, true, isPresumptiveTbReferral = { item ->
                isPresumptiveTbReferral(item.referalCac.referralReason)
            })
        benAdapter.stateRestorationPolicy = androidx.recyclerview.widget.RecyclerView.Adapter.StateRestorationPolicy.PREVENT_WHEN_EMPTY
        binding.rvAny.adapter = benAdapter



        binding.ivFilter.setOnClickListener {
            if (!filterBottomSheet.isVisible)
                filterBottomSheet.show(childFragmentManager, "ImM")
        }

        binding.tvSelectedFilter.setOnClickListener {
            if (!filterBottomSheet.isVisible)
                filterBottomSheet.show(childFragmentManager, "ImM")
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.selectedFilter.collect { value ->
                    binding.tvSelectedFilter.text = value
                }
            }
        }


        viewLifecycleOwner.lifecycleScope.launch {
            viewModel.benList.collect {
                if (it.isEmpty())
                    binding.flEmpty.visibility = View.VISIBLE
                else
                    binding.flEmpty.visibility = View.GONE
                benAdapter.submitList(it)
            }
        }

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
                    R.drawable.ic__ncd_priority,
                    getString(R.string.hwc_refer_list)
                )
            } else {
                (it as HomeActivity).updateActionBar(
                    R.drawable.ic__ncd_priority,
                    getString(R.string.hwc_refer_list)
                )
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private fun isPresumptiveTbReferral(reason: String?): Boolean {
        return reason.equals("TB Suspected", ignoreCase = true) ||
            Languages.entries.any { language ->
                val resources = getLocalizedResources(requireContext(), language)
                listOf(
                    R.string.tb_suspected_form,
                    R.string.suspected_tb_case,
                    R.string.tb_screening_form
                ).any { reasonId ->
                    reason.equals(resources.getString(reasonId), ignoreCase = true)
                }
            }
    }

}
