# INKREST Context-Aware Recognition

Reflects: uncommitted implementation on top of `84a3560`
(`engine/recognition/ContextAwareRecognitionEngine.kt`,
`engine/recognition/VisualWordEvidenceExtractor.kt`,
`engine/ocr/HandwritingRecognitionEngine.kt`, `engine/ocr/TextLineDetector.kt`,
`RecognitionViewModel/RecognitionScreen`).

## 1. Recognition architecture (printed + optional handwriting + context)

```
Selected candidate image (≤1600 px, same file used for preview/OCR)
 ├─ Printed (default): ML Kit Text Recognition v2 (bundled Latin)
 │    → OcrLine text + boxes + line confidence
 └─ Handwriting (optional, TrOCR model READY):
      TextLineDetector (illumination-normalized Sauvola mask, ruling suppression,
      component line grouping, two-column order)
      → per-line crops → TrOCR Small Handwritten ONNX
      → per-line fallback text / whole-engine fallback to ML Kit if unavailable/failed
 → line texts + boxes + line confidence
 → VisualWordEvidenceExtractor (measured word-blob widths from candidate pixels)
 → ContextAwareRecognitionEngine (offline lexical/visual/context heuristic)
 → ContextCorrectionCodec → Room OcrResultEntity
 → RecognitionScreen review, editable correction, export
```

Three outputs remain separate and are never silently overwritten:
- `machineText`: raw output of the selected recognizer (ML Kit or TrOCR);
- `contextualText`: context-aware candidate ranking result (Room v7+);
- `correctedText`: user edit (Room), preferred by `displayText` when non-null.
`correctionsJson` stores flagged token insights (raw, final, status, confidence, visual
plausibility, alternatives, reason). Room migration 6→7 added the two columns; migration 7→8
adds advanced-quality metric columns only.

## 2. ContextAwareRecognitionEngine logic

Input per line: text, bounding box, line confidence, optional `LineVisualEvidence`
(`observedWordWidths` = detected word blob width / line height, and line aspect). The engine
operates on regex word spans and preserves punctuation/casing.

For each word token:

1. **Known word** in the bundled lexicon: never rewritten. If line confidence <0.60 it is
   flagged `UNCERTAIN` for review.
2. **Candidate generation** for unknown tokens:
   - visual confusion substitutions (`rn↔m`, `cl↔d`, `ri↔n`, `vv↔w`, `l↔i/1`, `0↔o`,
     `5↔s`, `8↔b`, `2↔z`, etc.);
   - conservative edit-distance-one candidates restricted to lexicon words.
3. **Visual plausibility**:
   - glyph-width model compares raw/candidate shape width (`1 - |Δwidth|/max`);
   - when the visual extractor produced one word blob per recognized word, pixel-grounded
     region plausibility compares the observed blob width fraction with the candidate's
     calibrated predicted width (calibration = observed total / predicted raw total).
     Combined `0.55 * glyph + 0.45 * region`; if word blobs are unavailable, the glyph model
     is used alone. No pixel evidence is invented.
4. **Context support**:
   - repeated document terms appearing ≥2 times = 1.0;
   - expanded phrase-pair set (letters, meetings, lectures, business/common function bigrams)
     = 1.0;
   - **cross-line sentence carry-over**: if the previous line does not end with `.`, `!`, or
     `?`, the last word of the previous line supports the first word of the current line; if
     the current line does not end a sentence, its last word sees the first word of the next
     line as `next`. Sentence endings break carry-over;
   - adjacent function word = 0.68; both neighbours = 0.56; standalone = 0.35.
5. **Document topic hint**: `classifyDocument` maps keyword counts to letter / academic notes /
   business / medical / general. Category hint words add only a small score bonus (0.04);
   they never override visual or context thresholds by themselves. No words are generated
   from a topic list; candidates must still pass visual + context acceptance.
6. **Acceptance rule**: score ≥0.72, combined visual plausibility ≥0.55, and (context ≥0.65 or
   low confidence <0.50 with visual ≥0.75). Rejected candidates stay as alternatives on an
   `UNCERTAIN` token. Every accepted change is recorded as `CONTEXT_CORRECTED` with raw word,
   final word, alternatives, confidence and reason.
7. **Span-safe replacement**: replacements are applied right-to-left inside each line builder,
   so earlier length changes cannot shift later token positions.

Example from unit tests: raw `tornorrow` with phrase support (`me tomorrow`) and visual
confusion `rn→m` becomes `tomorrow` (`CONTEXT_CORRECTED`); raw remains `tornorrow` in
`machineText`. Tests also cover carry-over from a previous unfinished line, multiple
corrections on one line, and use of `LineVisualEvidence` without altering raw text.

## 3. Printed vs handwriting models

- **Printed model**: bundled ML Kit Text Recognition v2 (`com.google.mlkit:text-recognition:16.0.1`)
  remains the default and fallback; it returns line boxes/text/confidence and is offline.
- **Handwriting model**: optional TrOCR Small Handwritten ONNX quantized
  (`Xenova/trocr-small-handwritten`, base Microsoft TrOCR, MIT): encoder 23,082,942 B and
  decoder 40,159,904 B downloaded only on user action, `.part` + size/SHA-256 verification,
  bundled XLMRoberta/Unigram tokenizer, 384×384 RGB normalized `[-1,1]` line crops, greedy
  decode with eos token 2, max 64 tokens. TrOCR is line-based; the new `TextLineDetector`
  supplies handwriting-suitable line crops (ML Kit proposals only fallback). Missing model,
  failed verification, failed decoding or blank results fall back to ML Kit and are labeled.
- Settings handwriting toggle preselects TrOCR only when the model is READY.

## 4. Traceability and UI

- Recognition screen model card: Printed/Handwriting selector, model status, download/cancel/
  remove, provenance line (`Printed OCR · ML Kit` vs `Handwriting model · TrOCR Small
  Handwritten`), re-recognize prompt when switching.
- Review dialog shows recognizer provenance, raw OCR unchanged, contextual text (if changed),
  flagged tokens with raw→final, alternatives, confidence, reason, and "Keep raw OCR" saves raw
  text as user correction. Edit dialog shows raw OCR separately.
- Original Image tab retains candidate variants, OCR boxes, tap-to-locate, confidence chips,
  and adds **Detect line boxes** debugging overlay (green line/word boxes + summary) driven by
  `DocumentRepository.detectCandidateLines`.
- Visual word-blob widths are computed from the decoded candidate bitmap and passed to the
  context engine; OCR itself never uses low-resolution previews as its only source.

## 5. Why multimodal assistants can sometimes read more

A multimodal assistant can jointly attend to whole-page layout, line grouping, cross-sentence
and paragraph meaning, topic/domain plausibility, and multiple visual clues when choosing a
word. INKREST's offline pipeline is line-based (ML Kit or TrOCR), visual evidence is limited
to measured word width/geometry, and its language knowledge is a small curated lexicon +
phrase/topic heuristics. It does not have a large neural language model or joint image-text
reasoning over the page, so unusual cursive, names and domain terms remain uncertain and are
shown as alternatives rather than invented. This repair improves visual grounding and
cross-line context but does not claim multimodal-level recognition accuracy; no accuracy
percent is claimed without measurements.

## 6. Limitations and unverified items

- Context engine is lexical/geometry-based, not a trained neural language model; out-of-
  vocabulary historical/domain words (e.g., names in a history notebook) remain `UNCERTAIN`
  unless repeated or supported by visual+phrase evidence.
- TrOCR Small Handwritten is trained on a specific handwritten dataset and may not generalize
  to all cursive; runtime accuracy/latency are unmeasured in this session.
- Word-blob visual evidence only applies when blob count matches word count; connected cursive
  falls back to glyph-width plausibility.
- Visual evidence is not persisted in Room (recomputed on each recognition); token insights
  and alternatives are persisted.
- Unit tests cover context correction, multiple same-line edits, cross-line carry-over,
  visual-evidence acceptance, known-word preservation, uncertain OOV and codec round-trip.
  Device OCR/HTR benchmarks and human-reviewed transcripts remain PENDING in
  `docs/INKREST_BENCHMARK_RESULTS.md`.
