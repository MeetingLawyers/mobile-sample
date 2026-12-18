package com.meetinglawyers.webview.sample

import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

/** Home screen: opens the web chat of the page in `ML_WEB_URL`, and the chat of a tapped push. */
class MainActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        val message = findViewById<TextView>(R.id.message)
        val openButton = findViewById<Button>(R.id.open_chat)
        openButton.setOnClickListener { MeetingLawyersWebChat.open(this) }
        val url = Constants.webUrl
        message.text = url ?: getString(R.string.missing_url)
        openButton.isEnabled = url != null
        // Only a fresh launch: a recreated screen or a launch from Recents must not open the chat again.
        if (savedInstanceState == null) MeetingLawyersWebChat.handleNotificationTap(this, intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        MeetingLawyersWebChat.handleNotificationTap(this, intent)
    }
}
