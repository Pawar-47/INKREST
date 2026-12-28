# INKREST Regression Report

Reflects: current uncommitted working tree on top of `84a3560` (CI-passing base).
**Git rule honored: no commit or push was made for these changes.**

## 1. Verification state

| Gate | Result | Evidence |
|---|---|---|
| CI on base commit `84a3560` | PASSED | GitHub Actions build job 161730792010, 2m 10s |
| Current working tree build/test/lint | **Not run** | Uncommitted; no local Android/Gradle runner; authorization required to push for CI |
| New/updated unit tests | Written, **not executed** | Quality metrics (recovery + detection), context engine/codec, tokenizer, diagnosis/controls codecs |
| On-device benchmark / visual review | **Not run** | No Android device/emulator in this environment; no numbers claimed |
| Real notebook page re-process | **Not run** | Original file not available in workspace; screenshots are qualitative evidence only |

## 2. Impact analysis by changed component

| Change | Callers / affected behavior | Risk | Test coverage |
|---|---|---|---|
| `OpenCvBackground` paper field (320 px, larger kernel, strong smooth) | All recovery modes, diagnosis, text detection | High (image output) | No OpenCV runtime test in CI; static review |
| `OpenCvRecoveryOps` rewrite (anchors, noise sigma, noise-floor separation, Sauvola) | Natural/Ink/Pencil, detection | High | Pure tests do not execute OpenCV; device review PENDING |
| `FaithfulRecoveryPipeline` mode rewrites + `backgroundCorrected()` | Recovery, editor preview/save, advanced base, validation bundle | High | Existing controls/config tests unchanged; visual corpus PENDING |
| `NaturalInkRecoveryEngine` per-channel minimum ink evidence | Ink Enhanced, editor/export/batch | High | Device review PENDING |
| `PencilRecoveryEngine` graphite path | Pencil Enhanced, editor/export/batch | High | Device review PENDING |
| `DocumentDiagnosisEngine` new conditions PAPER_TEXTURE, BLEED_THROUGH + 384 px | Diagnosis UI, tuning; Room stores condition names (codec tolerant) | Medium | Existing codec tests still valid; new thresholds unvalidated on device |
| `RecoveryTuning` texture/bleed branches | Recovery parameters; controls mapping unchanged | Low-medium | `RecoveryControlsTest`, `DocumentDiagnosisTest` unchanged expectations |
| `AdvancedRestorationEngine` paper-field correction, classical tuning, artifact logic | Advanced enhancement with/without model | High (runtime inference unverified) | No ONNX runtime test; metrics pure tests |
| `DocShadowOnnxEngine` buffer output decoding | Advanced with model | Medium | No dependency/API change; ONNX runtime unexecuted |
| `RecoveryQualityEvaluator` new metrics + `ArtifactFinding.BACKGROUND_ARTIFACT` | Advanced validation, validation sheet | Medium | New pure unit tests (identical, lost stroke, thickening, background noise) |
| Room v8 migration (`advanced_results` 5 nullable columns) | Upgrading DBs from v7; new advanced results | Medium | Additive nullable columns; no instrumentation migration test run |
| `AdvancedResultEntity`/`AdvancedResultRecord` fields | Repository mapper, Advanced UI summary | Low | Constructor call sites updated (repository/mapper only) |
| `TextLineDetector` new file | Handwriting line proposals, detection debug API | High (runtime CV unverified) | No bitmap/OpenCV unit test; coordinate/order logic static reviewed |
| `HandwritingRecognitionEngine` uses detector primary, ML Kit fallback | Optional TrOCR path | Medium | Fallback logic static reviewed; model unexecuted |
| `TextDetectionResult`/detect API + Recognition overlay toggle | Recognition UI | Low-medium | Compose static review only |
| `VisualWordEvidenceExtractor` + `RecognitionLineInput.visualEvidence` | OCR context ranking when bitmap readable | Medium | Context unit test uses synthetic evidence; extractor Android bitmap unexecuted |
| `ContextAwareRecognitionEngine` carry-over/topic/visual/span fix | Contextual OCR review/export | Medium | Updated unit tests written, not executed |
| `ValidationSheetComposer` + repository `buildValidationSheet` + Editor menu action | New "Validation sheet" sharing action | Medium (memory/Android Canvas unverified) | No unit test; static review |
| `DetectionQualityEvaluator` + new tests | QA harness | Low | Pure unit tests written |
| Docs + synthetic corpus page | Documentation/benchmark plan | Low | Not executed |

## 3. Data and migration safety

- Room versions 6→7 earlier added `contextualText` + `correctionsJson`; new version 7→8 only
  adds five nullable REAL columns to `advanced_results` (`strokePreservation`,
  `strokePrecision`, `inkAreaRatio`, `backgroundTextureChange`, `paperLumaStdChange`).
  Existing rows remain readable with null new metrics and old `strokeRetention`; originals,
  versions, diagnosis, OCR and files are untouched.
- Raw OCR still stored in `machineText`; contextual text and user corrections remain separate.
- Validation bundles are written under `library/<id>/validation/<timestamp>/` with original,
  background-corrected, Natural, Ink, Pencil and latest Advanced PNGs plus `metrics.txt`; they
  are derived files and never overwrite originals.

## 4. Feature preservation checklist

- All three faithful variants remain available and independently selectable; original
  preserved; Pencil Enhanced remains graphite-specific (not ink parameter reuse).
- Advanced Neural Restoration: optional, separate, labeled, checksummed download retained,
  fallback preserved; new metrics replace misleading 107% retention display.
- Document background correction, page/PDF batch, rotation/crop, library, settings, printed
  ML Kit OCR, optional TrOCR download/fallback, text editing/export retained.
- Text detection is added as a new independent stage with visual debug overlay; printed OCR
  default/fallback unchanged.
- Offline-first behavior unchanged: core recovery/printed OCR/detection/context run offline;
  internet only for optional DocShadow/TrOCR downloads.

## 5. Remaining issues / follow-ups

- Runtime validation of OpenCV background/recovery/detection outputs on the real notebook
  page and synthetic corpus is required; no visual or numeric improvement is claimed yet.
- Detection thresholds and ruling-line suppression need real-page tuning after inspecting the
  green debug overlay.
- DocShadow paper-field behavior/latency/memory and TrOCR runtime remain unmeasured.
- Automatic perspective correction is still manual-only for PDFs; ordinary imports preserve
  geometry intentionally.
- Context engine remains lexicon-based; domain names remain uncertain and exposed for review.
- No numeric benchmark results claimed; see `docs/INKREST_BENCHMARK_RESULTS.md`.
