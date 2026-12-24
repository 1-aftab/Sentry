package com.aesterisks.sentry.check

/** Hides what was written but keeps its shape, so the format of a title can still be understood. */
object Redact {
    /** "Rahul Sharma: hey 42" becomes "Xxxxx Xxxxxx: xxx 99". */
    fun shape(text: String): String = text.map { c ->
        when {
            c.isDigit() -> '9'
            c.isUpperCase() -> 'X'
            c.isLetter() -> 'x'
            else -> c
        }
    }.joinToString("")
}
