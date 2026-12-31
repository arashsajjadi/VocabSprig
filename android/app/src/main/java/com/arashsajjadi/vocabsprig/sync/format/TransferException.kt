package com.arashsajjadi.vocabsprig.sync.format

import java.io.IOException

/** Every reason a progress or backup file can be refused. Each has a plain message for the learner. */
sealed class TransferException(message: String, cause: Throwable? = null) : IOException(message, cause) {
    class NotATransferFile : TransferException("This isn't a VocabSprig progress or backup file.")
    class NewerVersion :
        TransferException("This file was made by a newer version of VocabSprig. Update the app, then try again.")
    class MissingKey(val keyId: String) : TransferException("This file needs its recovery key.")
    class WrongKey : TransferException("That recovery key doesn't open this file.")
    class Damaged(cause: Throwable? = null) : TransferException("The file is damaged or incomplete.", cause)
    class TooLarge : TransferException("The file is larger than VocabSprig accepts.")
}
