// SPDX-License-Identifier: GPL-3.0-only
// BoltBoard: settings entry for the user's own KLIPY API key. The key itself is never displayed after saving.
package helium314.keyboard.settings.preferences

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.edit
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.settings.Setting
import helium314.keyboard.settings.dialogs.TextInputDialog

@Composable
fun KlipyKeyPreference(setting: Setting) {
    var showDialog by rememberSaveable { mutableStateOf(false) }
    val prefs = LocalContext.current.prefs()
    var hasKey by rememberSaveable { mutableStateOf(!prefs.getString(setting.key, "").isNullOrBlank()) }
    Preference(
        name = setting.title,
        onClick = { showDialog = true },
        description = stringResource(if (hasKey) R.string.boltboard_klipy_key_set else R.string.boltboard_klipy_key_not_set)
    )
    if (showDialog) {
        TextInputDialog(
            onDismissRequest = { showDialog = false },
            onConfirmed = {
                prefs.edit { putString(setting.key, it.trim()) }
                hasKey = it.isNotBlank()
            },
            initialText = "", // never show the saved key
            title = { Text(setting.title) },
            description = { Text(stringResource(R.string.boltboard_klipy_key_info)) },
            checkTextValid = { it.trim().matches(Regex("[A-Za-z0-9_-]+")) },
            onNeutral = { prefs.edit { remove(setting.key) }; hasKey = false; showDialog = false },
            neutralButtonText = stringResource(R.string.delete)
        )
    }
}
