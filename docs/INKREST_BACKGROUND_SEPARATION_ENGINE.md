# INKREST Background Separation Engine

Reflects: uncommitted implementation in `engine/OpenCvBackground.kt`,
`engine/OpenCvRecoveryOps.kt`, `engine/FaithfulRecoveryPipeline.kt`,
`engine/NaturalInkRecoveryEngine.kt`, `engine/PencilRecoveryEngine.kt`.
No runtime visual measurements have been recorded yet; PENDING values are intentionally not
filled with guesses.

## 1. Design goals

Separate genuine handwriting from paper texture, paper discoloration, illumination gradients,
shadows, stains, bleed-through and sensor noise **without**:
- erasing faint pencil or thin blue ink;
- deleting punctuation, dots or small marks;
- breaking connecting cursive strokes;
- turning paper texture into artificial handwriting;
- creating ringing halos around letters;
- discarding original colour details that distinguish ink/paper.

The engine never simply hard-whitens the page. Every mode keeps a measured tonal response.

## 2. Stage 1 — Illumination / paper field

`OpenCvBackground.estimate(channel, destination)`:
1. Downsample channel with `INTER_AREA` so the longest side is 320 px.
2. Morphological closing with an elliptical kernel sized relative to the analysis image
   (5–15 px; larger than a handwriting stroke at this scale, so writing/ruling is filled into
   the paper field).
3. Median filter 3–7 px removes isolated dark outliers.
4. Wide Gaussian `sigma = longest / 14` (≥3 px) keeps only low-frequency illumination.
5. Resize bilinearly to working resolution and take `max(field, channel)` so flat-field
   division never clips bright paper noise above 255.

`OpenCvBackground.normalize` divides `channel / max(background, 1) * 255`. This removes
notebook shadow gradients and uneven lamp illumination while preserving relative ink darkness.
The original source file is never modified.

Natural mode blends per-channel paper fields with a scalar average field
(`effective = 0.72 * channel_field + 0.28 * scalar_field`) before normalizing. This removes
most coloured shadow cast (the blue-grey right page) while retaining a share of the page's
original colour. Ink and Pencil modes normalize channels independently / use a graphite channel
so paper tint is neutral.

## 3. Stage 2 — Edge-preserving denoise **before** contrast

Bilateral filtering (`OpenCvRecoveryOps.bilateralDenoise`) is applied to the normalized
image/luminance before any tone stretch:
- Ink: diameter from `inkDenoiseDiameter` (3–9), `sigmaColor = 0.30 * inkDenoiseColor`
  (8–26), spatial sigma 1.5–5.
- Pencil: diameter from `pencilDenoiseDiameter`, `sigmaColor = 0.24 * pencilDenoiseSigma`
  (7–22). Gentler than ink so faint graphite survives.
- Natural: diameter 5, sigmaColor 18, spatial 2.5 on Lab L.

Ordering matters: the old pipeline ran CLAHE before denoising, so it amplified grain and then
could not recover it. Now low-amplitude paper grain is smoothed while stronger stroke edges
remain, and only a mild CLAHE (`clip` ≤1.45) runs where used.

## 4. Stage 3 — Measured anchors and paper-noise floor

`OpenCvRecoveryOps.estimateToneAnchors` uses one Otsu split per image:
- ink anchor = mean of dark class if its fraction is within 0.08%–55%;
- paper anchor = mean of bright class if ≥25% of pixels.

`estimatePaperNoiseSigma` measures the high-pass residual (`|image - Gaussian(sigma=2.5)|`) RMS
only on the Otsu bright **paper class**, so stroke edges do not inflate the noise floor. This
is crucial for faint pencil: a floor inflated by ink edges would classify pencil as noise and
erase it.

The noise floor is `max(minFloor, sigma * multiplier)`:
- Natural: multiplier ~1.2–2.2 (cleanup-dependent), min 1.4.
- Ink: multiplier ~1.15–2.9, min 1.6, driven by the cleanup threshold.
- Pencil: multiplier ~1.05–2.5, min 1.3, deliberately lower so very faint graphite survives.

## 5. Stage 4 — Noise-floor paper separation curve

`OpenCvRecoveryOps.separatePaper` builds a 256-entry LUT from the measured paper anchor,
floor, gain and target:
- `d = paperLevel - pixel`
- if `d <= floor`: map to `paperTarget` (paper grain/texture inside the noise floor is cored
  out, not amplified);
- if `d > floor`: `mapped = paperTarget - gain * (d - floor)` (writes stay darker than paper;
  soft anti-aliased edges are preserved because the map is monotonic and continuous);
- pixels brighter than paper compress smoothly to white (`paperTarget -> 255`).

Gain is derived from tuning values and bounded:
- Ink gain combines `inkClaheClip` and emphasis (`60 / inkLow`), capped 2.4.
- Pencil gain uses `pencilClaheClip`, emphasis (`74 / pencilLow`) and adaptive weight, capped
  2.0.
- Natural gain is gentle (~0.9–1.5) to preserve natural appearance; its `paperTarget` is
  247–253 and chroma is preserved.

This is deliberately **not** "make every grey pixel white" and **not** a binary threshold.
The paper target adapts to cleanup tuning; faint strokes above the noise floor stay grey and
anti-aliased.

Final sharpening is mild (`unsharp` amount ≤ ~0.24) after paper separation, so sharpening
cannot amplify paper grain; on flat paper the blur difference is zero, and any bright
overshoot clips to white instead of creating dark halos.

## 6. Mode-specific evidence channels

### Natural (Faithful Recovery)
- RGB channels flat-fielded with blended per-channel/scalar field.
- Convert to Lab; luminance gets mild CLAHE → bilateral → tone anchors → noise-floor
  separation → mild unsharp; a/b chroma is lightly Gaussian-smoothed (sigma 0.9) and merged
  back, preserving ink hue and a little paper tone.
- No global 4.5× stretch; no slope>1 paper shoulder.

### Natural Ink Enhanced
- Each channel normalized by its own paper field.
- Ink evidence = per-pixel **minimum** of normalized R/G/B: blue ink is dark in red; black ink
  is dark in all; coloured paper is near-white in all; ruled blue lines also appear but are
  handled during text detection.
- Mild CLAHE → bilateral → anchors/noise floor → separation LUT. This works for faded blue,
  black, thin/cursive and variable-density ink without hard binarisation.

### Pencil Enhanced
- Luminance + `0.80 * (maxChannel - minChannel)` raises coloured marks toward the paper
  level while neutral graphite stays dark.
- Residual paper field flattened; gentler CLAHE/bilateral/noise floor than ink; no ink tuning
  reuse by arbitrary constants.

### Bleed-through / texture / stains
- Large-scale stains and shadows are removed by the 320 px paper field.
- Medium/high-frequency grain and paper texture are removed by bilateral + noise floor.
- Coloured bleed-through is de-emphasised in pencil mode by chroma addition; neutral ghost
  marks above the floor may remain faint (deliberately not erased, since they can be real
  faint handwriting).

## 7. Sauvola thresholding: where used and why

`OpenCvRecoveryOps.sauvolaLocalThreshold` implements:
```
T = localMean * (1 + k * (localStd / 128 - 1))
T = max(T, localMean - minContrast)
```
using `boxFilter` mean/variance and `Core.compare`. It is used by **text detection** on the
illumination-flattened, bilaterally smoothed page (`k=0.22`, `minContrast=10`) where a local
adaptive mask is needed to find faint handwriting under shadows. It is **not** used as the
recovery tone curve: a binary Sauvola mask can drop ultra-faint graphite or create harsh
edges; recovery uses the continuous noise-floor separation curve instead.

## 8. Preservation safeguards and what to inspect

- Paper field clamped ≥ channel prevents bright-noise clipping.
- Noise floor measured on the paper class, from the image itself (no fixed 232 threshold).
- Minimum channel evidence preserves ink hue rather than forcing one arbitrary channel.
- Colour Natural mode retains chroma; Pencil mode intentionally separates graphite.
- All Mats released in `finally`; working resolution ≤1600 px; no upscaling.
- Engineering validation bundle (Editor ⋯ → Validation sheet) preserves Original,
  Background-corrected, Natural, Ink, Pencil, latest Advanced at equal alignment, plus
  `metrics.txt` with independent stroke/background metrics.

## 9. Status / remaining work

- Implementation is written; **not yet compiled or device-tested** in this session.
- Thresholds (noise-floor multipliers, gains, cleanup mapping, bilateral sigma) were derived
  from measured quantities and control mapping, not tuned to imaginary numbers. They require
  visual review on the real notebook page and synthetic corpus once a device/CI run is allowed.
- No before/after images or benchmark values are claimed here; see
  `docs/INKREST_BENCHMARK_RESULTS.md`.
