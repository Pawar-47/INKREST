# INKREST Context-Aware Recognition

Reflects: uncommitted implementation on `9d6c9ef`.

## 1. Current recognition architecture

```
Document image variant
 → Printed: ML Kit Text Recognition v2 (bundled Latin, default)  [MlKitTextRecognitionEngine]
   OR Handwriting: ML Kit line boxes/projection → TrOCR ONNX per line,
   falling back to ML Kit if model missing/fails                     [HandwritingRecognitionEngine]
 → line texts + bounding boxes + line confidences
 → ContextAwareRecognitionEngine (offline)                          [engine/recognition]
 → ContextCorrectionCodec → Room OcrResultEntity                    [documentId, candidateKey]
 → UI review / editable correction / export                        [RecognitionScreen]
```

Raw OCR text remains in `machineText`. Context-aware output is stored in `contextualText`
with flagged token details in `correctionsJson` (Room migration 6→7 adds both columns).
User edits remain in `correctedText`; `displayText` prefers user correction, then contextual
text, then raw OCR. Three representations are therefore preserved separately.

## 2. Context engine logic (`ContextAwareRecognitionEngine`)

Input is a list of `RecognitionLineInput` (line text, bounding box, line confidence).
Tokenization preserves original character order and punctuation by operating on regex word
spans and replacing only accepted spans in a copy.

For each word token:

1. **Known word:** if lowercase token is in the bundled lexicon, it is not rewritten. If
   line confidence is below 0.60 it is flagged `UNCERTAIN` for review.
2. **Candidate generation** for unknown/low-confidence tokens:
   - visual confusion replacements: `rn↔m`, `cl↔d`, `ri↔n`, `vv↔w`, `l↔i/1`, `0↔o`,
     `5↔s`, `8↔b`, `2↔z`, plus a conservative edit-distance-one generator restricted to
     lexicon words (`generateCandidates`);
   - visual plausibility: glyph-width model compares raw and candidate widths; score =
     `1 - |rawWidth - candWidth| / max(...)`; accepted only when ≥ 0.55 and candidate score
     ≥ 0.72.
3. **Contextual support** (`contextSupport`):
   - repeated document terms (appearing ≥ 2 times) = 1.0;
   - bigram phrase pair from the bundled letter/business/academic phrase set = 1.0;
   - adjacent function word = 0.68;
   - both neighbours present = 0.56; standalone = 0.35.
4. **Acceptance rule:** candidate must meet score, visual plausibility and either context
   support ≥ 0.65 or low confidence (< 0.50) with strong visual plausibility (≥ 0.75).
   A candidate otherwise stays as an alternative on an `UNCERTAIN` token; raw token is never
   overwritten silently.
5. **Document category hint** (letter / academic / business / medical / general) is computed
   from keyword counts and returned in `ContextualRecognitionResult.documentCategory` as
   context metadata, not used to invent words.
6. **Output:** `contextualText`, `TokenInsight` list with token index, raw/final word, status
   (`NORMAL`, `CONTEXT_CORRECTED`, `UNCERTAIN`, `UNREADABLE`), line confidence, visual
   plausibility, alternatives and reason string. `ContextCorrectionCodec` serializes all
   flagged tokens deterministically without JSON dependencies.

Example verified by unit test logic: raw `tornorrow` → candidate `tomorrow` (visual confusion
`rn→m`), visual plausibility ≈0.98, phrase `me tomorrow` supports it → `CONTEXT_CORRECTED`,
raw remains `tornorrow` in `machineText`.

## 3. Traceability and UI

- `RecognitionScreen` shows contextual text with a “Context-aware recognition” badge when it
  differs from raw OCR, and exposes “Review N recognition notes”. The dialog shows raw OCR,
  contextual text, each flagged token (`“raw” → “final”`), alternatives, OCR confidence and
  the reason; a “Keep raw OCR” action saves raw text as the user correction.
- Edit dialog keeps editable final text and displays the raw OCR separately.
- `Original Image` tab retains candidate variant chips, bounding boxes, tap-to-locate (line
  tap switches to the image tab and highlights the raw line region), and per-variant
  confidence/line-count chips after comparison.

## 4. Limitations and unverified items

- Candidate generation is lexicon/confusion based, not a trained language model. Printed
  ML Kit Text Recognition v2 remains the default for printed text. Optional dedicated
  handwriting HTR (TrOCR Small Handwritten ONNX, user-downloaded and SHA-256 verified) is
  integrated in the working tree and operates line-by-line before this context stage; its
  runtime accuracy and latency have not been measured on a device yet. The context engine
  treats the selected recognizer's raw text as input and never claims neural HTR itself.
- ML Kit line boxes/confidence are used; per-symbol or per-word model posteriors are not
  exposed by the current `OcrLine` adapter. Visual plausibility therefore uses line geometry
  plus a glyph-width model, not pixel-level stroke comparison.
- The bundled lexicon (`assets/nlp/english_lexicon.txt`) is a curated offline list, not a
  large frequency corpus; OOV domain terms remain flagged uncertain unless repeated or
  supported by a phrase/function-word neighbour.
- Unit tests cover correction of `tornorrow → tomorrow`, preservation of known words,
  uncertain OOV handling and correction-codec round-trip; runtime OCR accuracy on real
  handwriting has not been measured in this environment.
