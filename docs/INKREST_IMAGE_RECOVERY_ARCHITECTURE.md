# INKREST Image Recovery Architecture

Reflects: uncommitted engineering changes on `9d6c9ef`. This document describes the code as
written now; runtime output quality has not been re-measured on a device in this session.

## Purpose

Make faded ink, weak pencil and degraded page backgrounds more readable without altering
the original file or merging the independent recovery modes. Neural restoration remains an
optional, separately labeled mode.

## Components

| Component | Path / symbol | Responsibility |
|---|---|---|
| Decoder | `image/BitmapDecoder.kt` — `decodeOriented` | EXIF-aware exact working-resolution decode; smallest power-of-two sample kept ≥ target, then exact scale down |
| Preparation | `engine/DocumentPreparationEngine.kt` | Non-mutating working copy sizing (≤1600 px) for recovery |
| Background | `engine/OpenCvBackground.kt` — `estimate`, `normalize` | Downsampled close + median + Gaussian illumination field, clamped ≥ source, flat-field divide |
| Shared ops | `engine/OpenCvRecoveryOps.kt` | Otsu ink anchor, capped adaptive stretch, unsharp, soft LUT whitening, channel scoring, bitmap conversion |
| Natural | `engine/FaithfulRecoveryPipeline.kt` — `buildNatural` | Per-channel flat-field → Lab → CLAHE on L → adaptive ink stretch → mild unsharp → soft whitening; chroma preserved |
| Ink Enhanced | `engine/NaturalInkRecoveryEngine.kt` | Otsu-population channel scoring (red channel for blue ink etc.) → flat-field → CLAHE → bilateral → adaptive stretch → soft whitening |
| Pencil Enhanced | `engine/PencilRecoveryEngine.kt` | Chroma-suppressed graphite channel → flat-field → CLAHE → bilateral → adaptive stretch → Gaussian-softened adaptive threshold blend → soft whitening |
| Neural restoration | `engine/advanced/*` | Optional DocShadow SD7K ONNX gain-map restoration with artifact check and faithful fallback |
| OCR | `engine/ocr/*`, `engine/recognition/*` | Printed: ML Kit line recognition (default). Optional handwriting: TrOCR ONNX per line crop on ML Kit line boxes / projection fallback, with ML Kit fallback. Offline context-aware review with raw/context/user text separation |

## Processing flow

1. `DocumentRepository.importStream` copies the original; nothing in the pipeline rewrites
   it. `diagnoseFile` runs `DocumentDiagnosisEngine` at 256 px for condition hints.
2. `DocumentRepository.recoverDocument` decodes the original through
   `BitmapDecoder.decodeOriented(file, 1600)`, derives `RecoveryTuning` from diagnosis, and
   calls `FaithfulRecoveryPipeline.recover`.
3. The pipeline scales to at most 1600 px without upscaling, splits RGB channels and
   estimates a background field per channel. **All color-channel decisions happen before
   grayscale conversion.**
4. Natural, Ink and Pencil outputs are produced independently (no shared output bitmap).
5. Outputs are saved as JPEG quality 95 under `library/<id>/derived/`; OCR and exports use
   those saved files, not a display thumbnail.

## Processing details and safeguards

- **Background:** downscale to ~192 px longest side, elliptical close (5–9 px), median 3–7 px,
  Gaussian σ ≥ 2.5, bilinear resize up, then element-wise max with the source channel. This
  removes strokes/texture while following illumination gradients, and prevents flat-field
  ratios > 1 clipping.
- **Ink channel scoring:** Otsu foreground on each normalized RGB channel; score =
  `(255 - meanInk) * sqrt(inkFraction)` with foreground fraction bounds 0.05%–60%. This
  prefers channels carrying a dark ink population and rejects blank/noisy channels.
- **Adaptive stretch:** measure mean ink tone (`estimateInkAnchor` via Otsu mask) and map it
  toward configuration target (`inkLow` / `pencilLow` / 52 for natural) with paper anchored
  near white; gain capped at 4.5× so near-blank paper noise is not amplified without bound.
  `RecoveryControls` and diagnosis tuning still move targets deterministically.
- **Soft whitening:** LUT leaves pixels below `threshold - softness` untouched, smoothly
  lifts pixels between that shoulder and the threshold, maps ≥ threshold to 255. This
  replaces the previous binary threshold that erased faint strokes near paper tone.
- **Pencil:** graphite channel = `luma + 0.75 * (maxChannel - minChannel)` so neutral
  graphite stays and colored ink/bleed-through is de-emphasized. Adaptive threshold is
  Gaussian-blurred before blending (`pencilAdaptiveWeight`) to avoid jagged binary strokes.
- **Resolution and rendering:** exact sampling in decoder avoids the confirmed 4000→1000 px
  under-sampling defect. Editor previews (1600 px), OCR candidates (1600 px) and saved outputs
  all use the same saved file per variant; before/after viewer fits both to the same box
  with identical aspect ratio. Advanced mode intentionally caps at 1280 px for memory.
- **Memory:** all OpenCV `Mat`s are released in `finally`; bitmaps produced for previews are
  recycled after encoding. Large documents are processed at ≤1600 px working resolution.

## Geometry and page preparation

Manual rotation and crop correction exists for PDF pages (`applyPageCorrection`) before
recovery. Automatic perspective/page-quad correction is not applied to general imports in
this revision because automatic warping would misalign the original-versus-recovered
comparison and can clip page edges; the original geometry is deliberately preserved. This
remains an open improvement area.

## Recognition architecture

- `DocumentRepository.recognizeCandidate` always runs bundled ML Kit Text Recognition v2
  first. In `PRINTED` mode that result is stored. In `HANDWRITING` mode, if the optional
  TrOCR model is READY, ML Kit line boxes (or a horizontal-projection fallback when boxes are
  missing) become line crops for `TrOcrOnnxEngine` (384×384 RGB normalized to `[-1,1]`,
  greedy decoder, bundled tokenizer). Lines that fail fall back to ML Kit proposal text; if
  the model is missing or no line decodes, the whole result falls back to ML Kit and the UI
  reports why.
- The active engine's raw text is stored in `machineText`; context-aware output and flagged
  tokens are stored separately (`contextualText`, `correctionsJson`, Room v7); user edits
  remain `correctedText`. Provenance (`engine`) is shown in the result and review dialog.
- Optional TrOCR files live under `filesDir/models/trocr/` after size + SHA-256 verification;
  the tokenizer is bundled in `assets/models/trocr/tokenizer.json`. TrOCR inference has not
  been runtime-tested in this environment; see `docs/INKREST_OCR_HTR_BENCHMARK.md`.

## Build, run and tests

- Build: `./gradlew assembleDebug testDebugUnitTest lintDebug` (not run after the uncommitted
  changes in this environment; prior UI commit `9d6c9ef` passed CI).
- Pure unit tests added: context engine, OCR/config codecs, recovery/recognition quality
  metrics, TrOCR tokenizer decode. OpenCV pipeline tests require an Android runtime or an
  instrumented/Robolectric harness and have not been executed here; TrOCR ONNX inference also
  requires an Android runtime and downloaded weights.
