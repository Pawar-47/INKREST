# INKREST Neural Restoration Improvements

Reflects: uncommitted changes to `engine/advanced/AdvancedRestorationEngine.kt`,
`engine/advanced/DocShadowOnnxEngine.kt`, `engine/quality/RecoveryQualityEvaluator.kt`,
`data/DocumentRepository.kt`, Room v8, and `ui/advanced/AdvancedScreen.kt`.
No device inference benchmark was run in this session.

## 1. Model identity and reference verification

| Property | Verified value |
|---|---|
| Model | DocShadow SD7K shadow removal / appearance restoration |
| ONNX file | `docshadow_sd7k.onnx`, 120,041,674 bytes, SHA-256 `8c09b9320a0fb3c53806cdf9cb8410b3706c77caed81f4ec1cb0bf2cbd14b049` |
| Manifest | `app/src/main/assets/models/docshadow_sd7k.json` (license MIT; attribution and `LICENSE-DocShadow.txt` preserved) |
| Reference implementation inspected | `fabio-sim/DocShadow-ONNX-TensorRT` `onnx_runner/docshadow.py`, `infer.py`, `export.py`, README |
| Reference preprocessing | Image resized to inference size (default 512×512; export supports dynamic H×W), RGB, scale `/255`, NCHW float32 `[0,1]` |
| App preprocessing | Same RGB `[0,1]` NCHW conversion; 512×512 default for dynamic graphs, honors fixed graph dimensions; input size discovery via `OrtSession.inputInfo` |
| Reference output interpretation | `result[0]` transposed to HWC RGB; values in `[0,1]` |
| App output interpretation | Reads `OnnxTensor.getFloatBuffer()` using tensor shape `[1,3,H,W]`, clamps to `[0,1]`, converts to ARGB bitmap |
| Runtime | ONNX Runtime Android 1.20.0, CPU; ProGuard keep rules for `ai.onnxruntime.**` |

Preprocessing and output conversion matched the reference; they were not the cause of the
noisy screenshot result. The model itself is trained for **document shadow removal** (SD7K),
not faded handwriting or pencil recovery. It must remain an optional illumination/appearance
aid, separate from faithful recovery, and fall back when it cannot help.

## 2. Defect found in the previous integration

`AdvancedRestorationEngine.applyNeuralGainCorrection` built a pixel-wise gain map:
```
gain = clamp((neuralPixel + 0.02) / (sourcePixel + 0.02), 0.45, 2.0)
gain = GaussianBlur(gain, sigma = 2.5) at 512 px
corrected = sourceFullResolution * upsample(gain)
```
At 512 px, text strokes are tens of pixels tall, so a small Gaussian does not remove
stroke-level model differences. DocShadow's own stroke thickening, grain and patchy output
entered the gain map, producing light/dark blotches and halos across the page (screenshot 3).
Then `strongerTuning` increased CLAHE clips and sharpening, amplifying those artifacts.

## 3. New implementation

### 3.1 Illumination-only paper-field transfer

`applyNeuralPaperCorrection` now:
1. Runs DocShadow at its input resolution to get `neuralSmall` (RGB).
2. Resizes source to the same small resolution.
3. Splits both into R/G/B channels and calls `OpenCvBackground.estimate` on **each** channel
   for both source and neural output, producing smooth paper fields that exclude strokes,
   ruling and grain.
4. Computes a per-channel paper ratio `gain = (neuralPaper + 4) / (sourcePaper + 4)`, clamps
   `[0.55, 2.0]`, Gaussian-blurs the ratio (`sigma = 2.0`), resizes to full source size.
5. Multiplies the full-resolution source channels by the gain and recombines RGB.

Because the ratio compares **paper field to paper field**, model grain/texture/hallucinated
marks cannot be copied into the page; only illumination/shadow and colour-cast normalization
is transferred. Strokes always come from the original source image.

### 3.2 Less aggressive post-processing

`restoreWithModel` applies the selected base variant (`Natural` / `Ink Enhanced` /
`Pencil Enhanced`) with the **same diagnosis/editor tuning** (no stronger CLAHE/sharpening
stack). `restoreClassical` uses a modest `classicalTuning` (small clip/sharpness/target
nudges) and still runs artifact checks against faithful output.

### 3.3 Independent artifact validation (no fake 107% retention)

`RecoveryQualityEvaluator` now derives separate Otsu ink masks from each image and compares
both directions with 1 px positional tolerance. For the faithful baseline and candidate:
- **stroke preservation** = fraction of original ink pixels with candidate ink within 1 px;
- **stroke precision** = fraction of candidate ink pixels supported by original ink within
  1 px (unsupported dark pixels are added grain/artifacts/thickening);
- **ink area ratio** = candidate ink area / original ink area; exposes thickening separately;
- **background texture change** & **paper luma spread change** = relative change measured on
  paper pixels away from strokes (negative = cleaner/more uniform);
- mean absolute luma difference and contrast std-dev for blank/large-change checks.

Artifact decision:
- blank result → `BLANK_RESULT`;
- preservation < 0.80 → `STROKE_LOSS`;
- texture increase >35% or paper spread increase >45% → `BACKGROUND_ARTIFACT` (new finding);
- precision < 0.68, or area ratio >1.50 with precision <0.82 → `DARK_ARTIFACT_INCREASE`;
- mean luma difference >85 → `LARGE_APPEARANCE_CHANGE`;
- otherwise `PASSED`.
If not passed, the faithful result is returned with the finding and metrics; failures are not
hidden. `passed` never implies "readability proven"; it only means the independent checks did
not detect loss/added grain/large change.

### 3.4 Persistence and UI

Room migration 7→8 adds nullable columns to `advanced_results`:
`strokePreservation`, `strokePrecision`, `inkAreaRatio`, `backgroundTextureChange`,
`paperLumaStdChange`. Old rows keep `strokeRetention` and show metrics only when available.
The Advanced screen displays failure/pass status plus separate lines:
- `Stroke preservation X% · Stroke precision Y% · Ink area Z% of original`
- `Paper texture reduced/increased N%` or unchanged
- `Paper tone variation reduced/increased N%` or unchanged

The old "stroke retention 107%" wording is removed from passed results.

## 4. Fallback behavior preserved

- Model missing/invalid → `restoreClassical` (classical fallback) or faithful fallback.
- Runtime/model error → faithful fallback with `MODEL_RUNTIME_FAILURE` message.
- Artifact failure → faithful fallback with the specific finding/message.
- Neural restoration remains labeled (`Model-enhanced`, `Classical fallback`, `Faithful
  fallback`) and the original remains one tap away.
- Model download remains optional and SHA-256 verified; core recovery stays offline.

## 5. Remaining issues / validation required

- DocShadow is not a handwriting/faded-ink model; on pages without shadow the paper-field
  gain may be close to 1.0 (little change) or be rejected by artifact checks. That is honest
  behavior; additional models should be evaluated only with licensing/checksum/runtime
  evidence.
- Tiled high-resolution DocShadow inference is not implemented; the model runs one 512×512
  pass for dynamic graphs (memory/latency bounded). Reference `infer.py` also uses one resized
  pass; no independent latency/number is claimed.
- No on-device inference test exists yet; ONNX Runtime integration must be run on a device
  with the downloaded model. Intermediate neural outputs are not persisted separately by the
  app (only the final advanced result and validation bundle tiles), which is a follow-up if
  engineers need raw model output debugging.
- The new metrics are image measurements, not proof of human readability; OCR/HTR CER/WER and
  human review remain required and are PENDING in `docs/INKREST_BENCHMARK_RESULTS.md`.
