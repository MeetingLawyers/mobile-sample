package com.meetinglawyers.webview.sample

/** Demo values, read from the repo-root `.env` through `BuildConfig`. */
object Constants {
    /** `ML_WEB_URL` is written without `https://`, like in the iOS sample, where `//` starts a comment. */
    val webUrl: String? = BuildConfig.ML_WEB_URL.takeIf { it.isNotEmpty() }?.let { "https://$it" }
}
