    package org.piramalswasthya.sakhi.adapters

    import android.view.LayoutInflater
    import android.view.View
    import android.view.ViewGroup
    import androidx.core.content.ContextCompat
    import androidx.recyclerview.widget.DiffUtil
    import androidx.recyclerview.widget.ListAdapter
    import androidx.recyclerview.widget.RecyclerView
import org.piramalswasthya.sakhi.databinding.RvItemNcdReferBinding
import org.piramalswasthya.sakhi.R
    import org.piramalswasthya.sakhi.helpers.getLocalizedAge
    import org.piramalswasthya.sakhi.model.BenBasicDomain
    import org.piramalswasthya.sakhi.model.BenWithCbacReferDomain
    import org.piramalswasthya.sakhi.ui.home_activity.disease_control.general_checkup.form.GeneralCheckupFormViewModel
    import org.piramalswasthya.sakhi.model.ReferalCache

internal fun ncdReferralFollowUpButtonText(
    isFirstVisit: Boolean,
    isPresumptiveTbReferral: Boolean,
    isGcReferral: Boolean
): Int = when {
    isFirstVisit -> R.string.start_follow_up
    isPresumptiveTbReferral || isGcReferral -> R.string.add_follow_up
    else -> R.string.view_follow_up
}

internal fun ncdReferralFollowUpIsViewMode(
    hasFollowUp: Boolean,
    isPresumptiveTbReferral: Boolean,
    isGcReferral: Boolean
): Boolean = hasFollowUp && !isPresumptiveTbReferral && !isGcReferral

    /**
     * [followUpVisible] overrides the follow-up button per row (used for General Check-up rows in the
     * HWC Referrals list); by default every row uses [visible].
     */
    class NcdReferListAdapter(
        var userName: String,
        private val listener: NcdReferallickListener,
        private val visible: Boolean,
        private val followUpVisible: (BenWithCbacReferDomain) -> Boolean = { visible },
        private val isPresumptiveTbReferral: (BenWithCbacReferDomain) -> Boolean = { false },
        // FLW-1281: false for the ASHA supervisor (view only)
        private val canAddNcdFollowUp: Boolean = true,
    ) : ListAdapter<BenWithCbacReferDomain, NcdReferListAdapter.BenCbacViewHolder>(
        BenDiffUtilCallBack
    ) {

        private object BenDiffUtilCallBack : DiffUtil.ItemCallback<BenWithCbacReferDomain>() {
//            override fun areItemsTheSame(
//                oldItem: BenWithCbacReferDomain, newItem: BenWithCbacReferDomain
//            ) = oldItem.ben.benId == newItem.ben.benId
            // FLW-1281: one beneficiary can have several referral cards (NCD, COPD, Cancer)
            override fun areItemsTheSame(
                oldItem: BenWithCbacReferDomain, newItem: BenWithCbacReferDomain
            ) = oldItem.referalCac.id == newItem.referalCac.id

            override fun areContentsTheSame(
                oldItem: BenWithCbacReferDomain, newItem: BenWithCbacReferDomain
            ) = oldItem == newItem

        }

        class BenCbacViewHolder private constructor(private val binding: RvItemNcdReferBinding) :
            RecyclerView.ViewHolder(binding.root) {
            companion object {
                fun from(parent: ViewGroup): BenCbacViewHolder {
                    val layoutInflater = LayoutInflater.from(parent.context)
                    val binding = RvItemNcdReferBinding.inflate(layoutInflater, parent, false)
                    return BenCbacViewHolder(binding)
                }
            }

            fun bind(
                item: BenWithCbacReferDomain,
                userName: String,
                listener: NcdReferallickListener,
                visible: Boolean,
                isPresumptiveTbReferral: Boolean,
                canAddNcdFollowUp: Boolean = true
            ) {
                binding.benWithCbac = item
                binding.referredFrom.text = userName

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

                // Keep referral classification available to both the button label and click handler.
                val isGcReferral = item.referalCac.type == GeneralCheckupFormViewModel.REFERRAL_TYPE ||
                        item.referalCac.referralReason?.startsWith(GeneralCheckupFormViewModel.REASON_PREFIX) == true

                if (item.ben.isDeath) {
                    binding.contstraintLayoutV.setBackgroundColor(
                        ContextCompat.getColor(binding.root.context, R.color.md_theme_dark_outline)
                    )
                        binding.btnFollowUp.visibility = View.INVISIBLE

                } else {
                    binding.contstraintLayoutV.setBackgroundColor(
                        ContextCompat.getColor(binding.root.context, R.color.md_theme_light_primary)
                    )
                    binding.btnFollowUp.visibility = if (visible) View.VISIBLE else View.GONE
//                    binding.btnFollowUp.setBackgroundColor(binding.root.resources.getColor(if (item.tbrefferalFollowUp == null || item.tbrefferalFollowUp.isEmpty()) android.R.color.holo_red_dark else android.R.color.holo_green_dark))

                    val isFollowUpPending = when {
                        isGcReferral -> item.gcReferralFollowUp.isEmpty()
                        isPresumptiveTbReferral -> item.tbSuspectedCases.isEmpty()
                        else -> item.ncdFollowUpForms.isEmpty()
                    }

                    binding.btnFollowUp.apply {
                        text = context.getString(
                            ncdReferralFollowUpButtonText(
                                isFirstVisit = isFollowUpPending,
                                isPresumptiveTbReferral = isPresumptiveTbReferral,
                                isGcReferral = isGcReferral
                            )
                        )
                        setBackgroundColor(
                            ContextCompat.getColor(
                                context,
                                if (isFollowUpPending) android.R.color.holo_red_dark else android.R.color.holo_green_dark
                            )
                        )
                    }

                }

                binding.executePendingBindings()
                binding.btnFollowUp.setOnClickListener {
                    val hasFollowUp = when {
                        isGcReferral -> item.gcReferralFollowUp.isNotEmpty()
                        isPresumptiveTbReferral -> item.tbSuspectedCases.isNotEmpty()
                        else -> item.ncdFollowUpForms.isNotEmpty()
                    }
                    listener.onClickedFollowUp(
                        item.ben,
                        item.referalCac,
                        ncdReferralFollowUpIsViewMode(
                            hasFollowUp = hasFollowUp,
                            isPresumptiveTbReferral = isPresumptiveTbReferral,
                            isGcReferral = isGcReferral
                        )
                    )
                }
                binding.age.text = getLocalizedAge(binding.root.context, item.ben.dob)

                // FLW-1281: NCD card - Start Follow-up, then Add Follow Visit + Follow up (n)
                if (item.isNcdReferral && !isGcReferral && !isPresumptiveTbReferral) {
                    bindNcdFollowUp(item, listener, visible, canAddNcdFollowUp)
                } else {
                    binding.btnAddFollowVisit.visibility = View.GONE
                    binding.tvNcdLastFollowUp.visibility = View.GONE
                }
            }

            private fun bindNcdFollowUp(
                item: BenWithCbacReferDomain,
                listener: NcdReferallickListener,
                visible: Boolean,
                canAddNcdFollowUp: Boolean
            ) {
                val context = binding.root.context
                val visits = item.ncdVisits
                val started = visits.isNotEmpty()
                val canAdd = visible && canAddNcdFollowUp && !item.ben.isDeath

                binding.btnAddFollowVisit.visibility = if (started && canAdd) View.VISIBLE else View.GONE
                binding.btnAddFollowVisit.setOnClickListener {
                    listener.onClickedFollowUp(item.ben, item.referalCac, false)
                }

                binding.tvNcdLastFollowUp.visibility = if (started) View.VISIBLE else View.GONE
                if (started) {
                    val last = visits.last()
                    val date = displayDate(last.followUpDate) ?: displayDate(last.treatmentStartDate)
                    binding.tvNcdLastFollowUp.text = if (date != null) {
                        context.getString(R.string.ncd_last_follow_up, visits.size, date)
                    } else {
                        context.getString(R.string.visit_format, visits.size)
                    }
                }

                binding.btnFollowUp.apply {
                    if (started) {
                        // past visits stay viewable, also for a dead beneficiary
                        visibility = if (visible) View.VISIBLE else View.GONE
                        text = context.getString(R.string.ncd_follow_up_count, visits.size)
                        setBackgroundColor(ContextCompat.getColor(context, android.R.color.holo_green_dark))
                        setOnClickListener { listener.openNcdVisits(item) }
                    } else {
                        visibility = if (canAdd) View.VISIBLE else View.GONE
                        text = context.getString(R.string.start_follow_up)
                        setBackgroundColor(ContextCompat.getColor(context, android.R.color.holo_red_dark))
                        setOnClickListener { listener.onClickedFollowUp(item.ben, item.referalCac, false) }
                    }
                }
            }

            /** yyyy-MM-dd (stored) as dd-MM-yyyy. */
            private fun displayDate(value: String?): String? {
                if (value.isNullOrBlank()) return null
                return runCatching {
                    val parsed = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ENGLISH)
                        .apply { isLenient = false }.parse(value.take(10))
                    java.text.SimpleDateFormat("dd-MM-yyyy", java.util.Locale.ENGLISH).format(parsed!!)
                }.getOrNull()
            }
        }

        override fun onCreateViewHolder(
            parent: ViewGroup, viewType: Int
        ): BenCbacViewHolder = BenCbacViewHolder.from(parent)

            override fun onBindViewHolder(holder: BenCbacViewHolder, position: Int) {
            val item = getItem(position)
            holder.bind(
                item,
                userName,
                listener,
                followUpVisible(item),
                isPresumptiveTbReferral(item),
                canAddNcdFollowUp
            )
        }



        class NcdReferallickListener(
            // FLW-1281: Follow up (n) on an NCD card opens its visits sheet (first, so existing
            // `NcdReferallickListener { ... }` callers keep passing goToFollowUp as the trailing lambda)
            val openNcdVisits: (BenWithCbacReferDomain) -> Unit = {},
            val goToFollowUp: (benId: Long, hhId: Long, referReason: String?, referredDate: Long, referralType: String?, isViewMode: Boolean) -> Unit
        ) {
            // Preserve the two-argument entry point used by the row's data-binding expression.
            fun onClickedFollowUp(item: BenBasicDomain, referalCac: ReferalCache) =
                onClickedFollowUp(item, referalCac, isViewMode = false)

            fun onClickedFollowUp(item: BenBasicDomain, referalCac: ReferalCache, isViewMode: Boolean) = goToFollowUp(
                item.benId, item.hhId, referalCac.referralReason, referalCac.revisitDate, referalCac.type, isViewMode
            )
        }




    }
