package com.exteragram.messenger.utils.ui

import android.os.Build
import androidx.annotation.ColorInt
import tw.nekomimi.nekogram.helpers.MonetHelper

object MonetUtils {

    @JvmStatic
    fun isSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    @JvmStatic
    @ColorInt
    fun getSecondaryContainerColor(isDark: Boolean): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return 0
        // Resolve through the same custom seed and OEM role checks as .attheme.
        return MonetHelper.getUiAccentColorOrNull(if (isDark) "secondary_container_dark" else "secondary_container_light")
            ?: if (isDark) 0xff4a4458.toInt() else 0xffe8def8.toInt()
    }

    @JvmStatic
    @ColorInt
    fun getOnSecondaryContainerColor(isDark: Boolean): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return 0
        return MonetHelper.getUiAccentColorOrNull(if (isDark) "on_secondary_container_dark" else "on_secondary_container_light")
            ?: if (isDark) 0xffe8def8.toInt() else 0xff1d192b.toInt()
    }
}
