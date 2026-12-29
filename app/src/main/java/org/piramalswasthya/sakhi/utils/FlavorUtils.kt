package org.piramalswasthya.sakhi.utils

import org.piramalswasthya.sakhi.BuildConfig

/** Utprerona (Assam) builds: saksham, sakshamStag and sakshamUat. */
fun isUtpreronaBuild(flavor: String = BuildConfig.FLAVOR): Boolean =
    flavor.contains("saksham", ignoreCase = true)
