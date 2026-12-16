# qqPlayer

[![ko-fi](https://ko-fi.com/img/githubbutton_sm.svg)](https://ko-fi.com/H7U02C6T2U)

A WebView-based browser and floating player for Android, built for watching video on sites that do not have a native app. It supports tabs, Picture-in-Picture, a draggable and resizable overlay window, a page lock that prevents accidental navigation, and basic ad blocking.

The app was written for a low-spec Android phone. It is not a general-purpose browser and does not try to be one. It is a focused tool for a specific use case: open a site, start a video, and keep watching while you do something else.
Download

# How to Download/Install

Pre-built APKs are available on the [Releases](https://github.com/lasagna22/qqPlayer/releases) page.
You will need to allow installation from unknown sources, since the app is not distributed through the Play Store.

The Releases page will always contain the most recent build. Older releases are kept for users who need a specific version.

The source code is also included so you can check what permissions the app is asking for before you isntall it, as well as you can simpy build the app yourself or if you choose contribute to it or modify it.

# What It Does

Tabs. Open multiple sites in separate tabs. Tab titles update as pages load. Long-press a tab to copy its link, edit its URL, or close it.

Picture-in-Picture. On Android 12 and above, swiping home while a video is playing puts the player into the system PiP window automatically. On older versions, the PiP button in the toolbar enters PiP manually.

Floating player. The Float button detaches the current page into a draggable overlay window that stays on top of other apps. The overlay has a move bar at the top, a bottom bar with App, Close, Lock, Resize, and Back controls, and a WebView in the middle that receives all normal touch input.

Page lock. A lock toggle in both the main toolbar and the floating player disables the URL bar, the New Tab button, and page navigation. The current video keeps playing, but links and popups are blocked. This prevents accidental navigation when the phone is in a pocket or being handled loosely.

Ad and popup blocking. A small domain blocklist is checked on every resource request, and popups are only allowed when they come from a real user gesture. Automatic pop-unders are refused.

Session persistence. Open tabs are saved and restored across app restarts.

Clear data. A single button wipes cookies, cache, history, form data, SSL preferences, and local storage for all tabs.
#What It Does Not Do

    It does not bypass paywalls, DRM, or site terms of service.

    It does not download video files.

    It does not promise anonymity. It uses a spoofed User-Agent and a few JavaScript mitigations to reduce fingerprinting, but it is a WebView app, not a hardened browser. Your IP is still visible to every site you visit.

    It does not bundle a custom TTS engine or video codec. It relies on whatever the device provides.

# Requirements

    Android 8.0 (API 26) or higher

    A device with a working WebView implementation (standard on essentially all Android phones)

# Building From Source

The project is a standard Gradle Android project. It is built with the command-line tools, not Android Studio.
bash

git clone https://github.com/YOUR_USERNAME/qqPlayer.git
cd qqPlayer
./gradlew assembleDebug

The APK is written to app/build/outputs/apk/debug/app-debug.apk. To install it on a connected device:
bash

./gradlew installDebug

# Low-memory build machines

If Gradle crashes during the build on a machine with limited RAM, add or edit the following lines in gradle.properties:
properties

org.gradle.jvmargs=-Xmx1536m -XX:MaxMetaspaceSize=512m
org.gradle.workers.max=1
org.gradle.daemon=false

These settings cap the build's memory use and disable the persistent daemon so memory is released when the build finishes.
Common build issues

kotlinOptions unresolved. AGP 9.0 removed the old kotlinOptions block. Use the top-level kotlin { compilerOptions { ... } } form instead.

D8 dexing errors about MethodHandle. A dependency requires API 26. Set minSdk = 26 in app/build.gradle.kts.

ClassNotFoundException on launch. The package name in MainActivity.kt must match the namespace in app/build.gradle.kts and the android:name in AndroidManifest.xml.

App name does not update after editing strings.xml. The launcher label is read from android:label in the manifest, not from strings.xml alone. Set android:label="@string/app_name" on the <application> tag, remove any hardcoded label on the <activity> tag, then ./gradlew clean, uninstall the old APK, and reinstall.
Permissions
Permission	Why it is used
INTERNET	Load web pages.
SYSTEM_ALERT_WINDOW	Draw the floating player over other apps.
FOREGROUND_SERVICE	Keep the floating player alive while the app is in the background.
FOREGROUND_SERVICE_SPECIAL_USE	Required for the foreground service type on Android 14+.

The overlay permission must be granted manually from Android Settings the first time the Float button is used. The app sends the user to the correct settings page and explains why.
Privacy

# qqPlayer does not collect analytics, does not phone home, and does not include any advertising SDK. It is a local WebView wrapper. The only network traffic it generates is the traffic from the sites you visit.

The app applies three mitigations to reduce passive fingerprinting:

    A generic desktop-class User-Agent string is sent instead of the WebView default, which hides the device model and the wv token.

    A small JavaScript snippet overrides navigator.webdriver and navigator.userAgent from inside the page.

    Canvas pixel reads are perturbed with random noise, and WebRTC is disabled.

These are not anonymity guarantees. A determined tracker can still fingerprint the device through other channels. If anonymity is the goal, use a hardened browser over Tor, not this app.
# License

MIT. See LICENSE for the full text.
Contributing

Issues and pull requests are welcome. If you are reporting a crash, include the output of:
bash

adb logcat -v time *:E

and the exact steps that triggered it.
