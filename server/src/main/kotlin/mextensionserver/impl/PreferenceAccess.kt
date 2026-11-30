package mextensionserver.impl

/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

import android.content.Context
import androidx.preference.Preference
import androidx.preference.PreferenceScreen

/**
 * The few things the dispatch does with a source's preference screen that
 * AndroidX does differently from AndroidCompat's stand-ins: making a screen
 * over a source's own preferences, listing what an extension put on it,
 * reading a preference's value, and saving a new one. This is the desktop's,
 * on AndroidCompat; the Android target has its own on AndroidX (doc/FORK.md,
 * "The Android target"), so [MihonInvoker] is the same on both.
 */
internal object PreferenceAccess {
    fun newScreen(
        context: Context,
        preferencesName: String,
    ): PreferenceScreen =
        PreferenceScreen(context).apply {
            setSharedPreferences(context.getSharedPreferences(preferencesName, 0))
        }

    fun children(screen: PreferenceScreen): List<Preference> = screen.preferences

    fun currentValue(preference: Preference): Any? = preference.currentValue

    fun save(
        preference: Preference,
        value: Any,
    ) = preference.saveNewValue(value)
}
