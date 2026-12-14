package org.piramalswasthya.sakhi.ui.home_activity.non_communicable_diseases.ncd_referred.list

import android.content.DialogInterface
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import org.piramalswasthya.sakhi.R
import org.piramalswasthya.sakhi.database.room.SyncState
import org.piramalswasthya.sakhi.databinding.BottomSheetNcdFollowUpVisitsBinding
import org.piramalswasthya.sakhi.databinding.RvItemNcdFollowUpVisitBinding
import org.piramalswasthya.sakhi.model.BenWithCbacReferDomain
import org.piramalswasthya.sakhi.model.dynamicEntity.NCDReferalFormResponseJsonEntity
import org.piramalswasthya.sakhi.ui.setSyncState

/**
 * FLW-1281: visits of one NCD referral card (Follow up (n)), oldest first: "Follow-up Visit n",
 * VIEW and the sync icon. VIEW opens that visit read-only; Back brings this sheet back.
 */
@AndroidEntryPoint
class NcdFollowUpVisitsBottomSheet : BottomSheetDialogFragment() {

    private var _binding: BottomSheetNcdFollowUpVisitsBinding? = null
    private val binding get() = _binding!!

    private val viewModel: NcdRefferedListViewModel by viewModels({ requireParentFragment() })

    /** Set while closing the sheet to open a visit, so the sheet is shown again on Back. */
    private var openingVisit = false

    private var currentItem: BenWithCbacReferDomain? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = BottomSheetNcdFollowUpVisitsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val visitAdapter = VisitAdapter { record ->
            openingVisit = true
            val referralId = viewModel.openNcdVisitsReferralId
            dismiss()
            viewModel.openNcdVisitsReferralId = referralId
            currentItem?.let { item -> (parentFragment as? NcdRefferedList)?.openNcdVisit(item, record) }
        }
        binding.rvNcdVisits.adapter = visitAdapter

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.benList.collect { list ->
                    val item = list.firstOrNull { it.referalCac.id == viewModel.openNcdVisitsReferralId }
                    if (item == null) {
                        // the card left the list (closed as Normal) or the filter hides it
                        if (!openingVisit) dismissAllowingStateLoss()
                        return@collect
                    }
                    currentItem = item
                    binding.tvSheetName.text = item.ben.benFullName
                    binding.tvSheetReason.text = item.referalCac.referralReason.orEmpty()
                    visitAdapter.submitList(item.ncdVisits)
                }
            }
        }
    }

    override fun onDismiss(dialog: DialogInterface) {
        super.onDismiss(dialog)
        if (!openingVisit) viewModel.openNcdVisitsReferralId = null
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private class VisitAdapter(
        private val onView: (NCDReferalFormResponseJsonEntity) -> Unit
    ) : ListAdapter<NCDReferalFormResponseJsonEntity, VisitAdapter.Holder>(Diff) {

        private object Diff : DiffUtil.ItemCallback<NCDReferalFormResponseJsonEntity>() {
            override fun areItemsTheSame(
                oldItem: NCDReferalFormResponseJsonEntity,
                newItem: NCDReferalFormResponseJsonEntity
            ) = oldItem.id == newItem.id

            override fun areContentsTheSame(
                oldItem: NCDReferalFormResponseJsonEntity,
                newItem: NCDReferalFormResponseJsonEntity
            ) = oldItem == newItem
        }

        class Holder(val binding: RvItemNcdFollowUpVisitBinding) : RecyclerView.ViewHolder(binding.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Holder(
            RvItemNcdFollowUpVisitBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        )

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val record = getItem(position)
            val context = holder.binding.root.context
            holder.binding.tvVisitName.text = context.getString(R.string.ncd_follow_up_visit_n, position + 1)
            holder.binding.ivSyncState.setSyncState(
                if (record.isSynced) SyncState.SYNCED else SyncState.UNSYNCED
            )
            holder.binding.btnView.setOnClickListener { onView(record) }
        }
    }
}
