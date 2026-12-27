# INKREST Repair Roadmap

Reflects: uncommitted engineering branch on top of `9d6c9ef`.
Status values: DONE (code written), VERIFIED-STATIC (reviewed, not executed on device),
PENDING-RUNTIME (requires a device/emulator or authorized CI run).

## Stage 0 — Baseline audit
- Output: `docs/INKREST_TECHNICAL_INVESTIGATION.md`.
- Exit condition: every processing stage traced to real symbols; defects separated from
  hypotheses. **DONE** (static).

## Stage 1 — Measurable quality and benchmark fixtures
- Changes: `engine/quality/RecoveryQualityEvaluator`, `engine/quality/TextQualityEvaluator`,
  `tools/benchmark/generate_corpus.py`, `reference_transcripts.json`, benchmark docs.
- Exit condition: CER/WER and image-quality metrics are deterministic and unit-tested; corpus
  generator is reproducible. **DONE (code)**; **PENDING-RUNTIME** for real measurements.

## Stage 2 — Document preparation and rendering
- Changes: exact-resolution decoding in `BitmapDecoder`, `DocumentPreparationEngine`,
  orientation preserved, working copy 1600 px, advanced copy 1280 px documented.
- Exit condition: 4000 px source processed at 1600 px rather than 1000 px; no source
  mutation. **DONE (code)**; runtime verification pending.

## Stage 3 — Background and faithful recovery
- Changes: robust background estimate with median smoothing and brightness clamp;
  illumination-field normalization; adaptive Otsu-anchored luminance stretch in natural
  mode; soft LUT paper whitening.
- Exit condition: faint strokes below the paper shoulder survive; modes remain separate.
  **DONE (code)**; visual corpus verification pending.

## Stage 4 — Natural Ink Enhanced
- Changes: `NaturalInkRecoveryEngine`; Otsu-population channel scoring for blue/black/faint
  ink; adaptive ink anchor rather than fixed 60/215 input thresholds; soft whitening.
- Exit condition: listed as independent mode, can be selected alone; controls mapping
  unchanged. **DONE (code)**.

## Stage 5 — Pencil Enhanced
- Changes: `PencilRecoveryEngine`; chroma-suppressed graphite channel; adaptive stretch;
  blurred adaptive threshold; no hard binary-only output.
- Exit condition: colored marks are de-emphasized in graphite channel; original pipeline
  still keeps pencil mode independent. **DONE (code)**.

## Stage 6 — Optional neural restoration
- Changes: dynamic ONNX input discovery with 512 default (`DocShadowOnnxEngine`);
  higher-resolution gain map (`AdvancedRestorationEngine`); shared artifact metrics;
  fallback preserved; model remains optional and separately labeled.
- Exit condition: model absence/failure falls back; no change to faithful pipeline. **DONE
  (code)**; runtime quality and performance **PENDING-RUNTIME**.

## Stage 7 — Context-aware recognition
- Changes: `ContextAwareRecognitionEngine` + codec + bundled lexicon; database migration
  6→7; repository stores raw OCR, contextual text and flagged tokens separately;
  `RecognitionScreen` review dialog, raw OCR visibility and "Keep raw OCR".
- Exit condition: "tornorrow" → "tomorrow" under phrase+visual evidence; known words are
  not silently rewritten; raw text is preserved; unit tests added. **DONE (code)**.

## Stage 8 — Printed OCR / handwriting direction
- Completed: ML Kit line/box capture retained as default and line-proposal source;
  context-aware review added; candidate comparison across variants remains available.
- Optional dedicated neural HTR: TrOCR Small Handwritten ONNX integration written
  (`TrOcrModelManager`, bundled tokenizer, `TrOcrOnnxEngine`, `HandwritingRecognitionEngine`,
  line-box + projection fallback, ML Kit fallback, Recognition UI selector/download/provenance,
  Settings preselect). Manifest SHA-256 and sizes checked against HuggingFace LFS metadata.
  **DONE (code)**; on-device runtime validation and accuracy/latency benchmark
  **PENDING-RUNTIME**.

## Stage 9 — Regression, verification and release
- Static/unit checks: new pure-Kotlin unit tests added for context engine, quality
  evaluators, TrOCR tokenizer decode; existing tests unchanged. TrOCR ONNX runtime tests
  require a device/emulator.
- **PENDING-RUNTIME / PENDING-AUTH**: build, lint, device benchmark and regression report
  finalization after the user authorizes commit/push for CI and on-device testing.
