# MeetingLawyers WebView Samples

Native iOS (Swift, UIKit) and Android (Kotlin) samples that show your web page, with the MeetingLawyers
**Web SDK** on it, inside a WebView, and pass push notifications over FCM to that page.

Your page signs the user in as it does in a browser: set it up first with the
[Web SDK installation guide](https://developer.meetinglawyers.com/docs/web/installation). The app never
handles MeetingLawyers credentials.

## Add it to your app

Every WebView detail lives in one file per platform. Your page only adds two functions for push
notifications (below).

### iOS

**1. Add Firebase** with Swift Package Manager (**File → Add Package Dependencies…**), only for push:

| Package | Version | Product |
|---|---|---|
| `https://github.com/firebase/firebase-ios-sdk` | Up to next major | `FirebaseMessaging` |

**2. Copy one file** into your app:
[`MeetingLawyersWebChat.swift`](ios/WebView%20Sample/MeetingLawyersWebChat.swift). It holds the chat screen
(WKWebView) and the push delegates.

**3. Hook it on launch**, in `application(_:didFinishLaunchingWithOptions:)`:

```swift
FirebaseApp.configure()
if let url = URL(string: "https://your.site/chat") {
    MeetingLawyersWebChat.shared.configure(url: url)
}
MeetingLawyersWebChat.shared.startHandlingPushNotifications()
```

Hosts your page navigates to and that must stay inside the chat (for example your sign-in) go in
`configure(url:allowedHosts:)`; any other host opens in Safari.

**4. Open it** from your screens. The chat is pushed onto your navigation controller:

```swift
MeetingLawyersWebChat.shared.open(in: navigationController)
```

A tapped push opens the chat on the topmost navigation controller (or its selected tab's): change
`appNavigationController` if your app has another structure.

**5. Permissions and push.** Add `NSCameraUsageDescription`, `NSPhotoLibraryUsageDescription` and
`NSMicrophoneUsageDescription` to your `Info.plist`: the file picker of the chat can take photos and record
videos, and without these keys the app closes. In **Signing & Capabilities** add *Push Notifications* and
*Background Modes → Remote notifications*, and add your `GoogleService-Info.plist`.

### Android

**1. Add Firebase**, only for push. Declare the plugin in the root `build.gradle.kts`:

```kotlin
plugins {
    id("com.google.gms.google-services") version "4.6.0" apply false
}
```

And apply it in `app/build.gradle.kts`:

```kotlin
plugins {
    id("com.google.gms.google-services")
}

dependencies {
    implementation(platform("com.google.firebase:firebase-bom:32.7.1"))
    implementation("com.google.firebase:firebase-messaging")
}
```

**2. Copy two files** into your app and change their `package` line:

| File | What it does |
|------|------|
| [`MeetingLawyersWebChat.kt`](android/app/src/main/java/com/meetinglawyers/webview/sample/MeetingLawyersWebChat.kt) | The chat screen (WebView) and the push handling: `configure`, `open`, `onNewToken`, `onMessageReceived`, `handleNotificationTap` |
| [`MeetingLawyersMessagingService.kt`](android/app/src/main/java/com/meetinglawyers/webview/sample/MeetingLawyersMessagingService.kt) | Forwards FCM messages and tokens. If your app already has a `FirebaseMessagingService`, add its two calls to yours instead |

Declare both in `AndroidManifest.xml`. `configChanges` keeps the chat when the device rotates or changes
theme:

```xml
<uses-permission android:name="android.permission.INTERNET" />
<uses-permission android:name="android.permission.POST_NOTIFICATIONS" />

<activity
    android:name=".MeetingLawyersWebChatActivity"
    android:configChanges="orientation|screenSize|screenLayout|smallestScreenSize|keyboardHidden|uiMode"
    android:exported="false"
    android:windowSoftInputMode="adjustResize" />

<service android:name=".MeetingLawyersMessagingService" android:exported="false">
    <intent-filter>
        <action android:name="com.google.firebase.MESSAGING_EVENT" />
    </intent-filter>
</service>
```

**3. Configure it on startup**, in your `Application.onCreate`, so a tapped push finds it even after the
system ended the app:

```kotlin
MeetingLawyersWebChat.configure("https://your.site/chat")
```

Hosts that must stay inside the chat go in `configure(url, allowedHosts)`; any other host opens in the
browser.

**4. Use it** from your screens, and pass tapped pushes from your launcher activity:

```kotlin
MeetingLawyersWebChat.open(activity)

// Launcher activity: onCreate (only when savedInstanceState == null) and onNewIntent
MeetingLawyersWebChat.handleNotificationTap(this, intent)
```

**5. Push notifications.** Add your `google-services.json` to `app/`. The chat asks for `POST_NOTIFICATIONS`
on Android 13+ when it opens.

### Your page

To receive push notifications, your page defines `window.onNativePushToken(token)` and
`window.onNativePushOpened(payload)`, as the Web SDK guide for hybrid apps describes. The app calls them once
the page has loaded, and only while it is on one of your hosts. Without them the chat still works, without
push.

The contract each call fulfils is in [`specs/webview/`](../specs/webview/spec.md).

## Run this sample

1. Fill in `ML_WEB_URL` in the repo-root `.env` (git-ignored), see the [root README](../README.md#credentials):
   the address of a page with the Web SDK, **without** `https://` (for example `chat.example.com/path`).
   In `.xcconfig`, `//` starts a comment.
2. iOS: open `ios/WebView Sample.xcodeproj` and run the `WebView Sample` scheme.
   Android: open the `android/` folder in Android Studio and run `app`, or `./gradlew installDebug`.
3. **Open chat**.

Push needs a real device (iOS) and the Firebase project of `com.meetinglawyers.meetingpreview.dev`, which
this sample shares with the native ones: installing it replaces them on the device. With your own app, use
your own bundle id and Firebase config, and share your Firebase credentials with MeetingLawyers as described
in the push notifications guide of the Web SDK.
