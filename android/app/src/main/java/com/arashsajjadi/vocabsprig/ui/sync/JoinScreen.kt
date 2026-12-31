package com.arashsajjadi.vocabsprig.ui.sync

import androidx.compose.runtime.Composable
import com.arashsajjadi.vocabsprig.ui.common.Heading
import com.arashsajjadi.vocabsprig.ui.common.PrimaryButton
import com.arashsajjadi.vocabsprig.ui.common.ScreenColumn
import com.arashsajjadi.vocabsprig.ui.common.Secondary
import com.arashsajjadi.vocabsprig.ui.common.SecondaryButton

/** From Welcome: bring progress from a backup or another device instead of starting over. */
@Composable
fun JoinScreen(onImport: () -> Unit, onNearby: () -> Unit) {
    ScreenColumn {
        Heading("Bring your progress")
        Secondary("Nothing is uploaded anywhere. Files are encrypted and need your recovery key.")
        PrimaryButton("Restore a backup", onImport)
        SecondaryButton("Import progress from another device", onImport)
        SecondaryButton("Connect to a nearby device", onNearby)
    }
}
