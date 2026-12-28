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
  - illumination-field paper estimation and flat-field correction (320 px analysis);
  - edge-preserving bilateral denoising before contrast;
  - measured Otsu ink/paper anchors and paper-noise-floor coring instead of fixed whitening
    thresholds or hard binary thresholds;
  - Natural colour preservation with blended per-channel/scalar paper fields;
  - Ink Enhanced per-channel minimum ink evidence (blue/black/faint ink) and Pencil Enhanced
    graphite-specific chroma-suppressed path;
  - restrained sharpening and chroma noise smoothing.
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
- Optional dedicated handwritten-line recognition with TrOCR Small Handwritten
  (ONNX Runtime, user-downloaded encoder/decoder with SHA-256 verification, bundled
  tokenizer). Line crops come from ML Kit boxes with a horizontal-projection fallback;
  printed ML Kit stays the default and any missing/failed model falls back to it.
- Offline context-aware recognition review: lexicon/confusion/phrase candidate
  ranking keeps raw OCR, contextual text and user corrections separate, with
  flagged-token review and "Keep raw OCR".
- Advanced Enhancement: stronger classical processing plus an optional DocShadow
  SD7K ONNX model (downloaded only on user request, SHA-256 verified, stored in
  app storage). Model output is reduced to a smooth per-channel paper-field ratio
  so only illumination/colour correction is transferred and strokes still come from
  the source. Results are labeled as model-enhanced or fallback and checked with
  independent stroke-preservation, stroke-precision, ink-area, background-texture and
  paper-tone metrics; failures replace the result with faithful recovery.
- Handwriting-aware text-line detection (illumination-flattened Sauvola threshold,
  ruled-line suppression, component line grouping, two-column order) with a visual
  debug overlay in Text Recognition → Original Image; used for optional TrOCR line crops
  with ML Kit printed boxes as fallback.
- Engineering validation bundle from the Editor menu: original, background-corrected,
  Natural, Ink, Pencil and latest Advanced preserved as aligned PNGs plus metrics.txt and
  a shareable side-by-side comparison sheet.

Core recovery and printed OCR are fully offline. The `INTERNET` permission is used only for
optional model downloads (DocShadow restoration model and TrOCR handwriting model).
The app declares the camera permission and disables cloud backup and device-transfer extraction.

## Package layout

```text
com.inkrest.app
├── data/            DocumentRepository, PDF/OCR/advanced persistence, workers
├── data/local/      Room entities, DAO, database and migrations
├── data/model/      Optional restoration and TrOCR handwriting model manifests/downloaders
├── domain/          Document, version, OCR and advanced-result models
├── engine/          OpenCV faithful pipeline, diagnosis, tuning and codecs
├── engine/ocr/      ML Kit adapter, optional TrOCR ONNX engine, TextLineDetector and tokenizer
├── engine/advanced/ DocShadow ONNX engine and advanced restoration pipeline
├── engine/recognition/ Offline context-aware recognition post-processor + visual evidence
├── engine/quality/  Recovery, detection and text-quality metrics (CER/WER, IoU)
├── engine/validation/ Side-by-side validation sheet composer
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

- Model: DocShadow SD7K (`docshadow_sd7k.onnx`, ONNX opset 12; the exported graph
  accepts dynamic spatial input, so INKREST uses 512×512 when dimensions are
  dynamic and honours fixed graph dimensions otherwise; RGB in `[0,1]`).
- Manifest: `app/src/main/assets/models/docshadow_sd7k.json` (URL, size and
  SHA-256 checksum).
- Download URL: `https://huggingface.co/T8RIN/imagetoolbox-models/resolve/main/scans/docshadow_sd7k.onnx`
- License: MIT. DocShadow by Zinuo Li, Xuhang Chen, Chi-Man Pun and Xiaodong Cun;
  ONNX export by Fabio Milentiansen Sim. License text is bundled in
  `app/src/main/assets/models/LICENSE-DocShadow.txt`.

## Optional handwriting model

- Model: TrOCR Small Handwritten (`Xenova/trocr-small-handwritten`, ONNX quantized
  encoder + decoder, about 61 MB total, RGB 384×384 line crops normalized to `[-1, 1]`).
- Manifest: `app/src/main/assets/models/trocr/manifest.json` with sizes and SHA-256
  checksums for both files; tokenizer is bundled at
  `app/src/main/assets/models/trocr/tokenizer.json`.
- Printed ML Kit remains the default; TrOCR is selected per recognition in the
  Text Recognition screen after the user downloads the model. Model download uses
  the same temporary-file + size/SHA-256 verification pattern as DocShadow.
- License: MIT (Microsoft TrOCR, Xenova ONNX conversion); see
  `app/src/main/assets/models/LICENSE-TrOCR.txt`.

All derived files are new images; the source file is never rewritten.

