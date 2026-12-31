package com.arashsajjadi.vocabsprig.ui.session

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.arashsajjadi.vocabsprig.session.ItemView
import com.arashsajjadi.vocabsprig.ui.common.PrimaryButton
import com.arashsajjadi.vocabsprig.ui.common.ScreenColumn
import com.arashsajjadi.vocabsprig.ui.common.Secondary
import com.arashsajjadi.vocabsprig.ui.common.SecondaryButton
import com.arashsajjadi.vocabsprig.ui.common.SenseBody
import com.arashsajjadi.vocabsprig.ui.common.SenseHeader

@Composable
fun StudyCard(item: ItemView.Study, canSpeak: Boolean, model: SessionViewModel, modifier: Modifier) {
    ScreenColumn(modifier) {
        Secondary(item.reason.label())
        SenseHeader(item.detail.sense)
        SenseBody(item.detail, onSpeak = if (canSpeak) { text -> model.speak(text) } else null)
        PrimaryButton("Continue", onClick = { model.studied() })
        SecondaryButton("I already know this", onClick = { model.claimKnown() })
        Secondary("A blind check in a later session confirms it, because you have now seen the meaning.")
    }
}
