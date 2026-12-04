# Third-party code

| Component | Where | Licence | What we use | Changes |
|---|---|---|---|---|
| Google Cardboard SDK v1.36.0 (`github.com/googlevr/cardboard`, commit `8bd424d`, 7 Oct 2026) | `third_party/cardboard/` (`sdk/`, `java_api/`, `proto/`, `third_party/unity_plugin_api/`, `LICENSE`) | Apache 2.0 (see `third_party/cardboard/LICENSE`; the Unity plugin headers in `third_party/unity_plugin_api/` carry their own notice in that file) | Head tracking, lens distortion, stereo rendering, viewer-profile storage, Java renderer API (`CardboardView`) | `sdk/build.gradle`: proto path made relative to the module, ABIs set to `arm64-v8a` + `x86_64` (emulator). `sdk/CMakeLists.txt`: appended a block that also builds the `java_api` JNI bridge (`libcardboard_sdk_jni.so`) and sets 16 KB page alignment. `sdk/sdk.xcodeproj` removed (iOS only). |
| AndroidX AppCompat, AndroidX WebKit | Maven (Gradle dependency) | Apache 2.0 | UI base classes, `WebViewAssetLoader` | none |
| AndroidX Media3 ExoPlayer + UI 1.11.1 | Maven | Apache 2.0 | Playing videos from phone storage | none |
| Protocol Buffers Java Lite 3.19.4 | Maven | BSD-3-Clause | Building the manual viewer profile | none |
| JUnit 4.13.2 (tests only) | Maven | EPL 1.0 | Unit test of the gaze hit-test | none |

Notes
- "Cardboard" is a Google trademark. The app is not named or branded as Cardboard.
- Projects studied for ideas only, no code copied: Wolvic, TLabWebView, VR2DAppLauncher, virtual-screen-in-cardboard-for-android, phoenix-xr (all rights reserved: nothing taken), googlevr/wwgc.
- Sample media linked from the test page (not bundled): Big Buck Bunny clip from test-videos.co.uk (CC BY 3.0, Blender Foundation); Shaka Player and Bitmovin public DRM demo pages.
