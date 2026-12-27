# INKREST Neural Restoration Report

Reflects: uncommitted changes on `9d6c9ef`. No on-device inference benchmark was run in this
session; model quality claims are limited to architecture/reference-code inspection.

## 1. Model audit

| Property | Value |
|---|---|
| Model | DocShadow SD7K (shadow-removal / appearance restoration) |
| Architecture | Frequency-aware U-Net/transformer hybrid with Laplacian pyramid texture module (DocShadow paper/repo) |
| Research source | `CXH-Research/DocShadow-SD7K` (ICCV 2023, MIT license) |
| ONNX export | `fabio-sim/DocShadow-ONNX-TensorRT` v1.0.0 release, opset 12 (MIT license) |
| Downloaded file | `scans/docshadow_sd7k.onnx` via manifest URL in `assets/models/docshadow_sd7k.json` |
| Weight integrity | 120,041,674 bytes; SHA-256 `8c09b9320a0fb3c53806cdf9cb8410b3706c77caed81f4ec1cb0bf2cbd14b049` |
| Runtime | ONNX Runtime Android 1.20.0, CPU |
| Input | `image`, RGB, float32 [0,1], NCHW; reference export is dynamic spatial (trace default 256) |
| Output | `result`, RGB, float32 [0,1], NCHW; clamped to [0,1] then 8-bit |
| Training domain | Document shadow removal (SD7K dataset) — not faded handwriting or pencil recovery |

The model is suitable as an optional **illumination/appearance** aid for shadowed pages. It is
not a dedicated faded-writing or handwriting recognizer; claims that it recovers missing ink
strokes would be unsupported.

## 2. Integration defects and repairs

| Before | Problem | Repair |
|---|---|---|
| Fixed resize to 256×256 | Ignored dynamic ONNX input dimensions, reducing detail; repeated resize call in Advanced engine | `DocShadowOnnxEngine` now inspects `OrtSession.inputInfo` (`TensorInfo.shape`), honours fixed dimensions, otherwise uses 512×512 (multiple of 32, 256–768 clamp) |
| Gain map computed at 256, Gaussian σ=4 | Removed local shadow boundaries | Gain map computed at model output resolution; σ=2.5; gain clamped [0.45, 2.0] |
| Model output only used as low-frequency gain | Strokes never replaced by model (fidelity preserved), but deblur/faded-stroke recovery is limited | Kept source-preserving gain approach explicitly; stronger adaptive classical stages run after correction |
| Artifact checks duplicated in Advanced engine | No shared metric across modes | Shared `RecoveryQualityEvaluator` computes stroke retention, luma difference, contrast std-dev; maps to existing artifact findings/fallback |

## 3. Pipeline guarantee and fallbacks

1. `DocumentRepository.runAdvancedEnhancement` requires the model file READY or uses the
   stronger classical fallback.
2. `AdvancedRestorationEngine.restoreWithModel` computes a faithful baseline first, applies
   the neural gain map to source RGB, runs the selected base variant through the updated
   pipeline with stronger tuning, and checks artifacts against the faithful result.
3. Artifact failure or any model/runtime exception returns the faithful bitmap with a
   fallback reason; `MODEL_RUNTIME_FAILURE` and `MODEL_NOT_INSTALLED` are displayed to the
   user. The original is never modified.
4. Advanced mode remains optional, independent, explicitly labeled (`Model-enhanced`,
   classical fallback, faithful fallback), and the original is one tap away in the UI.

## 4. Validation and remaining limits

- Trace stages available for future benchmark runs: original (persisted), neural input
  (resized source), raw model output (returned bitmap), gain-corrected source, final result.
  Only final advanced results are persisted in Room today; intermediate neural outputs are
  not stored as user-facing assets.
- No tiled inference yet. Dynamic graphs run a single 512×512 pass resized from the working
  source; static 256 graph fallback uses that graph's fixed size.
- No runtime latency/memory numbers measured on device; `docs/INKREST_BENCHMARK_RESULTS.md`
  keeps these explicitly unmeasured.
- Dedicated handwriting HTR is a separate optional feature (TrOCR Small Handwritten ONNX,
  downloaded on request); restoration remains DocShadow-only as described above.
