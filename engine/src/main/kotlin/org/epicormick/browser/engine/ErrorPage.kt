/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

package org.epicormick.browser.engine

/** Why a page did not load. */
enum class LoadError(val heading: String, val advice: String) {
    Offline("No internet connection", "Check Wi-Fi or mobile data, then try again."),
    UnknownHost("Address not found", "Check the spelling of the address. The connection may also be down."),
    Refused("Connection refused", "The site did not accept the connection. It may be down."),
    TimedOut("The site took too long to answer", "It may be busy, or the connection is slow."),
    Interrupted("The connection was interrupted", "Try again in a moment."),
    Certificate("This connection is not secure", "The site's certificate cannot be trusted, so the page was not loaded."),
    Secure("Secure connection failed", "The site could not set up an encrypted connection."),
    Proxy("The proxy server cannot be reached", "Check the proxy settings of this network."),
    RedirectLoop("Too many redirects", "The site keeps redirecting. Clearing its cookies may help."),
    Unsafe("Blocked: unsafe site", "This address is reported as harmful."),
    BadAddress("This address cannot be opened", "It is not a valid address, or Epicormick does not support its kind."),
    Other("The page could not be loaded", "Try again."),
}

/** The page shown in place of one that did not load. Self-contained: it loads nothing. */
object ErrorPage {
    fun html(error: LoadError, url: String, reviewLink: String? = null): String {
        val web = url.startsWith("https://", ignoreCase = true) || url.startsWith("http://", ignoreCase = true)
        val host = if (web) url.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#').substringAfterLast('@') else ""
        val review = reviewLink?.let { " <a class=\"other\" href=\"${escape(it)}\">Review certificate</a>" }.orEmpty()
        val retry = if (web) "<p><a href=\"${escape(url)}\">Try again</a>$review</p>" else ""
        return """<!DOCTYPE html>
<html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<title>${escape(host.ifEmpty { error.heading })}</title>
<style>
:root { color-scheme: light dark; }
body { font-family: sans-serif; max-width: 32em; margin: 18vh auto 0; padding: 0 24px; overflow-wrap: anywhere; }
h1 { font-size: 1.5em; }
.url { opacity: 0.7; font-size: 0.9em; }
a { display: inline-block; padding: 10px 24px; border-radius: 24px; background: AccentColor; color: AccentColorText; text-decoration: none; }
a.other { background: none; color: inherit; border: 1.5px solid AccentColor; margin-left: 8px; }
</style></head>
<body><h1>${escape(error.heading)}</h1><p>${escape(error.advice)}</p><p class="url">${escape(url)}</p>$retry</body></html>"""
    }

    private fun escape(text: String) =
        text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}
