package com.muratkirazkaya.meiro.ui

/**
 * The names of the user's lists (W8 item 6): the pre-filled "Listem #N", and what the new-list and rename sheets say of
 * a name being typed. Names are compared trimmed and without regard to case, as the desktop's list names are.
 */
object ListNaming {
    /** What a name being typed is. */
    enum class Check {
        /** Nothing to save: the button is dim. */
        Empty,
        /** Another list has this name: the hint "Bu adda bir liste var", the button is dim. */
        Duplicate,
        /** A rename to the name the list has: saving does nothing. */
        Unchanged,
        Ok,
    }

    const val DUPLICATE_HINT = "Bu adda bir liste var"

    /** "Listem #N": N is one more than the lists there are, and goes up while a list already has that name. */
    fun defaultName(existing: List<String>): String {
        var n = existing.size + 1
        while (existing.any { same(it, "Listem #$n") }) n++
        return "Listem #$n"
    }

    /** [current] is the name the list being renamed has now (null for a new list). */
    fun check(typed: String, existing: List<String>, current: String? = null): Check {
        val t = typed.trim()
        if (t.isEmpty()) return Check.Empty
        if (current != null && t == current.trim()) return Check.Unchanged
        val others = if (current == null) existing else existing - current
        return if (others.any { same(it, t) }) Check.Duplicate else Check.Ok
    }

    /** The sheet's button works for [Check.Ok], and for [Check.Unchanged] (it only closes). */
    fun enabled(c: Check): Boolean = c == Check.Ok || c == Check.Unchanged

    fun hint(c: Check): String? = if (c == Check.Duplicate) DUPLICATE_HINT else null

    private fun same(a: String, b: String) = a.trim().equals(b.trim(), ignoreCase = true)
}
