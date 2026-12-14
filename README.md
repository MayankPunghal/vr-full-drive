<div align="center">

# JioDive VR: a big-screen browser for your phone VR headset

**Put your phone in a JioDive (or any Cardboard-style) headset and watch the web on a huge floating screen. Streaming sites, YouTube, any website, and the movies and videos already on your phone.**

[![Latest release](https://img.shields.io/github/v/release/MayankPunghal/vr-full-drive?style=for-the-badge&color=0399cc&labelColor=111111)](https://github.com/MayankPunghal/vr-full-drive/releases/latest)
[![Build](https://img.shields.io/github/actions/workflow/status/MayankPunghal/vr-full-drive/release.yml?style=for-the-badge&label=Build&labelColor=111111)](https://github.com/MayankPunghal/vr-full-drive/actions/workflows/release.yml)
![Android 10+](https://img.shields.io/badge/Android-10%2B-3ddc84?style=for-the-badge&logo=android&logoColor=white&labelColor=111111)
![Kotlin](https://img.shields.io/badge/Kotlin-OpenGL_ES-7f52ff?style=for-the-badge&logo=kotlin&logoColor=white&labelColor=111111)
![Cardboard SDK](https://img.shields.io/badge/VR-Cardboard_SDK-ff6f00?style=for-the-badge&labelColor=111111)

**[â¬ Download the APK](https://github.com/MayankPunghal/vr-full-drive/releases/latest)** &nbsp;Â·&nbsp; **[â¡ Quick start](#quick-start)** &nbsp;Â·&nbsp; **[â¨ Features](#what-you-get)** &nbsp;Â·&nbsp; **[ð® Controls](#controls-in-the-headset)** &nbsp;Â·&nbsp; **[ð  Build it yourself](#build-it-yourself)**

</div>

**JioDive VR** turns a phone and a cheap VR headset into a personal theatre. It is a normal web browser on your phone, and with one tap it becomes a curved screen floating in front of you in VR. Look at something and press the headset button to click it. The same page keeps playing when you switch between phone and headset, so you log in and pick what to watch with your thumbs, then put the phone in the headset and keep watching.

> This is a personal project, built for a OnePlus phone in a JioDive headset. It should work with most Cardboard-style headsets and Android 10+ phones, but only the emulator has been tested so far. See [Status](#status).

---

## See it

<table align="center">
  <tr>
    <td align="center" valign="top" width="50%"><img src="docs/normal-mode.png" alt="Normal mode: address bar on top, tiles for Netflix, Prime Video, Crunchyroll, JioHotstar and YouTube, phone videos and bookmarks, and a bottom bar with Back, Forward, Home, Videos, More and Enter VR"><br><b>Normal mode</b><br><sub>A full-screen phone browser. Log in, search, pick what to watch, then tap <b>Enter VR</b>.</sub></td>
    <td align="center" valign="top" width="50%"><img src="docs/vr-mode.png" alt="VR mode: Home on a curved screen, drawn once per eye: five streaming tiles, a voice search tile, and a bar of five icon buttons under it"><br><b>VR mode</b><br><sub>Home on a curved screen, one image per eye: big tiles to look at and press, five buttons under it.</sub></td>
  </tr>
</table>

<sub>Screenshots from the Android emulator. The FPS counter reads low there because the emulator has no real GPU; on a phone it aims for the panel's full refresh rate.</sub>

---

## What you get

- **A floating screen in VR** that stays put in the room while you look around. Pick **TV**, **Large** or **Theatre** size, or set size, distance and curve yourself.
- **Point and press.** A dot follows your gaze and the app's buttons light up under it; press the headset's button (it taps the screen) to click it. Home and every panel fit on one screen, so nothing needs scrolling. To scroll a web page, press **Scroll**, look at the content, press to grab it, move your head to drag it, and press again to let go; rows and carousels drag sideways the same way. While a video plays the dot hides once your head is still, and comes back when you turn your head about 12Â° or press (that press only brings the dot back). Optional **dwell click** for the app's own buttons: hold your gaze for a moment and it clicks.
- **Six buttons, not fifteen.** Browsing: back, home, scroll, fill screen, voice, settings. In full-screen video the bar swaps to playback buttons, fades after a second and comes back when you **look down**.
- **Streaming sites and YouTube** one tap from Home: Netflix, Prime Video, Crunchyroll, JioHotstar, YouTube, or any address. Streaming sites open on their desktop version (their phone sites only say "use the app"); switch any site with â® â **Desktop site**.
- **Your own videos.** Play a downloaded movie or a clip from your gallery on the big screen. Pick it once; it stays in the **Phone videos** list on Home.
- **Playback buttons** in full-screen video: exit full screen, back and forward 10 seconds, play/pause, volume.
- **Voice search and typing** in English (India) and Hindi. Press a text box on a page (a site's search box, say) and the app listens and types what you say into it; from the microphone button or the Home **Search** tile it becomes a web search. It refuses password boxes.
- **High frame rate.** The app asks the phone for its fastest refresh mode in VR and shows the live FPS in settings (green at 85 and above).
- **Lens calibration** in settings: eye distance, lens distance, vertical position, field of view and two distortion values, saved as your headset profile. No QR code needed.
- **Recenter by holding.** Look where you want the screen and hold the headset button for 3 seconds; a ring fills, and the screen comes there, up or down too (lie back and put it on the ceiling), facing you with its edges level. A compass-based correction keeps it from drifting sideways over time.
- **Logins work like a normal browser.** Android Autofill fills saved passwords and offers to save new ones (Google Password Manager or whichever autofill service the phone uses). The app itself never stores or logs passwords.

---

## Quick start

| | Step |
|:--:|---|
| **1** | **Install.** On your phone, open [Releases](https://github.com/MayankPunghal/vr-full-drive/releases/latest), download the `.apk` and open it. Allow installing from your browser when Android asks (once). |
| **2** | **Set up in normal mode.** Open the app and allow the microphone (used only for voice search). Open the sites you want and log in with the phone's keyboard or Autofill. |
| **3** | **Go VR.** Start the video, tap **ENTER VR**, put the phone in the headset. Look at things and press the headset button to click. |
| **4** | **Come back.** Take the phone out and tap **Exit VR** in the top-left corner (or press Back). The page keeps playing. |

Updates install over the old version: download the newer APK from Releases and open it. Your logins and settings stay.

---

## Controls in the headset

| What you want | How |
|---|---|
| Click something | Look at it, press the headset button |
| Show the buttons in full-screen video | Look down |
| Pause, skip, volume | The bar under full-screen video |
| Make the video fill the screen | The full-screen button in the bar |
| Scroll a web page | **Scroll**, look at the content, press to grab, move your head, press to let go |
| Close a panel | Press anywhere outside it |
| Type into a page's search box | Press the box, speak; **Enter** submits |
| Search the web by voice | Microphone button or the **Search** tile on Home, speak, then **Search** |
| Bring the screen to where you look | Hold the headset button for 3 seconds |
| Size, distance, curve, lens settings | Settings (gear) |
| Leave VR | Take the phone out, tap **Exit VR** in the corner |

**Exit VR is deliberately outside the VR view.** It sits in the corner of the phone screen, under the headset frame, so a stray click in the headset can never throw you out of VR.

---

## Playing videos from your phone

On Home, tap **Choose a video from phone storage** (or **Videos** in the top bar). Android's own file picker opens, so you can choose from Downloads, your gallery, a USB drive or any storage app. The app does not ask for permission to read all your files; it only gets the videos you pick.

Picked videos are listed under **Phone videos** on Home for next time. Playback uses Media3 ExoPlayer, which handles common formats (MP4, MKV, WebM; H.264, H.265, VP9, AV1 where the phone supports them). In VR, a click toggles play/pause and the toolbar buttons skip and change volume.

---

## Your laptop's screen in the headset

Watch your laptop's screen on the big VR screen while you type and use the mouse on the laptop as usual. It is view only: the headset shows the screen, the laptop keeps its own keyboard and mouse.

1. Phone and laptop on the same Wi-Fi (or the laptop connected to the phone's hotspot). In the app, open **Laptop** on Home (VR) or **Laptop screen over Wi-Fi** under Tools (phone). It shows an address such as `http://192.168.1.5:8787` and a 4-digit code.
2. On the laptop, open that address in Chrome or Edge. It downloads `jiodive-cast.html`. Open that file (it works from the Downloads folder).
3. Enter the code, press **Share screen**, choose **Entire screen** and tick **Share system audio**.

Video goes straight from the laptop to the phone over your Wi-Fi with WebRTC (up to 1080p at 60 fps, H.264, hardware encoded where the laptop supports it); nothing passes through the internet. Expect a delay of about a tenth of a second: fine for desktop work and video, not for fast games.

**In the headset, press to zoom:** a press doubles the size around the point you look at; press again to zoom out. A whole laptop desktop is small on a phone VR screen, so for reading text also set Windows display scaling to 150–200% (Settings › System › Display) or the Large or Theatre screen preset. The laptop page shows what is being sent (resolution, frame rate, Mbps).

- Netflix, Prime and other protected video playing on the laptop shows black when captured. That is the platform's protection; watch those services in the app instead.
- Android 17 asks once for **local network access** when you open Laptop. Allow it (the prompt cannot show inside the headset, so open Laptop once outside VR). Without it, the laptop times out.
- The phone listens on port 8787 only while the Laptop page is open. Five wrong codes lock it until you open the page again.
- If the phone gets a new Wi-Fi address, download the sender file again from the new address.
- System audio plays from the phone. Mute the laptop if you hear it twice.

---

## About streaming services and DRM

Paid streaming services protect their videos with DRM (Widevine). This app does **not** bypass, strip or weaken DRM, and never will. It uses the phone's normal Android WebView, exactly like any browser.

What that means in practice:

- In **normal mode** these services behave like they do in any Android browser.
- In **VR mode** the page is drawn onto the 3D screen. Video protected at the hardware level can show as **black** there. That is the platform protecting the content as designed, not a bug to work around.
- How each service behaves depends on the service and the phone. The app has a built-in test page: **Home â Tools â DRM / playback test page** shows which protection levels your phone supports.

Your own videos, YouTube and other unprotected video always show in VR.

---

## Lens calibration

Every headset is a little different. If the picture looks doubled, blurry at the edges or curved:

1. In VR open **â**.
2. Adjust **IPD** (distance between your eyes, in mm) until the two images merge comfortably.
3. Adjust **Screen-lens** and **Vertical** until the picture is sharp and centred.
4. Adjust **k1** / **k2** until straight lines at the edges of the screen look straight.

Changes apply at once and are saved as the headset profile.

---

## Build it yourself

You need [JDK 17](https://adoptium.net) and the Android command-line tools with: platform `android-37.1`, build-tools `37.0.0`, NDK `29.0.14206865` and CMake `3.22.1`. **Android Studio is not required.**

```bash
git clone https://github.com/MayankPunghal/vr-full-drive.git
cd vr-full-drive
echo "sdk.dir=/path/to/Android/Sdk" > local.properties
./gradlew assembleDebug            # Windows: gradlew.bat assembleDebug
```

The APK is at `app/build/outputs/apk/debug/app-debug.apk`. Unit tests: `./gradlew testDebugUnitTest`.

On Windows, `.\build.ps1` builds a release APK, installs it on the connected phone and starts it in one command (`.\build.ps1 -Debug -Device emulator-5560` for a debug build on a chosen device).

---

## Automatic releases

Every push to `main` runs [`release.yml`](.github/workflows/release.yml) on GitHub:

1. Runs the unit tests.
2. Builds a signed release APK. The version is `0.1.<build number>`, so every build installs over the previous one.
3. Publishes a GitHub Release (`v0.1.N`) with `jiodive-vr-v0.1.N.apk` attached.

Nothing is manual: push, wait a few minutes, download from Releases.

### Signing key

Android only installs an update over an existing app when both were signed with the same key. The workflow reads the key from four repository secrets (**Settings â Secrets and variables â Actions**):

| Secret | Value |
|---|---|
| `KEYSTORE_BASE64` | The keystore file, base64-encoded |
| `SIGNING_STORE_PASSWORD` | Keystore password |
| `SIGNING_KEY_ALIAS` | Key alias |
| `SIGNING_KEY_PASSWORD` | Key password |

To use your own key in a fork:

```powershell
keytool -genkeypair -v -keystore release.jks -alias jiodive -keyalg RSA -keysize 3072 -validity 36500
[Convert]::ToBase64String([IO.File]::ReadAllBytes("release.jks")) | Set-Clipboard
```

Paste the clipboard into `KEYSTORE_BASE64` and add the other three. For local release builds, put the same values in a `keystore.properties` file in the project root (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`); it is git-ignored. Without a key, release builds fall back to the debug key.

**Back up the keystore and its password.** If they are lost, new versions can no longer install over the old app; you would have to uninstall first (losing logins and settings).

---

## How it works

```
 WebView (the real browser)
     â  drawn into
 Virtual display 1920Ã1080  âââº  SurfaceTexture  âââº  OpenGL: curved screen mesh
     â²                                                     â  Cardboard SDK:
     â  synthetic touch at (u, v)                          â  head tracking, lens
 Gaze ray âââº hit test on the curved screen âââ head pose ââ  distortion, two eyes
```

- One `WebView` moves between the phone layout and a virtual display, so the page, login session and playback carry on across mode switches.
- The virtual display renders into a `SurfaceTexture`, drawn as a curved mesh by OpenGL ES each frame, driven by the display's vsync.
- Clicks: the gaze ray is intersected with the screen (flat or cylinder, unit tested), and a touch is sent to that point.
- The VR toolbar, settings and voice panels are ordinary Android views on the same virtual display, so they are clicked the same way as the page.

```
app/src/main/java/dev/jiodive/vr/
  MainActivity.kt   browser, normal/VR switching, input, playback, phone videos, settings storage
  VrRenderer.kt     OpenGL renderer: curved screen, reticle, gaze hit test
  VrUi.kt           VR toolbar, settings panel, voice panel
  CastServer.kt     laptop casting: LAN connection setup (WebRTC offer/answer), sender page download
  Support.kt        lens profile, high-refresh mode, device diagnostics
app/src/main/assets/ home page and DRM test page
third_party/cardboard/ Google Cardboard SDK (vendored, small patches listed in THIRD_PARTY.md)
.github/workflows/  automatic release
```

More detail, design decisions and test results: [NOTES.md](NOTES.md).

---

## Privacy and safety

- No accounts, no analytics, no tracking, no ads. The app talks only to the sites you open.
- Passwords are never stored or logged by the app, and voice input refuses password fields. Logins happen in normal mode with your keyboard or password manager.
- Web pages get no access to the app; websites cannot call into it.
- Web permission requests are denied, except protected-media (DRM) playback, which is allowed only for the site you opened yourself.
- The microphone is used only while the voice panel is open.
- Laptop casting listens on the local network (port 8787) only while the Laptop page is open, and needs the code shown in the app. Only connection setup passes through it; the video goes directly between laptop and phone.

---

## Status

Built and tested on the Android emulator. **Not yet tested on a real phone and headset.**

- [x] Normal mode browser, VR mode with curved screen, head tracking and gaze clicks
- [x] Toolbar that hides in full-screen video and comes back when you look down
- [x] Screen presets, hold-to-recenter, lens calibration
- [x] Voice search and typing (English India, Hindi)
- [x] Videos from phone storage
- [x] Laptop screen over Wi-Fi (view only)
- [x] Automatic signed releases
- [ ] Real-phone check: frame rate, comfort, heat and battery
- [ ] Real-phone check: each streaming service in VR
- [ ] Good default lens values for JioDive
- [ ] Bluetooth remote / gamepad support

## Troubleshooting

- **The VR picture is tilted or drifting.** Drift is corrected with the phone's compass; if the screen still wanders, calibrate the compass (wave the phone in a figure 8) or look where you want it and hold the headset button for 3 seconds. Keep the phone still for a second when entering VR.
- **The headset button doesn't click.** The button must reach the screen. Check the phone sits fully in the headset; any touch on the screen counts as a click.
- **A streaming video is black in VR but plays in normal mode.** That is DRM protection, see [About streaming services and DRM](#about-streaming-services-and-drm).
- **A site looks like a phone site, or says "use the app".** Tap â® â **Desktop site** (phone) or â â **Desktop/mobile** (VR) for that site.
- **The app closed or VR would not start.** Open the app again: it shows a crash report. Tap **Copy** or **Share** and send it to the developer.
- **Passwords are not offered or saved.** Android Settings â Passwords (or Autofill service): pick Google or your password manager.
- **Voice does nothing.** Allow the microphone in Android settings, and make sure Google's speech service is installed.
- **Android blocks the install.** Allow "install unknown apps" for your browser once. If Play Protect asks, choose **More details â Install anyway**.

## Credits

- [Google Cardboard SDK](https://github.com/googlevr/cardboard) (Apache 2.0) for head tracking, lens distortion and stereo rendering.
- AndroidX, Media3 ExoPlayer, Protocol Buffers. Full list with licences and changes: [THIRD_PARTY.md](THIRD_PARTY.md).

## License

No licence has been chosen yet, so all rights are reserved for now. The third-party code in `third_party/` keeps its own licence.

> JioDive is a trademark of Reliance Jio. Netflix, Prime Video, Crunchyroll, JioHotstar, YouTube and Cardboard are trademarks of their owners. This is an independent personal project, not affiliated with or endorsed by any of them.
