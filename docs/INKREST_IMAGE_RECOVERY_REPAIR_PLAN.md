# INKREST Image Recovery Repair Plan

Reflects: uncommitted engineering changes on top of `84a3560`. Runtime verification and
benchmark numbers are pending; no result is claimed from compilation alone.

## 1. Goals and hard constraints

1. The same degraded notebook page must become genuinely easier to read, with paper texture
   and illumination interference reduced without erasing faint ink/pencil.
2. Never remove or hide any existing feature: Faithful Recovery, Natural Ink Enhanced, Pencil
   Enhanced, Advanced Neural Restoration/DocShadow, background correction, PDF/batch, printed
   OCR, optional TrOCR handwriting recognition, text editing/export.
3. Keep neural restoration separate and optional; never disable it as a workaround.
4. Preserve offline-first behavior and originals (immutable files; derived outputs only).
5. Do not use misleading scores (dark-area increase is not stroke preservation).
6. Do not commit or push without authorization; no branch switching.

## 2. Pipeline trace (inputs → outputs)

| Stage | Input | Algorithm / function | Output | Information loss / risk checked |
|---|---|---|---|---|
| Import / decode | Original file | `DocumentRepository.importStream`; `BitmapDecoder.decodeOriented(file, max)` | ARGB_8888 bitmap ≤1600 px with EXIF applied; original file untouched | Exact sampling avoids 4000→1000 px undersampling; orientation applied once |
| Preparation | Source bitmap | `DocumentPreparationEngine.prepare` | Working copy ≤1600 px, no upscaling | Source not mutated; small pages not upscaled |
| Diagnosis | 384 px analysis copy | `DocumentDiagnosisEngine.diagnose` | Conditions (incl. paper texture, bleed-through hint), reliability, recommended variant | Heuristic, not calibrated probability; limited reliability reported |
| Shared background estimate | RGB channels | `OpenCvBackground.estimate` (320 px analysis, close ≤15 px, median, Gaussian, resize, max with channel) + normalize | Illumination-flattened channels / paper field | Clamped ≥ channel; strokes not used in paper field |
| Natural | Normalized colour + blended scalar/per-channel field | `FaithfulRecoveryPipeline.buildNatural` | Colour-preserving clean page | Bilateral before stretch; chroma retained; paper noise cored, not thresholded |
| Ink Enhanced | Normalized RGB channels | `NaturalInkRecoveryEngine.recover` | Ink evidence grayscale/RGB bitmap | Minimum of normalized channels; noise-floor coring; no hard binary blend |
| Pencil Enhanced | RGB | `PencilRecoveryEngine.recover` | Graphite-specific bitmap | Chroma raises coloured marks toward paper; gentler floor for faint pencil |
| Neural correction | Source bitmap + optional DocShadow model | `AdvancedRestorationEngine.restoreWithModel`; `DocShadowOnnxEngine.restore` | Corrected source (illumination field only) → chosen variant | Model strokes/texture cannot enter gain map; fallback to faithful on errors/artifact failure |
| Preview/save/export | Source file + controls/tuning | `renderVariant`, `previewEditedVariant`, `saveEditedVersion`, PDF/export helpers | Derived JPEG/PNG/PDF, saved versions | Same pipeline for preview/save/export; original always available |
| OCR input | Selected candidate file (≤1600 px) | `DocumentRepository.recognizeCandidate` | Raw OCR / contextual text / user text separate | OCR not from low-res preview; visual word evidence uses decoded candidate bitmap |
| Detection | Candidate image | `TextLineDetector.detect` | Line boxes, conservative word regions, ink coverage, ruling count | Debounced detection overlay; fallback to ML Kit proposals if needed |

## 3. Implementation work packages and status

| Package | Changes | Status |
|---|---|---|
| Background separation | New measured paper-noise floor + paper separation LUT; 320 px paper field; CLAHE/bilateral ordering fixed; Natural colour retention | Code written; device validation PENDING |
| Natural / Ink / Pencil | Independent engines; min-of-normalized-channels ink evidence; graphite-specific pencil path; tuning fields still drive controls | Code written; unit mapping tests unchanged; visual benchmark PENDING |
| Degradation-aware diagnosis | Paper texture metric/condition, possible bleed-through hint, tuning updates; manual controls intact | Code written; threshold validation PENDING |
| Neural DocShadow | Paper-field illumination ratio instead of pixel gain map; buffer output read; independent artifact metrics; fallback retained | Code written; on-device inference PENDING |
| Quality validation | Stroke preservation/precision, ink area ratio, background texture/paper-tone changes; misleading "stroke retention 107%" removed from UI | Code + pure unit tests written, not executed |
| Text detection | Handwriting-aware detector with ruling suppression, local threshold, component grouping, column ordering, word boxes; debug overlay | Code written; detector precision/recall honesty PENDING |
| Context OCR | Cross-line sentence support, topic hints, expanded phrases, measured word-blob visual evidence; raw/context/user separation preserved | Code + unit tests written, not executed |
| Engineering validation | Validation bundle PNGs (original, background-corrected, Natural, Ink, Pencil, latest Advanced) + metrics.txt + shareable comparison sheet in Editor menu | Code written; device run PENDING |
| Regression dataset/docs | New failure analysis, background/detection/neural docs, updated context/benchmark/regression docs | Docs written; number measurements PENDING |

## 4. Verification plan (when device/CI available)

1. Build/test/lint in CI (requires commit/push authorization).
2. Run unit tests (pure Kotlin): quality metrics, detection metrics, context correction/codec,
   tokenizer, diagnosis/controls codecs.
3. On device/emulator: import the real notebook page; generate validation sheet; visually
   compare Original / Background-corrected / Natural / Ink / Pencil / Advanced at identical
   dimensions; check thin strokes, punctuation, dots, ruling lines and paper texture.
4. Record all benchmark entries in `docs/INKREST_BENCHMARK_RESULTS.md` (CER/WER vs verified
   transcripts, human readability 1–5, stroke preservation/precision/area, background
   texture/spread change, OCR CER/WER, latency, peak memory). Do not invent numbers.
5. Inspect detection overlay on handwritten pages; report missed/merged lines; tune only with
   measured evidence.
6. Confirm all existing features still work: PDF import/batch/export, printed OCR, TrOCR
   download/fallback, editor previews/saves, share/export.

## 5. Remaining known limitations

- Automatic perspective/page-quad correction is still not applied to ordinary imports;
  original geometry is intentionally preserved so original/recovered comparison stays aligned
  (manual PDF rotate/crop remains).
- DocShadow SD7K is trained for document shadow removal, not faded handwriting/pencil; its
  paper-field contribution may be subtle on pages without shadows and can be rejected by
  artifact checks.
- Context-aware correction remains a lexicon/confusion/phrase heuristic, not a trained
  language model; OOV domain terms (e.g., historical names) stay uncertain unless repeated.
- TrOCR Small Handwritten is optional and line-based; it cannot read whole-page layout or use
  multimodal semantic reasoning; fallback to ML Kit remains and is reported.
- No numeric benchmark results are claimed until device measurements exist.
