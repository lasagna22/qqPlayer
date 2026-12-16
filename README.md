# qqPlayer

[![ko-fi](https://ko-fi.com/img/githubbutton_sm.svg)](https://ko-fi.com/H7U02C6T2U)

A WebView-based browser and floating player for Android, built for watching video on sites that do not have a native app. It supports tabs, Picture-in-Picture, a draggable and resizable overlay window, a page lock that blocks unwanted redirects, and basic ad blocking.

The app was written for a low-spec Android phone. It is not a general-purpose browser and does not try to be one. It is a focused tool for a specific use case: open a site, start a video, and keep watching while you do something else.

## Download

Pre-built APKs are available on the [Releases](https://github.com/lasagna22/qqPlayer/releases) page. Download the latest `app-debug.apk` and install it on your device. You will need to allow installation from unknown sources, since the app is not distributed through the Play Store.

The Releases page always contains the most recent build. Older releases are kept for users who need a specific version.

## What It Does

**Tabs.** Open multiple sites in separate tabs. The tab button in the toolbar shows the current tab count and opens a square-panel switcher. Tap a panel to return to that tab. Long-press a panel to copy its URL, open it in a new tab, or close it. The switcher closes with the Close button or the system back button.

**Picture-in-Picture.** On Android 12 and above, swiping home while a video is playing puts the player into the system PiP window automatically. On older versions, PiP can be entered from the Actions menu.

**Floating player.** The Float option detaches the current page into a draggable overlay window that stays on top of other apps. The overlay has a single bottom bar with a waffle menu (Move, Resize, Lock, Back, App, Close) and a dynamic slot showing the currently selected control. The WebView in the middle receives all normal touch input.

**Fullscreen in the floating player.** When a page's video player goes fullscreen, the video expands to fill the floating window rather than the device screen. A small handle bar appears at the bottom of the window with a move handle and a resize handle so the window can still be moved and resized while the video fills it.

**Page lock.** A lock toggle in both the main toolbar's Actions menu and the floating player's waffle menu disables the URL bar, the Go button, and the New Tab button. While locked, `shouldOverrideUrlLoading` returns `true` for every navigation, so the current page cannot be redirected to another URL. This blocks the automatic redirects that ad networks and pop-unders use to push the browser to a different page. The current video keeps playing, and the back button still navigates the current tab's history. Links and popups triggered by the page are ignored.

**Ad and popup blocking.** A small domain blocklist is checked on every resource request, and popups are only allowed when they come from a real user gesture. Automatic pop-unders are refused.

**Session persistence.** Open tabs are saved and restored across app restarts. When the floating player navigates to a new URL, the URL is broadcast back to the main app so the active tab picks up the same page when you return. The reload is deferred until the main app resumes, so only one WebView holds the page in memory at a time.

**Clear data.** A single button in the Actions menu wipes cookies, cache, history, form data, SSL preferences, and local storage for all tabs.

## What It Does Not Do

- It does not bypass paywalls, DRM, or site terms of service.
- It does not download video files.
- It does not promise anonymity. It uses a spoofed User-Agent and a few JavaScript mitigations to reduce fingerprinting, but it is a WebView app, not a hardened browser. Your IP is still visible to every site you visit.
- It does not bundle a custom TTS engine or video codec. It relies on whatever the device provides.

## Requirements

- Android 8.0 (API 26) or higher
- A device with a working WebView implementation (standard on essentially all Android phones)

## Building From Source

The project is a standard Gradle Android project. It is built with the command-line tools, not Android Studio.

```bash
git clone https://github.com/lasagna22/qqPlayer.git
cd qqPlayer
./gradlew assembleDebug
