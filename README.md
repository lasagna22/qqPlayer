# qqPlayer

[![ko-fi](https://ko-fi.com/img/githubbutton_sm.svg)](https://ko-fi.com/H7U02C6T2U)

A WebView-based browser and floating player for Android, built for watching video on sites that do not have a native app. It supports tabs, Picture-in-Picture, a draggable and resizable overlay window, a page lock that blocks unwanted redirects, and basic ad blocking.

The app was written for a low-spec Android phone. It is not a general-purpose browser and does not try to be one. It is a focused tool for a specific use case: open a site, start a video, and keep watching while you do something else.

## How to Download/Install

Pre-built APKs are available on the [Releases](https://github.com/lasagna22/qqPlayer/releases) page. You will need to allow installation from unknown sources, since the app is not distributed through the Play Store.

The Releases page always contains the most recent build. Older releases are kept for users who need a specific version.

The source code is included so you can check what permissions the app asks for before installing it, and so you can build it yourself, contribute, or modify it.

## What It Does

**Tabs.** Open multiple sites in separate tabs. The Tabs button in the toolbar shows the current tab count and opens a square-panel switcher. Tap a panel to return to that tab. Long-press a panel to copy its URL, open it in a new tab, or close it. The switcher closes with the Close button or the system back button.

**Picture-in-Picture.** On Android 12 and above, swiping home while a video is playing puts the player into the system PiP window automatically. On older versions, PiP can be entered from the Actions menu.

**Floating player.** The Float option detaches the current page into a draggable overlay window that stays on top of other apps. The overlay has a single bottom bar with three buttons: the waffle menu (`☰`), a move handle (`✥`), and a resize handle (`⤡`). The WebView in the middle receives all normal touch input, including text fields, so the keyboard appears when you tap a search box or form on the page.

**Waffle menu.** The `☰` button opens a menu with these actions: Lock / Unlock, Rotate, Back, App, Copy URL, Open in New Tab, and Close. Lock blocks navigation and redirects. Rotate switches the display between portrait and landscape. Back goes back one page in the float. App returns to the main app. Copy URL puts the current page URL on the clipboard. Open in New Tab tells the main app to open the float's current URL in a new tab and closes the float. Close stops the floating player.

**Fullscreen in the floating player.** When a page's video player goes fullscreen, the video expands to fill the floating window rather than the device screen. A small bar appears at the bottom of the window with a move handle and a resize handle so the window can still be moved and resized while the video fills it.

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

### Low-memory build machines

If Gradle crashes during the build on a machine with limited RAM, add or edit the following lines in `gradle.properties`:

```properties
org.gradle.jvmargs=-Xmx1536m -XX:MaxMetaspaceSize=512m
org.gradle.workers.max=1
org.gradle.daemon=false
```

These settings cap the build's memory use and disable the persistent daemon so memory is released when the build finishes.

### Common build issues

**`kotlinOptions` unresolved.** AGP 9.0 removed the old `kotlinOptions` block. Use the top-level `kotlin { compilerOptions { ... } }` form instead.

**D8 dexing errors about `MethodHandle`.** A dependency requires API 26. Set `minSdk = 26` in `app/build.gradle.kts`.

**`ClassNotFoundException` on launch.** The package name in `MainActivity.kt` must match the `namespace` in `app/build.gradle.kts` and the `android:name` in `AndroidManifest.xml`. For this project the package is `com.qq.qqplayer`.

**App name does not update after editing `strings.xml`.** The launcher label is read from `android:label` in the manifest, not from `strings.xml` alone. Set `android:label="@string/app_name"` on the `<application>` tag, remove any hardcoded label on the `<activity>` tag, then `./gradlew clean`, uninstall the old APK, and reinstall.

**Redeclaration errors.** If `MainActivity.kt` and `FloatingPlayerService.kt` contain each other's class, the files were saved with swapped content. Each file must start with its own class declaration. If a stale `com/example/pipplayer/` directory exists alongside `com/qq/qqplayer/`, delete the stale directory.

## Permissions

| Permission | Why it is used |
| --- | --- |
| `INTERNET` | Load web pages. |
| `SYSTEM_ALERT_WINDOW` | Draw the floating player over other apps. |
| `FOREGROUND_SERVICE` | Keep the floating player alive while the app is in the background. |
| `FOREGROUND_SERVICE_SPECIAL_USE` | Required for the foreground service type on Android 14+. |

The overlay permission must be granted manually from Android Settings the first time the Float option is used. The app sends the user to the correct settings page and explains why.

## Privacy

qqPlayer does not collect analytics, does not phone home, and does not include any advertising SDK. It is a local WebView wrapper. The only network traffic it generates is the traffic from the sites you visit.

The app applies three mitigations to reduce passive fingerprinting:

- A generic desktop-class User-Agent string is sent instead of the WebView default, which hides the device model and the `wv` token.
- A small JavaScript snippet overrides `navigator.webdriver` and `navigator.userAgent` from inside the page.
- Canvas pixel reads are perturbed with random noise, and WebRTC is disabled.

These are not anonymity guarantees. A determined tracker can still fingerprint the device through other channels. If anonymity is the goal, use a hardened browser over Tor, not this app.

## License

MIT. See `LICENSE` for the full text.

## Contributing

Issues and pull requests are welcome. If you are reporting a crash, include the output of:

```bash
adb logcat -v time *:E
```

and the exact steps that triggered it.
