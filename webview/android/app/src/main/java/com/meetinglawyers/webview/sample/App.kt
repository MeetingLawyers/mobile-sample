package com.meetinglawyers.webview.sample

import android.app.Application

class App : Application() {
    /** Sets the page at startup, so a tapped push finds it even after the system ended the app. */
    override fun onCreate() {
        super.onCreate()
        Constants.webUrl?.let { MeetingLawyersWebChat.configure(it) }
    }
}
