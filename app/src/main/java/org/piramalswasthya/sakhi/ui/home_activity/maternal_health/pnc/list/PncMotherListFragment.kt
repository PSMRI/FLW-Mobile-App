package org.piramalswasthya.sakhi.ui.home_activity.maternal_health.pnc.list

import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.launch
import org.piramalswasthya.sakhi.R
import org.piramalswasthya.sakhi.adapters.PncVisitListAdapter
import org.piramalswasthya.sakhi.contracts.SpeechToTextContract
import org.piramalswasthya.sakhi.databinding.FragmentDisplaySearchRvButtonBinding
import org.piramalswasthya.sakhi.helpers.EcFilterType
import org.piramalswasthya.sakhi.repositories.ConsentRepo
import org.piramalswasthya.sakhi.ui.home_activity.consent.navigateWithTreatmentConsent
import org.piramalswasthya.sakhi.ui.home_activity.HomeActivity
import org.piramalswasthya.sakhi.ui.home_activity.eligible_couple.EcFilterBottomSheetFragment

@AndroidEntryPoint
class PncMotherListFragment : Fragment() {

    @Inject lateinit var consentRepo: ConsentRepo

    val args: PncMotherListFragmentArgs by lazy {
        PncMotherListFragmentArgs.fromBundle(requireArguments())
    }

    private var _binding: FragmentDisplaySearchRvButtonBinding? = null

    private val viewModel: PncMotherListViewModel by viewModels()

    private val bottomSheet: PncBottomSheetFragment by lazy { PncBottomSheetFragment() }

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
        val binding = FragmentDisplaySearchRvButtonBinding.inflate(layoutInflater)
        _binding = binding
        return binding.root
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val binding = _binding ?: return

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
        val benAdapter = PncVisitListAdapter(
            PncVisitListAdapter.PncVisitClickListener(
                showVisits = {
                    viewModel.updateBottomSheetData(it)
                    if (!bottomSheet.isVisible)
                        bottomSheet.show(childFragmentManager, "PNC")
                },
                addVisit = { benId, hhId, visitNumber ->
                    if (findNavController().currentDestination?.id == R.id.pncMotherListFragment) {
                        navigateWithTreatmentConsent(
                            consentRepo,
                            benId,
                            PncMotherListFragmentDirections.actionPncMotherListFragmentToPncFormFragment(
                                benId,
                                hhId.toString(),
                                visitNumber
                            ),
                        )
                    }
                })
        )
        benAdapter.stateRestorationPolicy = androidx.recyclerview.widget.RecyclerView.Adapter.StateRestorationPolicy.PREVENT_WHEN_EMPTY
        binding.rvAny.adapter = benAdapter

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
            (it as HomeActivity).updateActionBar(
                R.drawable.ic_pnc__mother,
                getString(R.string.icon_title_pncmc)
            )
        }
    }

}
