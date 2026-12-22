# WebView wrapper

Status: draft

## Purpose

Shows the integrator's own web page, with the MeetingLawyers Web SDK already on it, inside a native screen,
and passes push notifications to that page. The page signs the user in as it does in a browser; how the Web
SDK behaves on the page is specified by the Web SDK, not here.

## Requirements

### Requirement: one file per platform

The wrapper MUST be one file per platform that the integrator copies, with no dependency besides the
platform WebView and Firebase Messaging. The app configures it with the page URL and opens it from any
screen.

#### Scenario: configure and open

- WHEN the app configures the wrapper with the page URL on launch
- AND the user opens the chat
- THEN a native screen shows the page
- AND the user is asked for notification permission

### Requirement: keep the user on the page

The wrapper MUST keep the page on its own host and the hosts the integrator allows, and MUST open everything
else outside the app.

#### Scenario: link to another site

- WHEN the page opens a link to another host, in the same window or a new one
- THEN the link opens in the system browser
- AND the chat stays as it was

#### Scenario: phone number, email or download

- WHEN the page opens a `tel:` or `mailto:` link, or a file the WebView cannot show
- THEN the system app for it opens
- AND nothing happens when no app can open it, without closing the app

#### Scenario: attach a file

- WHEN the page asks for a file
- THEN the system picker opens with the file types the page accepts
- AND cancelling returns to the chat

#### Scenario: back

- WHEN the user goes back
- THEN the page goes back if it has history, otherwise the chat screen closes (Android)
- AND the navigation bar's back button closes the chat screen (iOS)

### Requirement: survive the system

The chat screen MUST keep working through the keyboard, rotation and the system ending the page.

#### Scenario: keyboard

- WHEN the keyboard opens
- THEN the page shrinks above it, so the chat input stays visible

#### Scenario: rotation or dark mode

- WHEN the device rotates or switches theme (Android)
- THEN the page is not reloaded

#### Scenario: the system ends the page

- WHEN the system ends the page's process, for example with low memory in the background
- THEN the page loads again (iOS) or the chat screen closes (Android), never a blank screen

#### Scenario: no connection

- WHEN the page cannot be loaded
- THEN the screen shows an error with a Retry button

### Requirement: push notifications to the page

The wrapper MUST pass the FCM token and tapped MeetingLawyers pushes to the page through the functions the
Web SDK hybrid-apps guide defines, `window.onNativePushToken(token)` and `window.onNativePushOpened(payload)`,
and only while the page is on an allowed host.

#### Scenario: token

- WHEN a page load finishes, or FCM issues a new token while the page is open
- THEN the page receives the token

#### Scenario: tap on a MeetingLawyers push

- WHEN the user taps a MeetingLawyers push, with the app open, in the background or closed
- THEN the chat screen opens if it was not open
- AND the page receives the push payload once loaded

#### Scenario: push while the chat is on screen

- WHEN a MeetingLawyers push arrives while the chat screen is visible
- THEN no notification is shown

#### Scenario: another push

- WHEN a push that is not from MeetingLawyers arrives
- THEN the wrapper ignores it
- AND the app shows it as usual

#### Scenario: iPad

- WHEN the page runs on an iPad
- THEN the WebView reports a mobile user agent, so the token is registered for iOS

## Errors

| Situation | Result |
|---|---|
| No page URL configured | The chat does not open |
| The page does not define the push functions | Nothing happens: the token and taps are ignored |
| The page is on a host that is not allowed | The token and taps are not passed to it |
| Notification permission denied | The chat works; no notifications are shown |

## Shown in

| Sample | Where |
|---|---|
| `webview/ios/` | `MeetingLawyersWebChat.swift`: configured in `AppDelegate`, opened from `ViewController` |
| `webview/android/` | `MeetingLawyersWebChat.kt` + `MeetingLawyersMessagingService.kt`: configured in `App`, opened and push taps handled in `MainActivity` |
