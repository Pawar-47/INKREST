# INKREST Text Detection Investigation

Reflects: uncommitted implementation in `engine/ocr/TextLineDetector.kt`,
`engine/ocr/HandwritingRecognitionEngine.kt`, `engine/quality/DetectionQualityEvaluator.kt`,
`ui/recognition/RecognitionScreen.kt`, `RecognitionViewModel.kt`, `DocumentRepository.kt`.
Detection accuracy on the supplied notebook has not been measured on a device in this session.

## 1. Detection vs recognition

Detection answers *where* text lines exist; OCR/HTR answers *what the text says*. The previous
handwriting path conflated them: it used ML Kit Text Recognition v2 line boxes (printed-text
model) as the primary TrOCR line proposals, and its projection fallback thresholded dark row
counts from global 5%/90% luma percentiles.

Confirmed problems with that approach on the supplied notebook:
1. **Printed detector for handwriting**: ML Kit's Latin text model can merge faint cursive
   lines, miss lines under shadows, or return boxes around ruling/background.
2. **Ruling mistaken for text**: notebook horizontal ruled lines and the red/blue vertical
   margin line form long dark rows/columns; global percentile projection sees them as text
   bands or merges adjacent lines through them.
3. **Shadows / uneven illumination**: global thresholds treat the shaded right page
   differently from the bright left page, so faint right-page lines are missed and background
   texture is detected as strokes.
4. **No ordering for spreads**: a two-page notebook spread was sorted by top/left, mixing
   left/right page lines instead of reading each column.
5. **No debug visibility**: boxes were only shown after recognition; engineers could not see
   whether a missing OCR line was a detector failure or a recognizer failure.

## 2. New detector architecture (`TextLineDetector`)

Runs on the selected candidate bitmap (written by `BitmapDecoder` at up to 1600 px, EXIF
applied). To bound memory/time, detection works on a copy scaled to longest side ≤1280 px,
then all boxes are mapped back to original bitmap coordinates. Coordinates therefore match:
original file, recovered candidate file, OCR input decode, and preview overlay (same aspect
ratio; overlay scales by reported detection image dimensions).

Stages:
1. **Illumination normalization**: RGB→gray; `OpenCvBackground.estimate` + `normalize` flattens
   notebook shadows and lamp gradients.
2. **Edge-preserving denoise**: bilateral filter (d=5, sigmaColor=16, sigmaSpace=2.5) suppresses
   paper grain before thresholding.
3. **Local threshold**: `OpenCvRecoveryOps.sauvolaLocalThreshold` with window radius
   `max(11, min(w,h)/45)`, `k=0.22`, `minContrast=10`. Sauvola adapts to local mean/std; the
   minimum contrast guard prevents tiny local std on blank paper from producing a threshold
   far below the paper, which would otherwise pick up grain.
4. **Ruling-line suppression**: directional morphological openings:
   - horizontal opening kernel `1 × max(40, width/6)` finds long continuous ruled lines;
   - vertical opening kernel `max(40, height/6) × 1` finds margin/spine lines;
   - the union is subtracted from the ink mask. Red/blue ruled lines disappear; handwriting
     strokes too short to survive a 200+ px opening remain. Where writing crosses a ruled
     line, only the thin line pixels are removed.
5. **Component grouping into lines**:
   - ink mask is dilated horizontally (`max(9, width/110) × 3` px) to join letters/words;
   - `connectedComponentsWithStats` extracts bounding boxes, discarding tiny specks, giant
     page/desk components, and excessively tall components;
   - boxes are merged into line groups when they overlap vertically (≥28% of smaller height)
     and are within ~1.7 line-heights horizontally, or are small punctuation/dot attachments
     near an existing line; repeated passes close remaining word gaps;
   - final filters: width ≥8, height ≥6, height ≤22% image height, avoid narrow vertical
     fragments (width/height ≥0.30).
6. **Reading order**: if at least two boxes lie wholly on the left page and two wholly on the
   right page around the image center (within gutter tolerances), the spread is ordered left
   page top-to-bottom, then right page top-to-bottom; otherwise boxes are sorted top-to-bottom
   then left-to-right. Any gutter-crossing box is retained.
7. **Word regions**: vertical projection gap segmentation inside each line box
   (gap > 0.28 × line height breaks a word). This is deliberately conservative: connected
   cursive may yield one word blob; it never fabricates boundaries. Word regions are used for
   debug display and optional word-width visual evidence in context-aware recognition.

## 3. Integration with OCR / HTR

- Handwriting mode (`HandwritingRecognitionEngine`): `TextLineDetector` results are the
  **primary** line proposals for TrOCR. ML Kit printed line boxes are only a fallback when the
  detector returns nothing. Each crop is padded (35% of height horizontally, 12% vertically)
  before TrOCR's 384×384 preprocessing.
- Printed mode: ML Kit Text Recognition v2 remains unchanged and default; the detector is also
  available for inspection/validation and can be run on any candidate.
- If TrOCR is unavailable/fails, the existing fallback to ML Kit output and user message are
  preserved.
- Detector output coordinates are relative to the same candidate bitmap used for OCR, so
  line boxes and recognized text remain aligned.

## 4. Visual debugging mode

Recognition screen → `Original Image` tab:
- `Detect line boxes` pill runs `DocumentRepository.detectCandidateLines` on the selected
  candidate (original or recovered variant);
- green rectangles overlay **detected line regions** (thick) and conservative **word regions**
  (thin, when separated); existing blue OCR boxes remain available for comparison;
- summary shows `Detected N lines · ink X% · ruling px suppressed Y`, or `Detecting…` /
  failure message;
- overlay recomputes when switching candidate while enabled; detection is never silently
  reused across candidates.
- `Detect again` allows re-running after changes.

This makes it possible to distinguish detector misses/merges from recognizer errors during
engineering verification without redrawing the app UI.

## 5. Detection quality metrics (QA)

`engine/quality/DetectionQualityEvaluator.kt` (pure Kotlin, unit-tested) computes precision,
recall, F1 and IoU matching against reference line boxes with greedy best-IoU matching at
threshold 0.5. Duplicate overlapping predictions count as false positives, so inflated
overlapping boxes are penalized. Intended for benchmark runs on a device/emulator with
human-annotated reference boxes; no detection percentages are claimed here yet.

## 6. Known limitations

- Curved/perspective notebook lines: line grouping produces bounding boxes; mild curvature is
  included in the crop but strong page warp is not rectified (no automatic perspective
  correction in ordinary imports).
- Fully connected cursive may not produce separate word regions; line-level grouping still
  works because horizontal dilation joins strokes.
- A long continuous pen underline (>1/6 page width) can be suppressed like a ruled line; this
  is a documented trade-off to avoid notebook ruling polluting line boxes.
- Detection thresholds require visual validation on the real notebook page and synthetic
  corpus once a device build is run; no measured precision/recall is reported yet.
- Reference box annotations for the supplied notebook photos are not available as a file in
  this workspace; app screenshots were not used as quantitative input images.
