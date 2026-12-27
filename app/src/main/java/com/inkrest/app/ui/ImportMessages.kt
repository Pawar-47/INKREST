package com.inkrest.app.ui

import androidx.annotation.StringRes
import com.inkrest.app.R
import com.inkrest.app.data.ImportFailure

@StringRes
fun importFailureMessage(failure: ImportFailure): Int = when (failure) {
    ImportFailure.UNSUPPORTED_FORMAT -> R.string.import_failed_unsupported
    ImportFailure.CORRUPT_IMAGE -> R.string.import_failed_corrupt
    ImportFailure.UNKNOWN -> R.string.import_failed_unknown
}
