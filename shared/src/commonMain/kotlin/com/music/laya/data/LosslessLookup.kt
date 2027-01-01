package com.music.laya.data

import com.music.laya.data.sources.lossless.VerificationRequired
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.io.IOException

/** Only a status code crosses the HTTP client boundary. Never parse a provider message for diagnostics. */
interface SourceHttpFailure {
    val statusCode: Int?
}

/** Ordered by how actionable a result is when several catalogues answer in parallel. */
enum class LosslessStatus {
    SEARCHING,
    NO_MATCH,
    UNPLAYABLE,
    SOURCE_ERROR,
    NETWORK_ERROR,
    RATE_LIMITED,
    VERIFY_AGAIN;

    /** Safe to share even when the request URL, account or media ID contains credentials. */
    val diagnostic: String get() = "lossless=$name"

    /**
     * What to show for a lookup that ended here. [verifyAgain] is whether a source's session is expired now:
     * its source is off from then on and reports nothing itself, and once it is verified again an old
     * [VERIFY_AGAIN] asks for something already done.
     */
    fun visible(searching: Boolean, fulfilled: Boolean, verifyAgain: Boolean): LosslessStatus? = when {
        fulfilled -> null
        searching -> SEARCHING
        verifyAgain -> VERIFY_AGAIN
        else -> takeUnless { it == VERIFY_AGAIN }
    }

    companion object {
        fun from(error: Throwable): LosslessStatus? = when (error) {
            is VerificationRequired -> VERIFY_AGAIN
            is TimeoutCancellationException, is IOException -> NETWORK_ERROR
            is CancellationException -> null
            else -> when ((error as? SourceHttpFailure)?.statusCode) {
                404 -> NO_MATCH
                408, 504 -> NETWORK_ERROR
                429 -> RATE_LIMITED
                else -> SOURCE_ERROR
            }
        }
    }
}

/**
 * One lookup, including any second look. A queue item can have its own read-ahead lookup while
 * another is playing. Keep only the most useful category, never exceptions, URLs or source names.
 */
class LosslessLookup : AbstractCoroutineContextElement(LosslessLookup) {
    companion object Key : CoroutineContext.Key<LosslessLookup>

    private val result = MutableStateFlow<LosslessStatus?>(null)
    val fallback: StateFlow<LosslessStatus?> = result

    fun note(status: LosslessStatus) {
        result.update { old -> if (old == null || status > old) status else old }
    }

    fun failed(error: Throwable) {
        LosslessStatus.from(error)?.let(::note)
    }
}
