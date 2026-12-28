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
import org.piramalswasthya.sakhi.databinding.RvItemTbSuspectedListBinding
import org.piramalswasthya.sakhi.helpers.getLocalizedAge
import org.piramalswasthya.sakhi.model.BenWithTbSuspectedDomain
import org.piramalswasthya.sakhi.utils.RoleConstants

internal data class TbSuspectedFollowUpButtonStyle(
    val textResId: Int,
    val backgroundColorResId: Int
)

internal fun tbSuspectedFollowUpButtonStyle(hasExistingRecord: Boolean) =
    if (hasExistingRecord) {
        TbSuspectedFollowUpButtonStyle(R.string.add_follow_up, android.R.color.holo_green_dark)
    } else {
        TbSuspectedFollowUpButtonStyle(R.string.start_follow_up, android.R.color.holo_red_dark)
    }

class TbSuspectedListAdapter(
    private val clickListener: ClickListener? = null,
    private val pref: PreferenceDao? = null
) :
    ListAdapter<BenWithTbSuspectedDomain, TbSuspectedListAdapter.BenViewHolder>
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

    class BenViewHolder private constructor(private val binding: RvItemTbSuspectedListBinding) :
        RecyclerView.ViewHolder(binding.root) {
        companion object {
            fun from(parent: ViewGroup): BenViewHolder {
                val layoutInflater = LayoutInflater.from(parent.context)
                val binding = RvItemTbSuspectedListBinding.inflate(layoutInflater, parent, false)
                return BenViewHolder(binding)
            }
        }

        fun bind(
            item: BenWithTbSuspectedDomain,
            clickListener: ClickListener?,
            pref: PreferenceDao?
        ) {

            if (pref?.getLoggedInUser()?.role.equals(RoleConstants.ROLE_ASHA_SUPERVISOR, true)) {
                binding.btnFormTb.visibility = View.INVISIBLE
            } else {
                binding.btnFormTb.visibility = View.VISIBLE
            }


            binding.benWithTb = item
            binding.nikshayLayout.visibility = View.VISIBLE
            binding.RCHlayout.visibility = View.GONE

            binding.ivSyncState.visibility = if (item.tbSuspected == null) View.INVISIBLE else View.VISIBLE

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
                if (item.tbSuspected ==  null) {
                    binding.btnFormTb.visibility = View.GONE
                } else {
                    binding.btnFormTb.visibility = View.VISIBLE

                }

            } else {
                binding.contstraintLayoutV.setBackgroundColor(
                    ContextCompat.getColor(binding.root.context, R.color.md_theme_light_primary)
                )
            }

            val followUpButtonStyle = tbSuspectedFollowUpButtonStyle(item.tbSuspected != null)
            binding.btnFormTb.text = binding.root.context.getString(followUpButtonStyle.textResId)
            binding.btnFormTb.setBackgroundColor(
                ContextCompat.getColor(
                    binding.root.context,
                    followUpButtonStyle.backgroundColorResId
                )
            )
            binding.clickListener = clickListener
            binding.age.text = getLocalizedAge(binding.root.context, item.ben.dob)
            binding.executePendingBindings()

        }

    }

    override fun onCreateViewHolder(
        parent: ViewGroup,
        viewType: Int
    ) =
        BenViewHolder.from(parent)

    override fun onBindViewHolder(holder: BenViewHolder, position: Int) {
        holder.bind(getItem(position), clickListener, pref)
    }


    class ClickListener(
        private val clickedForm: ((hhId: Long, benId: Long) -> Unit)? = null

    ) {
        fun onClickForm(item: BenWithTbSuspectedDomain) =
            clickedForm?.let { it(item.ben.hhId, item.ben.benId) }
    }

}
