package mextensionserver.impl

/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

import android.content.Context
import androidx.preference.CheckBoxPreference
import androidx.preference.EditTextPreference
import androidx.preference.ListPreference
import androidx.preference.MultiSelectListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceManager
import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import androidx.preference.TwoStatePreference

/**
 * The Android target's, on AndroidX, as Mihon makes a source's screen: a
 * [PreferenceManager] over the source's own preferences file makes it, and
 * each preference reads and saves its value through that file.
 */
internal object PreferenceAccess {
    fun newScreen(
        context: Context,
        preferencesName: String,
    ): PreferenceScreen {
        val manager = PreferenceManager(context)
        manager.sharedPreferencesName = preferencesName
        return manager.createPreferenceScreen(context)
    }

    fun children(screen: PreferenceScreen): List<Preference> = (0 until screen.preferenceCount).map(screen::getPreference)

    fun currentValue(preference: Preference): Any? =
        when (preference) {
            is TwoStatePreference -> preference.isChecked
            is EditTextPreference -> preference.text
            is ListPreference -> preference.value
            is MultiSelectListPreference -> preference.values
            else -> null
        }

    @Suppress("UNCHECKED_CAST")
    fun save(
        preference: Preference,
        value: Any,
    ) {
        when (preference) {
            is CheckBoxPreference -> preference.isChecked = value as Boolean
            is SwitchPreferenceCompat -> preference.isChecked = value as Boolean
            is EditTextPreference -> preference.text = value.toString()
            is ListPreference -> preference.value = value.toString()
            is MultiSelectListPreference -> preference.values = (value as Collection<*>).map { it.toString() }.toSet()
        }
    }
}
