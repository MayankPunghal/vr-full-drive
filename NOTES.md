# JioDive VR: notes

Personal Android VR browser and theatre for a phone in a JioDive headset.

## Build and install (one command)

```powershell
.\build.ps1                      # release build, install, launch on the connected device
.\build.ps1 -Debug -Device emulator-5560
```

Toolchain on this PC (Windows 11): JDK 17 (`C:\Program Files\Java\jdk-17`), Android SDK at
`%LOCALAPPDATA%\Android\Sdk` with cmdline-tools (latest), platform `android-37.1`, build-tools
37.0.0, NDK 29.0.14206865 (version Cardboard v1.36.0 expects), CMake 3.22.1, Gradle 9.8.0
(wrapper), AGP 9.2.0 with built-in Kotlin. Unit test: `.\gradlew.bat :app:testDebugUnitTest`.

## Releases (automatic)

Every push to `main` runs `.github/workflows/release.yml`: unit test, signed release APK, GitHub
Release `v0.1.<run number>` with `jiodive-vr-v0.1.<run>.apk` attached. Download it from the repo's
Releases page on the phone and install. versionCode = run number, so each release updates the last.

Signing key: `%USERPROFILE%\.jiodive\release.jks` (password in the git-ignored
`keystore.properties`). CI gets the same key from repo secrets `KEYSTORE_BASE64`,
`SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS`, `SIGNING_KEY_PASSWORD`. Back the keystore up: with a
different key, Android refuses to install an update over the old app.

## Architecture (as built)

- `MainActivity.kt`: single activity. One `WebView` lives in `browserFrame`, which is moved
  between the normal-mode layout and the VR virtual display, so page, login session and playback
  continue across mode switches.
- VR mode: Cardboard `java_api` `CardboardView` (Java renderer API over the native SDK). No custom
  C++ was needed. `VrRenderer.kt` draws one curved mesh textured from a `SurfaceTexture`
  (external OES) plus a head-locked reticle. Rendering is driven by Choreographer vsync.
- The `SurfaceTexture` backs an app-owned `VirtualDisplay` (1920x1080, 240 dpi, so pages see a
  1280 CSS px wide, see Known issues). A `Presentation` on that display holds the browser plus our own controls
  (`VrUi.kt`: toolbar, settings, voice panels). The controls are ordinary Android views, so gaze
  clicks reach them exactly like the page.
- Input: gaze ray -> analytic hit on the flat/cylindrical screen (`VrRenderer.screenHit`, unit
  tested) -> (u, v) -> synthetic touch DOWN/UP dispatched into the Presentation's root view.
  Any tap on the phone screen = click (no reliance on tap position, long-press or hold).
- High refresh rate: on entering VR the window requests the display mode with the highest refresh
  rate at the current resolution (`HighRefresh.bestModeId`). FPS is shown in the settings panel (green at
  85+). Target: the panel's maximum (likely 120 Hz), never under 90.
- Lens calibration: `Lens.kt` builds a Cardboard `DeviceParams` proto from the settings panel
  (IPD, screen-to-lens, vertical/tray, FOV, k1, k2) and writes it with
  `CardboardParamsUtils.writeDeviceParams`; Cardboard reloads it at once. No QR code needed.
- Home and DRM test pages are app assets served from `https://appassets.androidplatform.net`
  (`WebViewAssetLoader`), so they are a secure context and EME works there. No JavaScript bridge
  is exposed to web pages; the app pushes data into its own pages with `evaluateJavascript`.

- Phone videos: Home > "Choose a video from phone storage" opens the system picker
  (`OpenDocument`, no storage permission needed). The app keeps a persistable read grant and lists
  the last 12 on Home. Playback is Media3 ExoPlayer in a `PlayerView` (texture view) placed in
  `browserFrame`, so it shows on the VR screen like a page; a headset tap toggles play/pause.

## Decisions

- Engine: Android WebView only for now. GeckoView stays the fallback if the phone spike shows
  WebView failing where Gecko would work. No engine interface yet (one implementation).
- Cardboard `java_api` instead of the NDK hello sample: same native core, far less code.
- Cardboard's own overlay (close/gear/divider) is hidden in VR so the headset button cannot hit it.
- Mic permission is asked at app start in normal mode: system dialogs cannot be seen in the headset.
- The soft keyboard is kept away from the VR window (`FLAG_ALT_FOCUSABLE_IM`); text entry in VR is
  by voice ("Type into page"), which refuses password fields. Logins happen in normal mode.
- Protected-media (DRM) permission is granted only when the request comes from the top-level site
  the user opened. All other web permission requests are denied.
- Desktop user agent: Chrome on Linux desktop, same Chrome version as the installed WebView,
  toggled per site (host list in settings).
- Dwell click works only on our own controls, never on the page or video.
- VR controls (Dec 2026 revamp, after phone feedback "no stupid buttons, nothing scrollable"): one
  bar of five large icon buttons (back, home, fill, voice, settings), swapped for playback buttons
  in full-screen viewing, where it hides 1.2 s after you look away and returns when you look down.
  Gaze is sent as mouse hover only to our own buttons and Home: on web pages a pointer that never
  rests kept video controls up and closed hover menus, so pages get taps only (like a touch laptop).
  The bar also hides while a large in-page video plays. A press under 0.6 s clicks; holding 3 s
  recenters with yaw and pitch, never roll (lying down works; edges stay level).
- Yaw drift: Cardboard's tracker drifts slowly in yaw. The renderer low-pass filters (20 s)
  head-yaw minus the TYPE_ROTATION_VECTOR heading and turns the screen by its change since the
  last recenter. Skipped when the sensor reports low accuracy or the gaze is steep (|y| > 0.8).
- Scrolling (v0.1.8): looking at page edges to scroll was hard to aim and scrolled pages that
  should not move (a grey strip under 100vh layouts), so it was removed. The Scroll button arms a
  grab: the next press puts a touch down at the gaze point, the touch follows the gaze (x2), the
  next press lifts it. Works on inner scrollers and carousels. Pages overflowing by under 15% of
  the viewport get html overflow hidden while in VR.
- Gaze dot hides while watching (full screen or a big playing video) after 2 s of a still head;
  it returns on a 12 degree move or a press, and that press does not click. Pressing a page text box opens voice typing into it. Home in VR is a fixed one-screen grid sized
  in vh/vw. A press outside an open panel closes it. Screen drag ("Move") was removed.
- Laptop casting (v0.1.9), view only: the user keeps the laptop's own keyboard and mouse. The
  laptop's Chrome captures the screen (getDisplayMedia) and sends WebRTC straight to the app's
  `laptop.html`. `CastServer` (plain ServerSocket, port 8787, only while that page is open) serves the
  sender page as a download and relays one offer and one answer (no trickle ICE), gated by a 4-digit
  code (5 wrong codes lock it). The sender is a downloaded file because getDisplayMedia needs a secure
  context and file:// is one; http://phone-ip is not. The app talks to its page with
  evaluateJavascript only (it polls `window.__answer`), so still no JS bridge. Chrome hides host IPs
  as mDNS `.local` names; the server swaps them for the real addresses it sees, so no mDNS is needed.
  Emulator test: Chrome's tab capture into the emulator connected, 1640x1080 at 61 fps, H.264 on the
  laptop GPU (D3D12 encoder). Over adb forward the laptop address is 127.0.0.1, so the emulator test
  needs Chrome's `--disable-features=WebRtcHideLocalIpsWithMdns`; on real Wi-Fi it does not.
  v0.1.10-11 after the phone test: Android 17 needs ACCESS_LOCAL_NETWORK (without it TCP from the
  laptop timed out; the emulator is API 36 and did not show this). Phone Wi-Fi power save gave
  110-150 ms pings, so a WIFI_MODE_FULL_LOW_LATENCY lock is held while the Laptop page is open.
  contentHint is "detail" (was "motion", which traded sharpness for fps), the answer SDP gets
  x-google start/min/max bitrates so the stream does not ramp up from ~300 kbps, and a press zooms
  2x around the gaze point.
- Exit VR is not in the VR view: it is a corner button on the phone screen (top-left in landscape,
  outside the lenses), so it can only be pressed with the phone out of the headset. Back also exits.
- Screen position is not saved across sessions (head-tracker yaw is arbitrary at start); the
  screen appears in front of you on every VR entry. Size, distance, curve, lens and dwell are saved.

## DRM / playback spike

Rule followed: no bypassing or weakening DRM, no frame capture tricks. The virtual display is not
created with the secure flag (that needs a system permission), so hardware-protected video is
expected to be black in VR. That would be the platform working as designed.

Test page in the app: Home > Tools > "DRM / playback test page" (also in VR settings).

| Device | Engine | Widevine (MediaDrm) | EME robustness supported | Clear video in VR |
|---|---|---|---|---|
| Emulator (API 36, x86_64) | WebView 133.0.6943.137 | L3 | SW_SECURE_CRYPTO only (all HW_SECURE_* and SW_SECURE_DECODE unsupported); ClearKey yes; PlayReady no | Visible and playing |
| OnePlus phone | | | | |

Per-service table (to fill on the phone, you log in yourself):

| Service | Engine | Normal mode plays? | Visible on VR screen? | Resolution | Error |
|---|---|---|---|---|---|
| Netflix | WebView | | | | |
| Prime Video | WebView | | | | |
| Crunchyroll | WebView | | | | |
| JioHotstar | WebView | | | | |
| YouTube | WebView | | | | |

## Quirks found

- The old `Hissa` emulator (emulator-5554) was stuck (no system_server after 8 days up), so a
  separate AVD `JioDiveTest` (API 36, port 5560) was created for testing.
- `sdkmanager` on Windows: package names with `;` are split by the .bat wrapper. Use the `/` form,
  e.g. `"platforms/android-37.1"`.
- Cardboard's version script needs the Unity plugin sources; turning the Unity option off breaks
  the link (`JNI_OnLoad` undefined). Left on.
- On the emulator the virtual sensors start in portrait posture, so VR looks rolled 90 degrees until
  the sensors are set to landscape (`adb emu sensor set acceleration 9.81:0:0`). Not an app issue.
- Emulator FPS (11-55) is not meaningful: software GPU path and software video decode.
- The Google sample video bucket now returns 403; the test page uses a test-videos.co.uk clip.

## Known issues

- Fixed in v0.1.6: in VR pages laid out at the phone's density (~548 CSS px wide), so desktop sites were cropped. `VrUi.browserSlot` now lays the browser out k = phone density / 1.5 times larger and draws it scaled down by k, so pages get 1280 CSS px of width. Chromium rasters at the larger size and the GPU scales it down: watch page smoothness on the phone.
- Fixed in v0.1.4: Enter VR crashed in release builds (`NoClassDefFoundError: VrRenderer`). The vendored Cardboard module minified itself in release, which stripped `CardboardView` because nothing inside the library uses it. Library minify is now off (`third_party/cardboard/sdk/build.gradle`). Always test VR with a release build.

## Not tested yet (needs the real phone + headset)

Head-tracking comfort, lens calibration values for JioDive, real FPS at 120 Hz, heat and battery,
headset button reaching the screen, DRM on all five services, voice (en-IN / hi-IN), Autofill
logins, Bluetooth remotes (not built).
