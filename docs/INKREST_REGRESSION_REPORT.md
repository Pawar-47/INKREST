# INKREST Regression Report

Reflects: uncommitted engineering changes on top of `9d6c9ef`. **Git rule honored: no commit
or push was made for these changes.**

## 1. Verification state

| Gate | Result | Evidence |
|---|---|---|
| CI on base commit `9d6c9ef` (prior UI work) | PASSED | GitHub Actions `build` job, 3m 12s |
| Build/test/lint on current working tree | **Not run** | Changes are uncommitted and the environment has no local Android/Gradle runner; authorization required to push for CI |
| New unit tests | Written, **not executed** | Pure JVM tests for context engine/codec, quality evaluators and TrOCR tokenizer decode; existing codec/tuning/format tests |
| On-device recovery/OCR benchmark | **Not run** | No Android device/emulator in this environment |

## 2. Impact analysis by changed component

| Change | Callers / affected behavior | Risk | Test coverage |
|---|---|---|---|
| `BitmapDecoder.decodeOriented` exact sampling | Repository recovery/preview/OCR/advanced, PDF prepare preview, diagnostics | Medium-high (memory/resolution; decoder now rounds down exactly) | No existing unit test; static review only |
| `OpenCvBackground` + `OpenCvRecoveryOps` | All three recovery engines, diagnosis-independent | High (image output) | No OpenCV runtime test in CI; pure mapping tests unaffected |
| `FaithfulRecoveryPipeline` rewrite | `recoverDocument`, previews, saved versions, `renderVariant`, advanced baseline | High | No image-output unit test; `RecoveryControlsTest` mapping unchanged |
| `DocShadowOnnxEngine` dynamic input + advanced gain map | Advanced restoration only when model installed | Medium | No runtime ONNX test; fallback paths preserved |
| `RecoveryQualityEvaluator` | Advanced artifact checks, benchmarks | Low-medium | New pure unit tests |
| `ContextAwareRecognitionEngine` + codec | `recognizeCandidate`, OCR display, exports, review dialog | Medium | New unit tests for correction, known words, uncertain OOV, codec |
| Room migration 6→7 (`contextualText`, `correctionsJson` columns) | Existing installed databases upgrading from v6; v7 entity/mappers | Medium | Migration SQL is additive with defaults; no migration instrumentation test run |
| `OcrResultRecord` defaults | Any constructor callers outside repository | Low | Compile surface: only repository mapper/constructors updated; default parameters preserve call sites |
| `RecognitionScreen` UI review dialog/raw/context display | Recognition flow | Low-medium | Compile/static only |
| New asset `assets/nlp/english_lexicon.txt` | Loader at app container creation | Low | Not executed; parser simple line/token loading |
| `TrOcrModelManager` + manifest/tokenizer/license assets | Optional handwriting model download, availability, removal; Recognition UI | Medium | No runtime/unit test (Android assets/network); checksum values verified against HuggingFace LFS metadata |
| `TrOcrTokenizer` | Decodes ids from TrOCR decoder into text | Medium | New pure unit tests for pieces, specials, UTF-8 byte fallback, unknown ids |
| `TrOcrOnnxEngine` + `HandwritingRecognitionEngine` | Optional TrOCR per-line inference on ML Kit boxes / projection fallback; repository falls back to ML Kit | High (runtime inference unverified) | No on-device ONNX execution; static review only |
| `RecognitionViewModel`/`RecognitionScreen` engine selector, download status, provenance | Recognition UX, settings preselect, fallback messaging | Medium | Compile/static only |
| `DocumentRepository.recognizeCandidate(..., engine)` return type `Result<RecognitionOutcome>` | Only caller is `RecognitionViewModel` | Low | Call sites updated; raw/context/user storage unchanged |

## 3. Data and migration safety

Migration `MIGRATION_6_7` only adds two NOT NULL columns with empty-string defaults to
`ocr_results`; existing rows remain readable and map to blank contextual text. Original
documents, recovery versions, diagnosis, advanced results and files are untouched. Raw OCR
is still stored in `machineText`; contextual text and user corrections are separate.

## 4. Feature preservation checklist

- Faithful Recovery / Natural / Pencil Enhanced / Ink Enhanced: all still available and
  independently selectable; original preserved.
- Advanced Neural Restoration: optional, separate, labeled, fallback preserved; model
  manifest/download flow untouched.
- Printed OCR, text editing/export, comparison, PDF batch, library, settings and mockup UI:
  retained; UI extended with review dialog/raw OCR visibility and Printed/Handwriting
  model selector with status/download/provenance. Printed ML Kit remains default and fallback.
- Offline-first: unchanged for core flows; optional TrOCR weights (like DocShadow) are
  downloaded only on explicit user action and run on-device after verification.

## 5. Known limitations / follow-ups

- Runtime validation of OpenCV pipeline outputs, memory on large images and DocShadow 512
  inference latency is pending.
- Dedicated neural handwriting recognition (optional TrOCR Small Handwritten ONNX) is
  integrated in code with verified manifest metadata and ML Kit fallback, but ONNX inference
  has not been executed on a device/emulator; see `docs/INKREST_OCR_HTR_BENCHMARK.md`.
- Automatic perspective correction not applied to general imports; manual PDF rotate/crop
  remains available.
- No numeric benchmark results claimed; see `docs/INKREST_BENCHMARK_RESULTS.md`.
