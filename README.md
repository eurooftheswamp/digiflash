# DigiFlash

Offline Android app (Kotlin + Jetpack Compose) that recreates a direct-flash digicam look for photos and videos.

## Features
- **100% offline:** Zero `INTERNET` permission. Bundled on-device ML Kit Selfie Segmentation (`.tflite` embedded in APK) with automatic radial center-weighted flash falloff for non-portrait scenes.
- **Photos & Videos:**
  - EXIF-aware full-resolution photo rendering saved to `Pictures/DigiFlash` via `MediaStore`.
  - Hardware-accelerated offline video export via AndroidX Media3 Transformer + custom OpenGL ES 2.0 shader, saved to `Movies/DigiFlash`.
  - In-app CameraX photo & video capture with LED flash and rear/front switch.
- **5 Presets & 6 Sliders:** G7X Flash, Night Out, Warm 2008, Crisp Flash, Red Light; sliders for Flash Pop, Background Falloff, Warmth, Contrast, Vignette, Grain, plus optional classic `'YY MM DD` date stamp and Before/After press-and-hold compare.
- **Built-in Diagnostics:** On-device 6-step self-test (API, permissions, ML Kit model, photo pipeline, H.264/OpenGL encoder, MediaStore) with Copy Report and crash guard.

## Build
```bash
./gradlew testDebugUnitTest
./gradlew assembleRelease
```
