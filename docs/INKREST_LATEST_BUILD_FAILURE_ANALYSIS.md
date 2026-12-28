# INKREST Latest Build Failure Analysis

Reflects: working tree after `84a3560` (latest CI-passing commit) plus the current uncommitted
repair work. Evidence: the three supplied screenshots of a real handwritten notebook
(`Original / Enhanced`, `Recovery Result`, and `Model-enhanced · DocShadow` with
`Artefact check passed · stroke retention 107%`), plus static inspection of the code paths
that produced them.

No claim in this document is a measured accuracy improvement. The current working tree has
not been compiled or run on a device/emulator in this session; all runtime numbers remain
marked PENDING in `docs/INKREST_BENCHMARK_RESULTS.md`.

## 1. What the screenshots actually show

1. **Original / Enhanced**: the right notebook page is in shadow and has a blue-grey cast;
   paper texture and notebook ruling remain visible; faint blue/black handwriting is present.
   The enhanced output still has a mottled grey background on the right page and thicker,
   harsher dark strokes. Background separation did not separate paper from writing.
2. **Recovery Result**: the enhanced page is noisier and less natural than the original:
   uneven grain remains, strokes look thickened/irregular in places, and illumination is not
   flattened uniformly.
3. **Model-enhanced · DocShadow**: the neural result contains blotchy light/dark background
   patches and grain; the UI claims `stroke retention 107%` as a passed artifact check.

These are **failure observations**, not design preferences. The original document image itself
was not available as a file; screenshots of the application display were not used as
quantitative test inputs.

## 2. Confirmed defects in the previous implementation

### 2.1 Paper whitening amplified grain instead of suppressing it

`OpenCvRecoveryOps.buildWhiteningLut` (before this repair) mapped
`[threshold - softness, threshold] -> [start, 255]` linearly. With `threshold = 232` and
`softness = 28`, the slope was `(255 - 204) / (232 - 204) = 1.82`. A linear map with slope > 1
*increases* local contrast of paper texture in that range, while pixels below `start` remained
untouched grey noise. `naturalWhitenThreshold = 248` with softness 20 starts at 228, leaving
most paper grain below the shoulder untouched. So the whitening stage was not a texture
suppressor and could make the paper grain harsher.

### 2.2 Tone stretch and CLAHE operated on unsmoothed noise

- `adaptiveStretch` used a global gain `(255 - target) / (paper - anchor)` capped at 4.5. When
  faded ink sits close to paper tone, the denominator is small and the whole mid-tone paper
  noise is stretched by up to 4.5x.
- CLAHE (`clipLimit` 2.6 / 3.0, 8×8 tiles) ran **before** denoising on the normalized page.
  Local CLAHE histogram equalisation amplifies low-amplitude paper texture and shadows into
  visible blotches; bilateral denoising afterwards cannot restore the flattened grain.
- Bilateral filtering used large `sigmaColor` (45-80). That treats faint strokes and paper
  grain as the same range and can soften/erase weak strokes while leaving low-frequency
  mottling; the adaptive threshold blend then creates hard/thickened stroke edges and halos.

### 2.3 Ink channel selection was not robust on shadowed paper

`NaturalInkRecoveryEngine.selectChannelIndex` chose one channel by
`(255 - meanInk) * sqrt(fraction)` of the Otsu foreground of each normalized channel. On a
shadowed notebook page with blue ink, ruled lines, and no coloured writing population, the
score can be driven by shadowed/noisy pixels or notebook ruling rather than ink identity.
Single-channel grayscale then discards cross-channel evidence that separates coloured ink from
neutral paper texture. Pencil mode added `0.75 * chroma` to luminance but still ran the same
un-smoothed global stretch / binary-blend chain and did not adapt its noise floor to the
measured paper grain.

### 2.4 Fixed thresholds ignored paper tone

Ink/pencil whitening used fixed thresholds `232`/`230` and fixed stretch targets regardless of
the actual paper level of a dark phone photo. A normalized shadowed page may have paper values
far from those constants, so the whitening stage either did nothing or cut into faint strokes.
The diagnosis resolution was 256 px, too coarse for reliable paper-noise/texture measurement.

### 2.5 Neural DocShadow gain map imported stroke and model artifacts

The preprocessing itself matches the reference export (verified against
`fabio-sim/DocShadow-ONNX-TensorRT` `onnx_runner/docshadow.py` and `infer.py`: RGB float32
`[0,1]`, NCHW, dynamic spatial size, output `result` interpreted as RGB `[0,1]`). The problem
was how the model output was used:

- `AdvancedRestorationEngine.applyNeuralGainCorrection` computed a **per-pixel** gain
  `(neural + 0.02) / (source + 0.02)` at model resolution, clamped `[0.45, 2.0]`, blurred with
  only `sigma = 2.5` at 512 px, and multiplied it into the full-resolution source.
- At 512 px, handwriting strokes are tens of pixels high. A small Gaussian does not remove
  stroke-level differences, so DocShadow's own stroke thickening/removal and output grain
  entered the gain map and produced dark/light blotches and halos around writing.
- The corrected source was then passed through `strongerTuning`, which raised CLAHE clips and
  sharpening again, amplifying the imported artifacts.
- Artifact validation compared the neural candidate with the faithful candidate only by
  `strokeRetention = darkPixels(candidate) / darkPixels(reference)` with a fixed luma `< 120`
  on a 192×192 thumbnail. Any extra dark pixels from grain, thickening or background
  contamination moved the ratio to 107% and were reported as "passed".

### 2.6 The 107% metric was not a stroke-preservation metric

`RecoveryQualityEvaluator.strokeRetention` was literally:

```
candidateDarkPixels / referenceDarkPixels
```

where "dark" meant luma below a constant 120. A value of 1.07 means 7% more dark pixels; it
does not show that original strokes survived, nor that the extra pixels are not paper grain,
thickened edges or artificial marks. Reporting it as "stroke retention 107%" was misleading.

### 2.7 Text detection was driven by a printed-text detector

In handwriting mode, `HandwritingRecognitionEngine` used ML Kit's printed Latin line boxes as
the primary line proposals, with a fallback based on global percentile dark-row projection.
ML Kit printed detection can miss or merge faint cursive; the fallback treated ruled notebook
lines, right-page shadows and dark page edges as ink rows, producing merged/missing line boxes
and poor TrOCR crops. There was no ruling-line suppression, no illumination-normalized local
threshold, no two-column ordering, and no UI overlay to inspect detected line boxes before OCR.

### 2.8 Context-aware recognition had no pixel evidence or paragraph carry-over

`ContextAwareRecognitionEngine` ranked candidates only with a glyph-width model plus same-line
bigrams and repeated terms. It did not use measured word regions from the actual candidate
image, did not carry sentence context across line breaks, and had no document-topic weighting.
The context engine is an offline lexical/geometry heuristic, not a language model; TrOCR is
optional and line-based. Multimodal assistants can exploit whole-page layout, cross-line
language context and multi-hypothesis visual reasoning, which a line-by-line OCR plus small
lexicon lacked.

## 3. Fixes implemented in this working tree

| Area | Files | Change |
|---|---|---|
| Illumination/paper field | `engine/OpenCvBackground.kt` | Analysis scale 192→320 px, larger closing kernel (≤15 px), stronger smoothing, still clamped ≥ channel |
| Shared tone engine | `engine/OpenCvRecoveryOps.kt` | Measured Otsu ink + paper anchors; Otsu-masked paper-noise sigma estimate; edge-preserving bilateral before tone mapping; noise-floor **paper separation LUT** (coring below measured floor, linear stroke gain above floor, smooth compression above paper); Sauvola local threshold with minimum-contrast guard for detection |
| Natural | `engine/FaithfulRecoveryPipeline.kt` | Blend per-channel and scalar paper fields (removes most colour shadow cast while retaining page colour); smooth luminance bilaterally before anchors; separate paper with measured noise floor; preserve chroma; no 4.5× stretch or noisy shoulder LUT; added `backgroundCorrected()` intermediate |
| Ink Enhanced | `engine/NaturalInkRecoveryEngine.kt` | Per-channel normalized **minimum** ink evidence (supports blue/black/faint ink, rejects paper tint); mild CLAHE → bilateral → measured noise-floor coring → contrast gain based on tuning; soft edges preserved |
| Pencil Enhanced | `engine/PencilRecoveryEngine.kt` | Graphite channel with chroma suppression; gentler denoise/noise floor than ink; separate tuning path (not ink with changed constants); soft paper coring |
| Diagnosis | `engine/DocumentDiagnosisEngine.kt`, `DocumentDiagnosis.kt`, `RecoveryTuning.kt`, `DiagnosisScreen.kt` | 384 px analysis; paper-texture metric/condition; conservative possible bleed-through hint; tuning updates for texture/bleed; existing conditions/controls preserved |
| Neural restoration | `engine/advanced/DocShadowOnnxEngine.kt`, `AdvancedRestorationEngine.kt` | Faster buffer-based ONNX output read; illumination-only per-channel **paper-field ratio** from DocShadow instead of pixel gain map; same tuning after correction; new artifact metrics incl. background texture; fallback preserved |
| Detection | `engine/ocr/TextLineDetector.kt`, `HandwritingRecognitionEngine.kt` | Independent handwriting line detector: flat-field, Sauvola threshold, horizontal/vertical ruling suppression, component line grouping with punctuation attachment, two-column reading order, conservative word regions; ML Kit proposals only as fallback; visual debug overlay in Recognition → Original Image |
| OCR context | `engine/recognition/ContextAwareRecognitionEngine.kt`, `VisualWordEvidenceExtractor.kt`, `DocumentRepository.kt` | Cross-line sentence carry-over, topic hints, expanded phrase pairs, pixel-grounded word-blob width evidence; raw/context/user separation unchanged |
| Metrics | `engine/quality/RecoveryQualityEvaluator.kt`, `DetectionQualityEvaluator.kt` | Independent Otsu ink masks both directions with 1 px tolerance: stroke preservation, stroke precision, ink area ratio, background texture change, paper tone spread change, contrast/luma change; no dark-pixel ratio claimed as retention; detection precision/recall/F1 evaluator |
| UI/diagnostics | `RecognitionScreen.kt`, `AdvancedScreen.kt`, `EditorScreen.kt`, Room v8 | Detection overlay toggle + summary; advanced metrics displayed separately; validation sheet export (original, background-corrected, Natural, Ink, Pencil, latest Advanced) saved as PNG bundle + metrics.txt and sharable JPEG; migration 7→8 for metric columns |

## 4. Feature preservation

All existing modes and features remain: Faithful Recovery/Natural/Ink/Pencil, Pencil Enhanced
as a separate graphite path, Advanced neural restoration (DocShadow optional, separate,
labeled, with faithful fallback), background correction, page/PDF batch, printed OCR, optional
TrOCR handwriting recognition, raw/context/user text editing, export. No feature was disabled
or merged into a single algorithm.

## 5. What is not yet verified

- The current working tree has not been compiled, linted or unit-tested after these changes
  (no local Gradle runner; changes are uncommitted per instruction). The previous commit
  `84a3560` passed CI build/tests/lint.
- The notebook page has not been re-processed on a device with these changes; readability
  improvement and all benchmark numbers are PENDING.
- DocShadow paper-field correction and the new line detector have not been runtime-validated
  against real notebook photos in this environment.

See `docs/INKREST_IMAGE_RECOVERY_REPAIR_PLAN.md`, `docs/INKREST_BACKGROUND_SEPARATION_ENGINE.md`,
`docs/INKREST_TEXT_DETECTION_INVESTIGATION.md`,
`docs/INKREST_NEURAL_RESTORATION_IMPROVEMENTS.md`, `docs/INKREST_BENCHMARK_RESULTS.md`.
