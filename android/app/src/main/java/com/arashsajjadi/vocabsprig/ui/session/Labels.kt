package com.arashsajjadi.vocabsprig.ui.session

import com.arashsajjadi.vocabsprig.learning.Reason

/** Short label shown above an item. */
fun Reason.label(): String = when (this) {
    Reason.DUE_REVIEW -> "Review"
    Reason.OVERDUE -> "Overdue review"
    Reason.REVALIDATE_LAPSE -> "You missed this recently"
    Reason.DELAYED_CHECK -> "A week later"
    Reason.CHECK_WHAT_YOU_KNOW -> "Can you recall it?"
    Reason.CHECK_YOUR_CLAIM -> "Checking a word you said you know"
    Reason.NEW_TO_YOU -> "New for you"
    Reason.PRACTISE_NEW_WORD -> "Practising a new word"
    Reason.READ_IN_CONTEXT -> "In a notice"
    Reason.LISTEN_IN_CONTEXT -> "By ear"
    Reason.USE_IT -> "Use it"
    Reason.PRODUCE -> "Your turn"
    Reason.VERIFY -> "Without help"
    Reason.PLACEMENT -> "Starting point"
    Reason.PRACTISE_DIFFICULT -> "A word to strengthen"
    Reason.PRACTISE_SKILL -> "Skill practice"
    Reason.PRACTISE_CHOSEN -> "Extra practice"
    Reason.PRACTISE_TASK -> "Exam practice"
    Reason.RELEARN -> "Once more"
    Reason.WEEKLY_CHECK -> "Weekly check"
}

/** Answer to "Why this item?". */
fun Reason.explain(): String = when (this) {
    Reason.DUE_REVIEW -> "Your memory of this word is due to be refreshed today. Recalling it now keeps it longer."
    Reason.OVERDUE -> "This review was due before today, so it comes first."
    Reason.REVALIDATE_LAPSE -> "You missed this word recently. A success on a later day restores it."
    Reason.DELAYED_CHECK -> "At least a week has passed since you learned it. A fresh sentence shows whether it has stayed."
    Reason.CHECK_WHAT_YOU_KNOW -> "You picked this word out before. Recalling it shows whether you can use it; if not, it is taught."
    Reason.CHECK_YOUR_CLAIM -> "You said you already know this, so you are asked to recall it before it is left out."
    Reason.NEW_TO_YOU -> "A new word for you. Read it, hear it, then practise it."
    Reason.PRACTISE_NEW_WORD -> "Mixing new words makes you choose between them, which strengthens each one."
    Reason.READ_IN_CONTEXT -> "Meeting new words in a real kind of text shows how they behave."
    Reason.LISTEN_IN_CONTEXT -> "Hearing the words in connected speech builds listening recognition."
    Reason.USE_IT -> "Putting the word to use builds the patterns around it."
    Reason.PRODUCE -> "Using new words in your own message is the real goal. This is practice and is not marked."
    Reason.VERIFY -> "Recalling it without help shows it is starting to stick."
    Reason.PLACEMENT -> "This check only decides where new words start. It is not a test score."
    Reason.PRACTISE_DIFFICULT -> "You have missed this word more than once. Extra practice does not change its review date."
    Reason.PRACTISE_SKILL -> "Practice of one skill with a word you have learned. It does not count towards progress."
    Reason.PRACTISE_CHOSEN -> "You chose this word. Extra practice does not change its review date."
    Reason.PRACTISE_TASK ->
        "Practice for a task of your exam, written for VocabSprig. It is not an official test item and does not " +
            "count towards progress."
    Reason.RELEARN -> "You missed this earlier. Recalling it once now helps it stick; its review date is unchanged."
    Reason.WEEKLY_CHECK -> "A word picked at random from those you knew or have retained, in a sentence you have not seen."
}
