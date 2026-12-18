package com.meetinglawyers.webview.sample

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

/** Forwards FCM messages and token refreshes; if your app has its own service, add these two calls to it. */
class MeetingLawyersMessagingService : FirebaseMessagingService() {
    override fun onMessageReceived(remoteMessage: RemoteMessage) {
        super.onMessageReceived(remoteMessage)
        // MeetingLawyers pushes show a notification that opens the chat; handle the rest as your app usually does.
        MeetingLawyersWebChat.onMessageReceived(this, remoteMessage.data)
    }

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        MeetingLawyersWebChat.onNewToken(token)
    }
}
