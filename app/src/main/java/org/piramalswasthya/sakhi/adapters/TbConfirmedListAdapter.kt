package org.piramalswasthya.sakhi.adapters

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import org.piramalswasthya.sakhi.R
import org.piramalswasthya.sakhi.database.shared_preferences.PreferenceDao
import org.piramalswasthya.sakhi.databinding.RvItemTbConfirmedListBinding
import org.piramalswasthya.sakhi.databinding.RvItemTbSuspectedListBinding
import org.piramalswasthya.sakhi.helpers.getLocalizedAge
import org.piramalswasthya.sakhi.model.BenWithTbSuspectedDomain

class TbConfirmedListAdapter( private val clickListener: ClickListener? = null,
private val pref: PreferenceDao? = null
) :
ListAdapter<BenWithTbSuspectedDomain, TbConfirmedListAdapter.BenViewHolder>
(BenDiffUtilCallBack) {


    private object BenDiffUtilCallBack : DiffUtil.ItemCallback<BenWithTbSuspectedDomain>() {
        override fun areItemsTheSame(
            oldItem: BenWithTbSuspectedDomain,
            newItem: BenWithTbSuspectedDomain
        ) = oldItem.ben.benId == newItem.ben.benId

        override fun areContentsTheSame(
            oldItem: BenWithTbSuspectedDomain,
            newItem: BenWithTbSuspectedDomain
        ) = oldItem == newItem

    }

    class BenViewHolder private constructor(private val binding: RvItemTbConfirmedListBinding) :
        RecyclerView.ViewHolder(binding.root) {
        companion object {
            fun from(parent: ViewGroup): BenViewHolder {
                val layoutInflater = LayoutInflater.from(parent.context)
                val binding = RvItemTbConfirmedListBinding.inflate(layoutInflater, parent, false)
                return BenViewHolder(binding)
            }
        }

        fun bind(
            item: BenWithTbSuspectedDomain,
            clickListener: ClickListener?,
            pref: PreferenceDao?
        ) {

            if (pref?.getLoggedInUser()?.role.equals("asha", true)) {
                binding.btnFormTb.visibility = View.VISIBLE
            } else {
                binding.btnFormTb.visibility = View.INVISIBLE
            }

            binding.benWithTb = item

            binding.nikshayLayout.visibility = View.VISIBLE
            binding.RCHlayout.visibility = View.GONE

            binding.ivSyncState.visibility = if (item.tbConfirmedList == null) View.INVISIBLE else View.VISIBLE

            if (item.ben.spouseName == "Not Available" && item.ben.fatherName == "Not Available") {
                binding.father = true
                binding.husband = false
                binding.spouse = false
            } else {
                if (item.ben.gender == "MALE") {
                    binding.father = true
                    binding.husband = false
                    binding.spouse = false
                } else if (item.ben.gender == "FEMALE") {
                    if (item.ben.ageInt > 15) {
                        binding.father =
                            item.ben.fatherName != "Not Available" && item.ben.spouseName == "Not Available"
                        binding.husband = item.ben.spouseName != "Not Available"
                        binding.spouse = false
                    } else {
                        binding.father = true
                        binding.husband = false
                        binding.spouse = false
                    }
                } else {
                    binding.father =
                        item.ben.fatherName != "Not Available" && item.ben.spouseName == "Not Available"
                    binding.spouse = item.ben.spouseName != "Not Available"
                    binding.husband = false
                }
            }

            if (item.ben.isDeath) {
                binding.contstraintLayoutV.setBackgroundColor(
                    ContextCompat.getColor(binding.root.context, R.color.md_theme_dark_outline)
                )
                if (item.tbConfirmedList.isEmpty()) {
                    binding.btnFormTb.visibility = View.GONE
                } else {
                    binding.btnFormTb.visibility = View.VISIBLE

                }
            } else {
                binding.contstraintLayoutV.setBackgroundColor(
                    ContextCompat.getColor(binding.root.context, R.color.md_theme_light_primary)
                )
            }

            binding.btnFormTb.setBackgroundColor(binding.root.resources.getColor(if (item.tbConfirmedList == null || item.tbConfirmedList.isEmpty()) android.R.color.holo_red_dark else android.R.color.holo_green_dark))
            binding.btnFamilyMembers.setBackgroundColor(binding.root.resources.getColor(R.color.pending_orange))
            // Household ID 0 is shared by all non-household beneficiaries and cannot identify a family.
            binding.btnFamilyMembers.visibility = if (item.ben.hhId == 0L) View.GONE else View.VISIBLE
            binding.clickListener = clickListener
            binding.age.text = getLocalizedAge(binding.root.context, item.ben.dob)
            binding.executePendingBindings()

        }

    }

    override fun onCreateViewHolder(
        parent: ViewGroup,
        viewType: Int
    )= BenViewHolder.from(parent)

    override fun onBindViewHolder(
        holder: BenViewHolder,
        position: Int
    ) {
        holder.bind(getItem(position), clickListener, pref)    }

    /*override fun onCreateViewHolder(
        parent: ViewGroup,
        viewType: Int
    ) =
        BenViewHolder.from(parent)

    override fun onBindViewHolder(holder: BenViewHolder, position: Int) {
        holder.bind(getItem(position), clickListener, pref)
    }*/


    class ClickListener(
        private val clickedFamilyMembers: ((hhId: Long, benId: Long) -> Unit)? = null,
        private val clickedForm: ((hhId: Long, benId: Long) -> Unit)? = null

    ) {
        fun onClickForm(item: BenWithTbSuspectedDomain) =
            clickedForm?.let { it(item.ben.hhId, item.ben.benId) }
        fun onFamilyMembers(item: BenWithTbSuspectedDomain) {
            // Household ID 0 is shared by all non-household beneficiaries and cannot identify a family.
            if (item.ben.hhId != 0L) {
                clickedFamilyMembers?.invoke(item.ben.hhId, item.ben.benId)
            }
        }
    }

}
