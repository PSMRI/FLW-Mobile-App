package org.piramalswasthya.sakhi.adapters

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import org.piramalswasthya.sakhi.BuildConfig
import org.piramalswasthya.sakhi.databinding.RvItemIncentiveBinding
import org.piramalswasthya.sakhi.model.ClaimDocument
import org.piramalswasthya.sakhi.model.IncentiveDomain
import org.piramalswasthya.sakhi.repositories.MeetingParticipantsRepo
import org.piramalswasthya.sakhi.ui.claim_documents.bindClaimDocuments
import org.piramalswasthya.sakhi.ui.claim_documents.claimDateText
import org.piramalswasthya.sakhi.ui.claim_documents.claimDocumentStatus
import org.piramalswasthya.sakhi.ui.claim_documents.formatClaimDate


class IncentiveListAdapter(
    private val fileClickListener: FileClickListener,
    /** FLW-1311: opens a claim's proof documents. Null hides the date, count and View (non-Utprerona). */
    private val onViewDocuments: ((IncentiveDomain, List<ClaimDocument>) -> Unit)? = null
) :
    ListAdapter<IncentiveDomain, IncentiveListAdapter.IncentiveViewHolder>(IncentiveDiffUtilCallBack) {
    private val isMitanin = BuildConfig.FLAVOR.contains("mitanin", ignoreCase = true)

    private var documents: Map<Long, List<ClaimDocument>> = emptyMap()

    /** Proof documents by claim id. A claim that is absent is shown without a document line. */
    fun setDocuments(documents: Map<Long, List<ClaimDocument>>) {
        this.documents = documents
        notifyDataSetChanged()
    }

    private object IncentiveDiffUtilCallBack : DiffUtil.ItemCallback<IncentiveDomain>() {
        override fun areItemsTheSame(
            oldItem: IncentiveDomain, newItem: IncentiveDomain
        ) = oldItem.record.id == newItem.record.id

        override fun areContentsTheSame(
            oldItem: IncentiveDomain, newItem: IncentiveDomain
        ) = oldItem == newItem

    }

    class IncentiveViewHolder private constructor(private val binding: RvItemIncentiveBinding) :
        RecyclerView.ViewHolder(binding.root) {
        companion object {
            fun from(parent: ViewGroup): IncentiveViewHolder {
                val layoutInflater = LayoutInflater.from(parent.context)
                val binding = RvItemIncentiveBinding.inflate(layoutInflater, parent, false)
                return IncentiveViewHolder(binding)
            }
        }

        fun bind(
            item: IncentiveDomain,serialNo : Int, clickListener: FileClickListener,isMitanin: Boolean
        ) {
            binding.item = item
            binding.serialNo = serialNo
            binding.clickListener = clickListener
            binding.isMitanin = isMitanin

            binding.executePendingBindings()

        }

        fun bindDocuments(
            item: IncentiveDomain,
            documents: List<ClaimDocument>?,
            onView: (IncentiveDomain, List<ClaimDocument>) -> Unit
        ) {
            // A meeting claim has no beneficiary, so its date is what identifies it.
            binding.hideBeneficiary = item.record.benId == 0L
            val date = formatClaimDate(item.record.startDate)
            binding.tvClaimDate.isVisible = date.isNotEmpty()
            binding.tvClaimDate.text = claimDateText(
                binding.root.context,
                date,
                MeetingParticipantsRepo.isMeeting(item.activity.name),
                item.participants
            )
            bindClaimDocuments(
                binding.tvDocumentStatus,
                binding.btnViewDocuments,
                claimDocumentStatus(documents, item.record.isEligible)
            ) { onView(item, documents.orEmpty()) }
            binding.executePendingBindings()
        }
    }

    override fun onCreateViewHolder(
        parent: ViewGroup, viewType: Int
    ) = IncentiveViewHolder.from(parent)

    override fun onBindViewHolder(holder: IncentiveViewHolder, position: Int) {
        holder.bind(
            getItem(position),position+1,fileClickListener,isMitanin

        )
        onViewDocuments?.let {
            val item = getItem(position)
            holder.bindDocuments(item, documents[item.record.id], it)
        }
    }

    class FileClickListener(
        private val onUpload: (item: IncentiveDomain) -> Unit,
        private val onView: (item: IncentiveDomain) -> Unit,
        private val onSubmit: (item: IncentiveDomain) -> Unit
    ) {
        fun onUploadClick(item: IncentiveDomain) = onUpload(item)
        fun onViewClick(item: IncentiveDomain) = onView(item)
        fun onSubmitClick(item: IncentiveDomain) = onSubmit(item)
    }

//
//    class BenClickListener(
//        private val clickedBen: (hhId: Long, benId: Long, relToHeadId: Int) -> Unit,
//        private val clickedHousehold: (hhId: Long) -> Unit,
//        private val clickedABHA: (benId: Long, hhId: Long) -> Unit,
//    ) {
//        fun onClickedBen(item: BenBasicDomain) = clickedBen(
//            item.hhId,
//            item.benId,
//            item.relToHeadId - 1
//        )
//
//        fun onClickedHouseHold(item: BenBasicDomain) = clickedHousehold(item.hhId)
//
//        fun onClickABHA(item: BenBasicDomain) = clickedABHA(item.benId, item.hhId)
//    }

}