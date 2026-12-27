# INKREST

Native Android document-readability recovery. Import or capture a page, keep the
original untouched, and generate deterministic faithful-recovery variants you can
compare, fine-tune, recognize and share.

## What is implemented

- Native Kotlin + Jetpack Compose app, `minSdk = 26`, `targetSdk = 35`.
- Import JPG, PNG and WebP through the Android Photo Picker, capture pages with
  CameraX, or import PDFs rendered page-by-page with Android `PdfRenderer`.
- Immutable originals under `filesDir/library/<documentId>/original.<ext>`.
- Room library storing document metadata, diagnosis results, recovery versions
  with reproducible processing configurations, OCR results and advanced results.
- Offline OpenCV faithful-recovery pipeline:
  - uneven-illumination estimation and flat-field correction;
  - per-channel analysis to pick the strongest ink channel;
  - local contrast (CLAHE), edge-preserving denoising and restrained sharpening;
  - paper whitening and soft adaptive-threshold blending for pencil.
- Generated variants: **Natural**, **Ink Enhanced**, **Pencil Enhanced**.
- Heuristic document diagnosis (faded writing, pencil, uneven lighting, shadows,
  blur and background noise) shown before recovery; the recommended variant and
  adaptive tuning are derived from detected conditions, with manual override and
  a skip option.
- Recovery editor with calibrated sliders (contrast, background cleanup,
  sharpness, ink/pencil emphasis, recovery intensity) that map deterministically
  to engine parameters, debounced preview regeneration, undo/redo, variant/profile
  switching, saved version history with stored configurations, before/after
  comparison, pinch zoom, pan and share-sheet export.
- PDF pages workspace: rotate/crop before recovery, durable WorkManager batch
  recovery with progress, cancellation and storage checks, and single- or
  multi-page PDF export.
- English printed OCR with bundled ML Kit Text Recognition v2: per-line
  confidence, tap-to-locate bounding boxes, comparison across variants, editable
  transcription kept separate from machine output, and plain-text export.
- Advanced Enhancement: stronger classical processing plus an optional DocShadow
  SD7K ONNX model (downloaded only on user request, SHA-256 verified, stored in
  app storage). Model output is reduced to a low-frequency lighting/colour gain
  map so strokes still come from the source. Results are labeled as
  model-enhanced or fallback, checked for artifacts, and replaced with faithful
  recovery when a check fails or the model cannot run.

Core recovery is fully offline. The `INTERNET` permission is used only for the
optional restoration model download. The app declares the camera permission and
disables cloud backup and device-transfer extraction.

## Package layout

```text
com.inkrest.app
├── data/            DocumentRepository, PDF/OCR/advanced persistence, workers
├── data/local/      Room entities, DAO, database and migrations
├── data/model/      Optional restoration model manifest and downloader
├── domain/          Document, version, OCR and advanced-result models
├── engine/          OpenCV faithful pipeline, diagnosis, tuning and codecs
├── engine/ocr/      ML Kit Text Recognition v2 adapter
├── engine/advanced/ DocShadow ONNX engine and advanced restoration pipeline
├── image/           EXIF-aware bitmap decoding
└── ui/              theme, home, diagnosis, capture, editor, PDF batch,
                     page prepare, recognition and advanced screens
```

## Build and test

From the repository root on a machine with JDK 17 and the Android SDK:

```bash
./gradlew assembleDebug
./gradlew testDebugUnitTest
./gradlew lintDebug
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

## Optional restoration model

- Model: DocShadow SD7K (`docshadow_sd7k.onnx`, ONNX opset 12, 1×3×256×256 RGB
  input in `[0,1]`, 1×3×256×256 RGB output in `[0,1]`).
- Manifest: `app/src/main/assets/models/docshadow_sd7k.json` (URL, size and
  SHA-256 checksum).
- Download URL: `https://huggingface.co/T8RIN/imagetoolbox-models/resolve/main/scans/docshadow_sd7k.onnx`
- License: MIT. DocShadow by Zinuo Li, Xuhang Chen, Chi-Man Pun and Xiaodong Cun;
  ONNX export by Fabio Milentiansen Sim. License text is bundled in
  `app/src/main/assets/models/LICENSE-DocShadow.txt`.

All derived files are new images; the source file is never rewritten.

