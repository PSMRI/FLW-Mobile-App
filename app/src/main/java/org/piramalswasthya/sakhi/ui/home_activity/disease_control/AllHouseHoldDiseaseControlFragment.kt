package org.piramalswasthya.sakhi.ui.home_activity.disease_control

import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.util.Log
import androidx.fragment.app.Fragment
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import androidx.fragment.app.viewModels
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import org.piramalswasthya.sakhi.R
import org.piramalswasthya.sakhi.adapters.HouseHoldListAdapter
import org.piramalswasthya.sakhi.configuration.IconDataset
import org.piramalswasthya.sakhi.contracts.SpeechToTextContract
import org.piramalswasthya.sakhi.database.shared_preferences.PreferenceDao
import org.piramalswasthya.sakhi.databinding.FragmentAllHouseHoldDiseaseControlBinding
import org.piramalswasthya.sakhi.ui.home_activity.HomeActivity
import javax.inject.Inject


@AndroidEntryPoint
class AllHouseHoldDiseaseControlFragment : Fragment() {

    private var _binding: FragmentAllHouseHoldDiseaseControlBinding? = null

    private val binding: FragmentAllHouseHoldDiseaseControlBinding
        get() = _binding!!

    @Inject
    lateinit var prefDao: PreferenceDao

    private val viewModel: AllHouseHoldDiseaseControlViewModel by viewModels()

    private val sttContract = registerForActivityResult(SpeechToTextContract()) { value ->
        binding.searchView.setText(value)
        binding.searchView.setSelection(value.length)
        viewModel.filterText(value)
    }

    var isDisease = true

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        _binding = FragmentAllHouseHoldDiseaseControlBinding.inflate(layoutInflater, container, false)
        viewModel.checkDraft()
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val isTbScreeningPage = viewModel.diseaseType == getString(R.string.tb)
        binding.btnNonHouseholdMembers.visibility = if (isTbScreeningPage) View.VISIBLE else View.GONE
        binding.btnNonHouseholdMembers.setOnClickListener {
            if (isTbScreeningPage && findNavController().currentDestination?.id == R.id.allHouseHoldDiseaseControlFragment) {
                findNavController().navigate(
                    AllHouseHoldDiseaseControlFragmentDirections
                        .actionAllHouseHoldDiseaseControlFragmentToTbScreeningListFragment(
                            0L, 6, viewModel.diseaseType
                        )
                )
            }
        }
        val householdAdapter = HouseHoldListAdapter(viewModel.diseaseType,isDisease, prefDao, true,HouseHoldListAdapter.HouseholdClickListener({

        }, {
            if (findNavController().currentDestination?.id == R.id.allHouseHoldDiseaseControlFragment) {
                when (viewModel.diseaseType) {

                    requireContext().getString(R.string.icon_title_maleria) -> {
                        findNavController().navigate(
                            AllHouseHoldDiseaseControlFragmentDirections
                                .actionAllHouseHoldDiseaseControlFragmentToMalariaSuspectedListFragment(
                                    it.hhId, 1, viewModel.diseaseType
                                )
                        )
                    }

                    requireContext().getString(R.string.icon_title_aes) -> {
                        findNavController().navigate(
                            AllHouseHoldDiseaseControlFragmentDirections
                                .actionAllHouseHoldDiseaseControlFragmentToAESSuspectedListFragment(
                                    it.hhId, 3, viewModel.diseaseType
                                )
                        )
                    }

                    requireContext().getString(R.string.icon_title_ka) -> {
                        findNavController().navigate(
                            AllHouseHoldDiseaseControlFragmentDirections
                                .actionAllHouseHoldDiseaseControlFragmentToKalaAzarSuspectedListFragment(
                                    it.hhId, 2, viewModel.diseaseType
                                )
                        )
                    }

                    requireContext().getString(R.string.icon_title_filaria) -> {
                        findNavController().navigate(
                            AllHouseHoldDiseaseControlFragmentDirections
                                .actionAllHouseHoldDiseaseControlFragmentToFilariaSuspectedListFragment(
                                    it.hhId, 4, viewModel.diseaseType
                                )
                        )
                    }

                    requireContext().getString(R.string.icon_title_leprosy) -> {
                        findNavController().navigate(
                            AllHouseHoldDiseaseControlFragmentDirections
                                .actionAllHouseHoldDiseaseControlFragmentToLeprosySuspectedListFragment(
                                    it.hhId, 5, viewModel.diseaseType
                                )
                        )
                    }
                    requireContext().getString(R.string.tb) -> {
                        findNavController().navigate(
                            AllHouseHoldDiseaseControlFragmentDirections
                                .actionAllHouseHoldDiseaseControlFragmentToTbScreeningListFragment(
                                    it.hhId, 6, viewModel.diseaseType
                                )
                        )
                    }
                }
            }

        }, {


        },{
            if (findNavController().currentDestination?.id == R.id.allHouseHoldDiseaseControlFragment) {
                findNavController().navigate(
                    AllHouseHoldDiseaseControlFragmentDirections.actionAllHouseHoldDiseaseControlFragmentToFilariaMDAFormFragment(
                        it.hhId
                    )
                )
            }
        },{

        }
            ))
        binding.rvAny.adapter = householdAdapter

        viewLifecycleOwner.lifecycleScope.launch {
            viewModel.householdList.collect {
                if (it.isEmpty()) binding.flEmpty.visibility = View.VISIBLE
                else binding.flEmpty.visibility = View.GONE
                householdAdapter.submitList(it)
            }
        }

        binding.ibSearch.visibility = View.VISIBLE
        binding.ibSearch.setOnClickListener { sttContract.launch(Unit) }

        val searchTextWatcher = object : TextWatcher {
            override fun beforeTextChanged(p0: CharSequence?, p1: Int, p2: Int, p3: Int) {
                // No action required for this implementation.
                // This method is implemented to satisfy the interface contract.
            }

            override fun onTextChanged(p0: CharSequence?, p1: Int, p2: Int, p3: Int) {
                // No action required for this implementation.
                // This method is implemented to satisfy the interface contract.
            }

            override fun afterTextChanged(p0: Editable?) {
                viewModel.filterText(p0?.toString() ?: "")
            }

        }
        binding.searchView.setOnFocusChangeListener { searchView, b ->
            if (b) (searchView as EditText).addTextChangedListener(searchTextWatcher)
            else (searchView as EditText).removeTextChangedListener(searchTextWatcher)

        }
    }
    override fun onStart() {
        super.onStart()
        val diseaseIcon = when (viewModel.diseaseType) {
            getString(R.string.icon_title_maleria) -> R.drawable.maleria
            getString(R.string.icon_title_aes) -> R.drawable.aes
            getString(R.string.icon_title_ka) -> R.drawable.kala
            getString(R.string.icon_title_filaria) -> R.drawable.filaria
            getString(R.string.icon_title_leprosy) -> R.drawable.leprocy
            getString(R.string.tb) -> R.drawable.tb_icon
            else -> R.drawable.ic__village_level_form
        }
        activity?.let {
            (it as HomeActivity).updateActionBar(
                diseaseIcon,
                viewModel.diseaseType
            )
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
