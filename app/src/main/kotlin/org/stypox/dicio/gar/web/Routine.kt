package org.stypox.dicio.gar.web

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Something Garble does on a website, saved under the phrase that runs it. Learned ones come from
 * [WebLearner] (Aaron does the task once while Garble watches); preloaded ones are written by hand
 * in the same format (assets/routines). Repairs ("show me") are saved back into the steps.
 */
@Serializable
data class Routine(
    /** What the user says to run it. */
    val phrase: String,
    /** Asked (yes/no) before running, or null to just run. */
    val confirm: String? = null,
    /** Text of the part of the page the picture at the end should show (scrolled into view). */
    val show: String? = null,
    val steps: List<Step>,
)

/** One step. [action] is open, click, fill, submit, read, or native (a step written in Kotlin). */
@Serializable
data class Step(
    @SerialName("do") val action: String,
    /** open: where to go. */
    val url: String? = null,
    /** click, fill, submit, read: the element, by what it is (never by screen position). */
    val target: Target? = null,
    /** fill: the text to enter; click on a checkbox: whether it ends up checked. */
    val value: String? = null,
    /** fill: the key of a value kept in [WebSecrets] (passwords) instead of [value]. */
    val secret: String? = null,
    /**
     * Only runs when the page it was recorded on shows up (sign-in steps: skipped while the site
     * remembers the user).
     */
    val optional: Boolean = false,
    /** Host and path of the page the step was recorded on. */
    val page: String? = null,
    /** native: which [NativeStep] runs, and its arguments. */
    val name: String? = null,
    val args: Map<String, String> = emptyMap(),
)

/**
 * How to find an element again: the page script tries test ids, ids, names, labels, text and,
 * last, a CSS path, keeping the first visible match.
 */
@Serializable
data class Target(
    val tag: String = "",
    val role: String = "",
    val text: String = "",
    val label: String = "",
    val name: String = "",
    val id: String = "",
    val testId: String = "",
    val type: String = "",
    val href: String = "",
    val css: String = "",
) {
    /** A few words for "show me how to ..." */
    fun describe(): String = listOf(label, text, name, id, testId).firstOrNull { it.isNotBlank() }
        ?.let { "\"$it\"" } ?: tag.ifBlank { "the next part" }
}
