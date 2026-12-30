package org.piramalswasthya.sakhi.adapters

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import org.piramalswasthya.sakhi.R
import org.piramalswasthya.sakhi.configuration.IconDataset
import org.piramalswasthya.sakhi.database.shared_preferences.PreferenceDao
import org.piramalswasthya.sakhi.databinding.RvItemHouseholdBinding
import org.piramalswasthya.sakhi.helpers.isInternetAvailable
import org.piramalswasthya.sakhi.model.HouseHoldBasicDomain
import org.piramalswasthya.sakhi.ui.getTitle
import org.piramalswasthya.sakhi.ui.getTitleRes
import org.piramalswasthya.sakhi.ui.setBackgroundTintBasedOnNumMembers


class HouseHoldListAdapter(private val diseaseType: String, private var isDisease: Boolean, val pref: PreferenceDao,private val isSoftDeleteEnabled:Boolean = false, private val clickListener: HouseholdClickListener, private val gateNewBenOnInternet: Boolean = false,
    // FLW-1250: show the Migrant In/Out switch on migrant households (ASHA on All Household only)
    private val showMigrantToggle: Boolean = false) :
    ListAdapter<HouseHoldBasicDomain, HouseHoldListAdapter.HouseHoldViewHolder>(
        HouseHoldDiffUtilCallBack
    ) {

    private object HouseHoldDiffUtilCallBack : DiffUtil.ItemCallback<HouseHoldBasicDomain>() {
        override fun areItemsTheSame(
            oldItem: HouseHoldBasicDomain,
            newItem: HouseHoldBasicDomain
        ) = oldItem.hhId == newItem.hhId

        override fun areContentsTheSame(
            oldItem: HouseHoldBasicDomain,
            newItem: HouseHoldBasicDomain
        ) = oldItem == newItem

    }

    class HouseHoldViewHolder private constructor(private val binding: RvItemHouseholdBinding) :
        RecyclerView.ViewHolder(binding.root) {
        companion object {
            fun from(parent: ViewGroup): HouseHoldViewHolder {
                val layoutInflater = LayoutInflater.from(parent.context)
                val binding = RvItemHouseholdBinding.inflate(layoutInflater, parent, false)
                return HouseHoldViewHolder(binding)
            }
        }

        fun bind(
            item: HouseHoldBasicDomain,
            clickListener: HouseholdClickListener,
            isDisease: Boolean,
            pref: PreferenceDao,
            diseaseType: String,
            isSoftDeleteEnabled: Boolean,
            gateNewBenOnInternet: Boolean,
            showMigrantToggle: Boolean = false
        ) {
            binding.household = item
            binding.clickListener = clickListener
            binding.executePendingBindings()


            if (isDisease) {
                binding.button4.visibility = View.GONE
                if (diseaseType == IconDataset.Disease.FILARIA.getTitle(binding.root.context) ) {
                    binding.button4.visibility = View.INVISIBLE
                    binding.btnMda.visibility = View.VISIBLE
                } else {
                    binding.btnMda.visibility = View.GONE
                }
            } else if (!isDisease) {
                binding.button4.visibility = View.VISIBLE
                binding.btnMda.visibility = View.GONE
            } else {
                binding.button4.visibility = View.GONE
                binding.btnMda.visibility = View.GONE
            }


            if (isSoftDeleteEnabled){
                binding.ivSoftDelete.visibility = View.VISIBLE

                if (item.isDeactivate){
                    //binding.ivSoftDelete.setImageResource(R.drawable.ic_group_on)
                    binding.parentCard.setBackgroundColor(ContextCompat.getColor(binding.parentCard.context, R.color.Quartenary))

                    binding.ivSoftDelete.visibility = View.GONE
                    binding.button4.visibility = View.INVISIBLE
                    binding.tvTitleDuplicaterecord.visibility = View.VISIBLE
                    binding.button3.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(binding.root.context, R.color.md_theme_dark_outline))

                } else{
                  //  binding.ivSoftDelete.setImageResource(R.drawable.ic_group_off)
                    binding.parentCard.setBackgroundColor(ContextCompat.getColor(binding.parentCard.context, R.color.md_theme_light_primary))

                    binding.ivSoftDelete.visibility = View.VISIBLE
                    binding.button4.visibility = View.INVISIBLE
                    binding.tvTitleDuplicaterecord.visibility = View.GONE
                    binding.button3.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(binding.root.context, R.color.holo_green_dark))

                }

            } else {
                binding.ivSoftDelete.visibility = View.GONE
            }

            binding.button4.visibility = button4Visibility(isDisease, binding.button4.visibility)

            bindMigrantHousehold(item, clickListener, showMigrantToggle && !isDisease && !item.isDeactivate)

//Requirement change In offline also ben registration in mitanin should happen
//            if (gateNewBenOnInternet) {
//                val ctx = binding.root.context
//                val hasInternet = isInternetAvailable(ctx)
//                binding.button4.isEnabled = hasInternet
//                val tint = if (hasInternet) {
//                    ContextCompat.getColor(ctx, android.R.color.holo_green_dark)
//                } else {
//                    ContextCompat.getColor(ctx, R.color.md_theme_light_ongray)
//                }
//                binding.button4.backgroundTintList = ColorStateList.valueOf(tint)
//            }

            binding.clickListener = clickListener
            binding.executePendingBindings()
        }

        /**
         * FLW-1250: "<registered>/<total> Members Registered", migrant icon, badge and
         * In/Out switch. Add Member is disabled when the household is full or Migrant Out.
         */
        private fun bindMigrantHousehold(
            item: HouseHoldBasicDomain,
            clickListener: HouseholdClickListener,
            showToggle: Boolean
        ) {
            val ctx = binding.root.context
            binding.tvMembersRatio.text = ctx.getString(
                R.string.hh_members_registered,
                item.numMembers,
                maxOf(item.totalFamilyMembers, item.numMembers)
            )

            binding.ivMigrant.visibility = if (item.isMigrant) View.VISIBLE else View.GONE
            binding.tvMigrantBadge.visibility = if (item.isMigrant) View.VISIBLE else View.GONE
            if (item.isMigrant) {
                binding.ivMigrant.setImageResource(
                    if (item.isMigrantOut) R.drawable.ic_home_minus_outline else R.drawable.ic_home_import_outline
                )
                binding.ivMigrant.contentDescription = ctx.getString(
                    if (item.isMigrantOut) R.string.migrant_out else R.string.migrant_in
                )
                binding.tvMigrantBadge.text = if (item.isMigrantOut) {
                    item.migrationStatusDate?.let {
                        ctx.getString(R.string.migrant_out_on_date, migrantDateFormat.format(it))
                    } ?: ctx.getString(R.string.migrant_out)
                } else ctx.getString(R.string.migrant_in)
                binding.tvMigrantBadge.setTextColor(
                    ContextCompat.getColor(
                        ctx,
                        if (item.isMigrantOut) android.R.color.darker_gray else android.R.color.holo_orange_dark
                    )
                )
            }

            // Detach first: a recycled view would otherwise fire the previous item's listener.
            binding.swMigrantIn.setOnCheckedChangeListener(null)
            binding.swMigrantIn.visibility = if (showToggle && item.isMigrant) View.VISIBLE else View.GONE
            binding.swMigrantIn.isChecked = item.isMigrantIn
            binding.swMigrantIn.setOnCheckedChangeListener { button, _ ->
                // Show the saved state until the change is confirmed and saved; the list
                // then re-binds from the database.
                button.setOnCheckedChangeListener(null)
                button.isChecked = item.isMigrantIn
                bindMigrantHousehold(item, clickListener, showToggle)
                clickListener.onToggleMigration(item)
            }

            // Set both ways: data binding skips the numMembers colour when the value is
            // unchanged, so a recycled Migrant Out card would otherwise stay grey.
            if (item.isMigrantOut) {
                binding.parentCard.setCardBackgroundColor(
                    ContextCompat.getColor(ctx, android.R.color.darker_gray)
                )
            } else if (!item.isDeactivate) {
                binding.parentCard.setBackgroundTintBasedOnNumMembers(item.numMembers)
            }

            val canAddMember = item.addMemberBlock == null
            binding.button4.isEnabled = canAddMember
            binding.button4.backgroundTintList = ColorStateList.valueOf(
                ContextCompat.getColor(
                    ctx,
                    if (canAddMember) android.R.color.holo_green_dark else R.color.md_theme_dark_outline
                )
            )
        }

    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): HouseHoldViewHolder {
        return HouseHoldViewHolder.from(parent)
    }

    override fun onBindViewHolder(holder: HouseHoldViewHolder, position: Int) {
        holder.bind(getItem(position), clickListener,isDisease, pref, diseaseType,isSoftDeleteEnabled, gateNewBenOnInternet, showMigrantToggle)
    }


    class HouseholdClickListener(
        val hhDetails: (hh: HouseHoldBasicDomain) -> Unit,
        val showMember: (hh: HouseHoldBasicDomain) -> Unit,
        val newBen: (hh: HouseHoldBasicDomain) -> Unit,
        val addMDA: (hh: HouseHoldBasicDomain) -> Unit,
        val softDeleteHh: (hh: HouseHoldBasicDomain) -> Unit,
        // FLW-1250: Migrant In/Out switch tapped on the card
        val toggleMigration: (hh: HouseHoldBasicDomain) -> Unit = {},
    ) {
        fun onToggleMigration(item: HouseHoldBasicDomain) = toggleMigration(item)
        fun onClickedForHHDetails(item: HouseHoldBasicDomain) = hhDetails(item)
        fun onClickedForMembers(item: HouseHoldBasicDomain) = showMember(item)
        fun onClickedForNewBen(item: HouseHoldBasicDomain) = newBen(item)
        fun onClickedAddMDA(item: HouseHoldBasicDomain) = addMDA(item)
        fun onClickSoftDeleteHh(item: HouseHoldBasicDomain) = softDeleteHh(item)
    }
}

private val migrantDateFormat = java.text.SimpleDateFormat("dd-MM-yyyy", java.util.Locale.ENGLISH)

internal fun button4Visibility(isDisease: Boolean, diseaseModuleVisibility: Int): Int =
    if (isDisease) diseaseModuleVisibility else View.VISIBLE
