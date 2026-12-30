package com.yeonsik.fitness.shared.core.somaaccount

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** One filter in one open dialog. Retain cursors only, never the previous page contents. */
internal class AccountPages {
    internal class Request(val path: List<String>) {
        val after get() = path.lastOrNull()
        val number get() = path.size + 1
    }

    private val current = MutableStateFlow(Request(emptyList()))
    val requests = current.asStateFlow()
    val request get() = current.value

    // A second click from the same rendered page cannot start another request.
    fun next(shown: Request, size: Int?, last: String?) {
        if (shown !== request || size != RECORD_PAGE_SIZE || last == null || last <= shown.after.orEmpty()) return
        current.compareAndSet(shown, Request(shown.path + last))
    }

    fun previous(shown: Request) {
        if (shown.after != null) current.compareAndSet(shown, Request(shown.path.dropLast(1)))
    }

    fun retry(shown: Request) {
        current.compareAndSet(shown, Request(shown.path))
    }
}
