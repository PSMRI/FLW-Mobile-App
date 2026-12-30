package org.piramalswasthya.sakhi.adapters

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.view.children
import androidx.fragment.app.FragmentActivity
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import org.piramalswasthya.sakhi.R
import org.piramalswasthya.sakhi.database.shared_preferences.PreferenceDao
import org.piramalswasthya.sakhi.databinding.RvItemBenBinding
import org.piramalswasthya.sakhi.helpers.getDateFromLong
import org.piramalswasthya.sakhi.helpers.getLocalizedAge
import org.piramalswasthya.sakhi.helpers.getPatientTypeByAge
import org.piramalswasthya.sakhi.model.BenBasicDomain
import org.piramalswasthya.sakhi.model.Gender
import org.piramalswasthya.sakhi.utils.RoleConstants
import java.util.Calendar
import java.util.concurrent.TimeUnit


class BenListAdapter(
    private val clickListener: BenClickListener? = null,
    private val showBeneficiaries: Boolean = false,
    private val showRegistrationDate: Boolean = false,
    private val showSyncIcon: Boolean = false,
    private val showAbha: Boolean = false,
    private val showCall: Boolean = false,
    private val role: Int? = 0,
    private val pref: PreferenceDao? = null,
    var context: FragmentActivity,
    private val isSoftDeleteEnabled: Boolean = false,
    private val showActionButtons: Boolean = true,
) :
    ListAdapter<BenBasicDomain, BenListAdapter.BenViewHolder>(BenDiffUtilCallBack) {

    object BenDiffUtilCallBack : DiffUtil.ItemCallback<BenBasicDomain>() {
        override fun areItemsTheSame(
            oldItem: BenBasicDomain, newItem: BenBasicDomain
        ) = oldItem.benId == newItem.benId

        override fun areContentsTheSame(
            oldItem: BenBasicDomain, newItem: BenBasicDomain
        ) = oldItem == newItem

    }

    class BenViewHolder private constructor(private val binding: RvItemBenBinding) :
        RecyclerView.ViewHolder(binding.root) {
        companion object {
            fun from(parent: ViewGroup): BenViewHolder {
                val layoutInflater = LayoutInflater.from(parent.context)
                val binding = RvItemBenBinding.inflate(layoutInflater, parent, false)
                return BenViewHolder(binding)
            }
        }

        fun bind(
            item: BenBasicDomain,
            clickListener: BenClickListener?,
            showAbha: Boolean,
            showSyncIcon: Boolean,
            showRegistrationDate: Boolean,
            showBeneficiaries: Boolean, role: Int?,
            showCall: Boolean,
            isSoftDeleteEnabled: Boolean,
            pref: PreferenceDao?,
            context: FragmentActivity,
            benIdList: List<Long>,
            childCountMap: Map<Long, Int> = emptyMap(),
            showActionButtons: Boolean = true
        ) {

            val isSupervisor =
                pref?.getLoggedInUser()?.role.equals(RoleConstants.ROLE_ASHA_SUPERVISOR, true)
            binding.btnAbha.visibility =
                if (showAbha && item.abhaId.isNullOrEmpty() && !item.isDeath && !isSupervisor) View.VISIBLE else View.GONE
            if (!showSyncIcon) item.syncState = null
            binding.ben = item
            binding.clickListener = clickListener
            binding.showAbha = showAbha
            binding.showRegistrationDate = showRegistrationDate
            binding.hasAbha = !item.abhaId.isNullOrEmpty()
            binding.role = role

            if (showCall) {
                binding.ivCall.visibility = View.VISIBLE
            } else {
                binding.ivCall.visibility = View.GONE
            }
            // FLW-1250: same slot shows Non-household, Migrant In or Migrant Out household
            when {
                item.hhId == 0L -> {
//                    binding.ivNonHousehold.setImageResource(R.drawable.ic_non_household_vector)
                    binding.ivNonHousehold.setImageResource(R.drawable.ic_no_hh)
                    binding.ivNonHousehold.contentDescription = context.getString(R.string.non_households_title)
                    binding.ivNonHousehold.visibility = View.VISIBLE
                }
                item.hhIsMigrant -> {
                    binding.ivNonHousehold.setImageResource(
                        if (item.hhMigrantOut) R.drawable.ic_home_minus_outline else R.drawable.ic_home_import_outline
                    )
                    binding.ivNonHousehold.contentDescription = context.getString(
                        if (item.hhMigrantOut) R.string.migrant_out else R.string.migrant_in
                    )
                    binding.ivNonHousehold.visibility = View.VISIBLE
                }
                else -> binding.ivNonHousehold.visibility = View.GONE
            }

            binding.age.text = getLocalizedAge(context, item.dob)
            val isMatched = benIdList.contains(item.benId)
            binding.isMatched = isMatched

            binding.btnConsent.visibility =
                if (showActionButtons && clickListener?.canOpenConsent() == true && !item.isDeath && !item.isDeactivate) View.VISIBLE else View.GONE
            binding.btnConsent.text = context.getString(
                if (item.hasDpdpConsent) R.string.dpdp_consent_given else R.string.dpdp_consent_pending
            )
            binding.btnConsent.backgroundTintList = ContextCompat.getColorStateList(
                binding.root.context,
                if (item.hasDpdpConsent) android.R.color.holo_green_dark else android.R.color.holo_red_dark
            )
            binding.btnConsent.setOnClickListener { clickListener?.onClickConsent(item) }

            binding.btnAbove30.backgroundTintList = ContextCompat.getColorStateList(
                binding.root.context,
                if (isMatched) android.R.color.holo_orange_dark
                else android.R.color.holo_green_dark
            )
            binding.btnAbove30.text = binding.root.context.getString(R.string.cataract_surgery)

            binding.executePendingBindings()

            var gender = item.gender.toString()

            if (item.hhId == 0L) {
                // Non-household beneficiaries do not have a household head.
                binding.HOF.visibility = View.GONE
                binding.llHof.visibility = View.GONE
            } else if (item.relToHeadId == 19) {
                binding.llHof.visibility = View.GONE
                binding.HOF.visibility = View.VISIBLE
            } else {
                binding.HOF.visibility = View.GONE
                binding.llHof.visibility = View.VISIBLE
                binding.tvHofName.text = item.familyHeadName
            }

            if (item.dob != null) {
                val type = getPatientTypeByAge(getDateFromLong(item.dob))
                when (type) {

                    "new_born_baby" -> {
                        binding.ivHhLogo.setImageResource(R.drawable.ic_icon_baby)
                    }

                    "infant" -> {
                        binding.ivHhLogo.setImageResource(R.drawable.ic_infant)
                    }

                    "child", "adolescence" -> {
                        when (gender) {
                            Gender.MALE.name -> {
                                binding.ivHhLogo.setImageResource(R.drawable.ic_icon_boy_ben)
                            }

                            Gender.FEMALE.name -> {
                                binding.ivHhLogo.setImageResource(R.drawable.ic_girl)
                            }

                            else -> {
                                // Intentionally left blank (no icon change)
                            }
                        }
                    }

                    "adult" -> {
                        when (gender) {
                            Gender.MALE.name -> {
                                if (item.age >= "60"){
                                    binding.ivHhLogo.setImageResource(R.drawable.elderly_man)
                                }else{
                                    binding.ivHhLogo.setImageResource(R.drawable.ic_males)
                                }
                            }

                            Gender.FEMALE.name -> {
                                if (item.age >= "60"){
                                    binding.ivHhLogo.setImageResource(R.drawable.elderly_woman)
                                }else{
                                    binding.ivHhLogo.setImageResource(R.drawable.ic_icon_female_2)
                                }
                            }

                            else -> {
                                binding.ivHhLogo.setImageResource(R.drawable.ic_unisex)
                            }
                        }
                    }
                }

            }

            val effectiveChildCount = childCountMap[item.benId] ?: item.noOfChildren

            when {
                item.gender == "MALE" && !item.isSpouseAdded && item.isMarried -> {
                    binding.btnAddSpouse.visibility = View.VISIBLE
                    binding.btnAddChildren.visibility = View.GONE
                    binding.llAddSpouseBtn.visibility = View.VISIBLE
                    binding.btnAddSpouse.text = context.getString(R.string.add_wife)
                    binding.btnAddSpouse.setOnClickListener {
                        clickListener?.onClickedWifeBen(item)
                    }
                }

                // FEMALE + married + no spouse: show Add Husband only
                item.gender == "FEMALE" && !item.isSpouseAdded && item.isMarried -> {
                    binding.btnAddSpouse.visibility = View.VISIBLE
                    binding.btnAddChildren.visibility = View.GONE
                    binding.llAddSpouseBtn.visibility = View.VISIBLE
                    binding.btnAddSpouse.text = context.getString(R.string.add_husband)
                    binding.btnAddSpouse.setOnClickListener {
                        clickListener?.onClickedHusbandBen(item)
                    }
                }

                // FEMALE + married + spouse added + 0 children + doYouHavechildren: Register Children
                item.gender == "FEMALE" &&
                        item.isMarried &&
                        item.isSpouseAdded &&
                        item.doYouHavechildren &&
                        effectiveChildCount == 0 -> {

                    binding.btnAddChildren.visibility = View.VISIBLE
                    binding.btnAddChildren.text = context.getString(R.string.add_children)
                    binding.btnAddSpouse.visibility = View.GONE
                    binding.llAddSpouseBtn.visibility = View.VISIBLE
                    binding.btnAddChildren.setOnClickListener {
                        clickListener?.onClickChildBen(item)
                    }
                }

                // FEMALE + married + spouse added + >0 children: View Children
                item.gender == "FEMALE" &&
                        item.isMarried &&
                        item.isSpouseAdded &&
                        effectiveChildCount > 0 -> {

                    binding.btnAddChildren.visibility = View.VISIBLE
                    binding.btnAddChildren.text = context.getString(R.string.view_children)
                    binding.btnAddSpouse.visibility = View.GONE
                    binding.llAddSpouseBtn.visibility = View.VISIBLE
                    binding.btnAddChildren.setOnClickListener {
                        clickListener?.onClickChildBen(item)
                    }
                }

                else -> {
                    binding.btnAddSpouse.visibility = View.GONE
                    binding.btnAddChildren.visibility = View.GONE
                    binding.llAddSpouseBtn.visibility = View.GONE
                }
            }

            if (!showActionButtons) {
                binding.btnAbove30.visibility = View.GONE
                binding.btnAddSpouse.visibility = View.GONE
                binding.btnAddChildren.visibility = View.GONE
                binding.llAddSpouseBtn.visibility = View.GONE
            }

            if (showBeneficiaries) {
                if (item.spouseName == "Not Available" && item.fatherName == "Not Available") {
                    binding.father = true
                    binding.husband = false
                    binding.spouse = false
                } else {
                    if (item.gender == "MALE") {
                        binding.father = true
                        binding.husband = false
                        binding.spouse = false
                    } else if (item.gender == "FEMALE") {
                        if (item.ageInt > 15) {
                            binding.father =
                                item.fatherName != "Not Available" && item.spouseName == "Not Available"
                            binding.husband = item.spouseName != "Not Available"
                            binding.spouse = false
                        } else {
                            binding.father = true
                            binding.husband = false
                            binding.spouse = false
                        }
                    } else {
                        binding.father =
                            item.fatherName != "Not Available" && item.spouseName == "Not Available"
                        binding.spouse = item.spouseName != "Not Available"
                        binding.husband = false
                    }
                }
            } else {
                binding.father = false
                binding.husband = false
                binding.spouse = false
            }
            if (item.isDeath) {
                binding.contentLayout.setBackgroundColor(
                    ContextCompat.getColor(
                        binding.contentLayout.context,
                        R.color.md_theme_dark_outline
                    )
                )
                binding.ivCall.visibility = View.GONE
                binding.ivSyncState.visibility = View.GONE
                binding.btnAddSpouse.visibility = View.GONE
                binding.btnAddChildren.visibility = View.GONE
                binding.ivSoftDelete.visibility = View.GONE
            } else {
                binding.contentLayout.setBackgroundColor(
                    ContextCompat.getColor(
                        binding.contentLayout.context,
                        R.color.md_theme_light_primary
                    )
                )
            }

            if (isSoftDeleteEnabled) {
                binding.ivSoftDelete.visibility = View.VISIBLE

                if (item.isDeactivate) {
                    binding.contentLayout.setBackgroundColor(
                        ContextCompat.getColor(
                            binding.contentLayout.context,
                            R.color.Quartenary
                        )
                    )
                    binding.ivSoftDelete.visibility = View.GONE

                    binding.btnAbha.visibility = View.GONE
                    binding.tvTitleDuplicaterecord.visibility = View.VISIBLE
                    binding.ivCall.visibility = View.INVISIBLE
                    binding.ivSyncState.visibility = View.INVISIBLE
                    binding.llBenDetails4.visibility = View.GONE
                    binding.llAddSpouseBtn.visibility = View.GONE


                } else {

                    if (!item.isDeath) {
                        binding.contentLayout.setBackgroundColor(
                            ContextCompat.getColor(
                                binding.contentLayout.context,
                                R.color.md_theme_light_primary
                            )
                        )

                        binding.tvTitleDuplicaterecord.visibility = View.GONE
                        binding.llBenDetails4.visibility = View.VISIBLE
                        binding.ivCall.visibility = View.VISIBLE
                        binding.ivSyncState.visibility = View.VISIBLE

                    } else {
                        binding.ivSoftDelete.visibility = View.GONE

                    }
                }

            } else {
                binding.ivSoftDelete.visibility = View.GONE
            }


            binding.executePendingBindings()
            alignDetailColumns(showRegistrationDate)
            arrangeButtons(isSoftDeleteEnabled && item.isDeactivate)
        }

        private fun alignDetailColumns(showRegistrationDate: Boolean) {
            val hasNameColumn =
                binding.father == true || binding.husband == true || binding.spouse == true
            val showDateInFirstRow = showRegistrationDate && !hasNameColumn
            val dateRow = if (showDateInFirstRow) binding.llBenDetails else binding.llBenDetails2
            if (binding.registrationDate.parent !== dateRow) {
                (binding.registrationDate.parent as ViewGroup).removeView(binding.registrationDate)
                dateRow.addView(binding.registrationDate, 0)
            }
            val firstRow = binding.llBenDetails
            val lastColumn = if (showDateInFirstRow) binding.ageColumn else binding.genderColumn
            if (firstRow.getChildAt(firstRow.childCount - 1) !== lastColumn) {
                firstRow.removeView(lastColumn)
                firstRow.addView(lastColumn)
            }
            binding.lastColumnSpacer.visibility =
                if (showDateInFirstRow) View.INVISIBLE else View.GONE
            binding.registrationDate.visibility = when {
                showRegistrationDate -> View.VISIBLE
                hasNameColumn -> View.INVISIBLE
                else -> View.GONE
            }
        }

        private fun arrangeButtons(isDuplicateRecord: Boolean) {
            val buttons = listOf<View>(
                binding.btnConsent,
                binding.btnAbha,
                binding.btnAbove30,
                binding.btnAddChildren,
                binding.btnAddSpouse
            )
            val visibleButtons = buttons.filter { it.visibility == View.VISIBLE }
            val showChildrenBelowConsent = binding.btnConsent.visibility == View.VISIBLE &&
                    binding.btnAddChildren.visibility == View.VISIBLE
            val secondRowButtons = if (showChildrenBelowConsent) {
                listOf<View>(binding.btnAddChildren) +
                        visibleButtons.filter { it !== binding.btnAddChildren }.drop(2)
            } else {
                visibleButtons.drop(2)
            }
            placeButtons(binding.llBenDetails4, buttons - secondRowButtons.toSet())
            placeButtons(binding.llAddSpouseBtn, secondRowButtons)
            binding.llAddSpouseBtn.visibility =
                if (secondRowButtons.isNotEmpty() && !isDuplicateRecord) View.VISIBLE else View.GONE
        }

        private fun placeButtons(row: ViewGroup, buttons: List<View>) {
            if (row.children.toList() == buttons) return
            buttons.forEach { button ->
                (button.parent as? ViewGroup)?.removeView(button)
                row.addView(button)
            }
        }
    }

    override fun onCreateViewHolder(
        parent: ViewGroup, viewType: Int
    ) = BenViewHolder.from(parent)

    private val benIds = mutableListOf<Long>()

    override fun onBindViewHolder(holder: BenViewHolder, position: Int) {
        holder.bind(
            getItem(position),
            clickListener,
            showAbha,
            showSyncIcon,
            showRegistrationDate,
            showBeneficiaries,
            role,
            showCall,
            isSoftDeleteEnabled,
            pref,
            context,
            benIds,
            showActionButtons = showActionButtons
        )
    }

    fun submitBenIds(list: List<Long>) {
        val oldIds = benIds.toSet()
        benIds.clear()
        benIds.addAll(list)
        val newIds = benIds.toSet()
        val changed = (oldIds - newIds) + (newIds - oldIds)
        if (changed.isNotEmpty()) {
            currentList.forEachIndexed { index, item ->
                if (item.benId in changed) {
                    notifyItemChanged(index)
                }
            }
        }
    }


    class BenClickListener(
        private val clickedBen: (item: BenBasicDomain, hhId: Long, benId: Long, relToHeadId: Int) -> Unit,
        private val clickedWifeBen: (item: BenBasicDomain, hhId: Long, benId: Long, relToHeadId: Int) -> Unit,
        private val clickedHusbandBen: (item: BenBasicDomain, hhId: Long, benId: Long, relToHeadId: Int) -> Unit,
        private val clickedChildben: (item: BenBasicDomain, hhId: Long, benId: Long, relToHeadId: Int) -> Unit,
        private val clickedHousehold: (item: BenBasicDomain, hhId: Long) -> Unit,
        private val clickedABHA: (item: BenBasicDomain, benId: Long, hhId: Long) -> Unit,
        private val clickedAddAllBenBtn: (item: BenBasicDomain, benId: Long, hhId: Long, isViewMode: Boolean, isIFA: Boolean) -> Unit,
        private val callBen: (ben: BenBasicDomain) -> Unit,
        private val softDeleteBen: (ben: BenBasicDomain) -> Unit,
        private val clickedConsent: ((ben: BenBasicDomain) -> Unit)? = null
    ) {
        fun onClickedBen(item: BenBasicDomain) = clickedBen(
            item,
            item.hhId,
            item.benId,
            item.relToHeadId - 1
        )


        fun onClickedWifeBen(item: BenBasicDomain) = clickedWifeBen(
            item,
            item.hhId,
            item.benId,
            item.relToHeadId
        )


        fun onClickedHusbandBen(item: BenBasicDomain) = clickedHusbandBen(
            item,
            item.hhId,
            item.benId,
            item.relToHeadId
        )

        fun onClickChildBen(item: BenBasicDomain) = clickedChildben(
            item,
            item.hhId,
            item.benId,
            item.relToHeadId
        )

        fun onClickedHouseHold(item: BenBasicDomain) = clickedHousehold(item, item.hhId)
        fun onClickABHA(item: BenBasicDomain) = clickedABHA(item, item.benId, item.hhId)
        fun clickedAddAllBenBtn(item: BenBasicDomain, isMatched: Boolean, isIFA: Boolean) =
            clickedAddAllBenBtn(item, item.benId, item.hhId, isMatched, isIFA)

        fun onClickedForCall(item: BenBasicDomain) = callBen(item)
        fun onClickSoftDeleteBen(item: BenBasicDomain) = softDeleteBen(item)
        fun onClickConsent(item: BenBasicDomain) { clickedConsent?.invoke(item) }
        fun canOpenConsent() = clickedConsent != null
    }
}
