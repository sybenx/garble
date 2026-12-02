package org.stypox.dicio.gar.web

/**
 * A "do this on a website" step: Garble opens [startUrl] in a WebView of its own (off screen,
 * or shown to the user when the site needs them), watches the page and its requests, and stops
 * once [isDone]. The WebView keeps its cookies, so a site stays signed in between runs.
 *
 * A recipe is one site's knowledge (Paylocity is the first); [WebStepRunner] is the generic part.
 * Callbacks may come from any thread.
 */
interface WebRecipe {
    /** Where the step starts. */
    val startUrl: String

    /** Called for every request the page makes, with its headers (to learn tokens and ids). */
    fun onRequest(url: String, headers: Map<String, String>) {}

    /**
     * JavaScript to run once a page finished loading, or null. [interactive] is true when the
     * user can see the page. The script may call `GarWeb.post(key, value)` to hand data back to
     * [onMessage].
     */
    fun scriptFor(url: String, interactive: Boolean): String? = null

    /** A value the page's script posted with `GarWeb.post`. */
    fun onMessage(key: String, value: String) {}

    /** True when the site wants the user (a sign-in, a security question): show the page. */
    fun needsUser(): Boolean = false

    /** Called before each run, to forget what the last run learned about the page. */
    fun reset() {}

    /** True once the step reached its goal; the runner then closes the page. */
    fun isDone(): Boolean

}
