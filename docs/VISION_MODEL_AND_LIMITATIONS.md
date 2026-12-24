# On-Device Screen Vision — Supported Android Versions, Model Bundling & Limitations

## 1. Unified Capture Priority (`ScreenCaptureManager`)

| Android Version | Capture Method | Notes |
|---|---|---|
| **API 34+ (Android 14+)** | `AccessibilityService.takeScreenshotOfWindow()` in Private mode, else `takeScreenshot()` | Local-only, zero disk persistence. |
| **API 30–33 (Android 11–13)** | `AccessibilityService.takeScreenshot()` | Local-only, zero disk persistence. |
| **API 26–29 (Android 8–10)** | `MediaProjection` + `VirtualDisplay` + `ImageReader` via `ScreenCaptureService` | Official Android consent requested once and reused while session is active; foreground service handles rotation, revocation, and cleanup. |
| **Any protected / unavailable window** | Accessibility-only fallback (`SECURE_OR_UNAVAILABLE`) | Never uses `MediaProjection` as a workaround for protected API 30+ windows. |

## 2. `FLAG_SECURE` & `SECURE_OR_UNAVAILABLE` Handling

- Freefall **never** bypasses, disables, or circumvents `FLAG_SECURE` on other apps.
- Capture errors, null frames, or suspiciously uniform black frames are classified via `ScreenProtectionDetector` as `SECURE_OR_UNAVAILABLE` **without claiming every black frame is definitively `FLAG_SECURE`**.
- On `SECURE_OR_UNAVAILABLE`:
  - OCR and LiteRT visual detection are disabled for that turn.
  - The pipeline continues with permitted `AccessibilityNodeInfo` elements only (never reading or logging password values).
  - The UI alerts the user and pauses visual automation until the user completes the manual step and taps **Resume**.
- For Freefall's own window only, developers/users can toggle `FLAG_SECURE` via **Settings → Safety & Privacy → Protect Freefall Window (FLAG_SECURE)**.

## 3. UI Detection Model (`yasirfaizahmed/android_ui_detection_yolov8`)

- **Source:** `https://huggingface.co/yasirfaizahmed/android_ui_detection_yolov8` (`best.pt`, 6.22 MB, YOLOv8n)
- **Card License:** `apache-2.0` *(Note: base model is Ultralytics YOLOv8 `yolov8n.pt`; review Ultralytics AGPL-3.0 / Enterprise licensing before commercial redistribution.)*
- **Input:** `640×640×3` RGB (`NHWC`), `float32`, normalized `[0..1]` with aspect-ratio-preserving letterbox padding (`ImageProcessingManager.packRgbLetterboxFloatTensor`).
- **21 Class Labels:** bundled in `android/app/src/main/assets/android_ui_labels.txt`.
- **Supported Output Tensor Layouts (`VisionDetectionManager`):**
  1. `nms_xyxy_score_cls` — `[1, N, 6]` (`[x1, y1, x2, y2, score, classId]`, normalized `[0..1]` or pixel `[0..inputW/H]`).
  2. `yolov8_raw_transposed` — `[1, 4+C, N]` (default `model.export(format="tflite", imgsz=640)` output: `[1, 25, 8400]` for 21 classes).
  3. `yolov8_raw_row_major` — `[1, N, 4+C]` (`[cx, cy, w, h, class0..class20]`).
- **Auto-Load Priority:**
  1. User-imported `.tflite` (optional override via **Settings → On-Device Screen Vision**).
  2. Bundled asset `android/app/src/main/assets/android_ui_detection_yolov8.tflite` (loaded automatically on startup when present).
  3. Honest `MODEL_MISSING` state (OCR + Accessibility remain fully functional; **no fabricated detections**).

### Generating & Bundling the Real `.tflite` Binary

This build environment blocks outbound connections to `huggingface.co`, so the converted `.tflite` binary could not be downloaded/converted inside this sandbox. Run on any machine with internet access to Hugging Face (or enable the `fetch_ui_detector` option in `.github/workflows/android.yml`):

```bash
pip install ultralytics huggingface_hub tensorflow ai-edge-litert numpy
python3 tools/export_android_ui_detector.py
```

This downloads the real `best.pt`, exports `android_ui_detection_yolov8.tflite`, verifies input/output tensor shapes with a smoke-test inference, and updates `android_ui_labels.txt` and `android_ui_model_info.json`.

## 4. Known Sandbox & Environment Limits

- **No Java, Gradle, or Android SDK** is installed in this sandbox; APK compilation and on-device instrumentation tests must run in Android Studio or `.github/workflows/android.yml`.
- **No `.tflite` weights are committed here** because `huggingface.co` is unreachable from this sandbox and fake/placeholder weights are prohibited.
- **Device verification pending:** API 26–29 `MediaProjection` consent/rotation flows and API 30+/34+ `takeScreenshot` behavior on OEM skins must be verified on real Android hardware or emulators.
