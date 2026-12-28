# INKREST OCR / HTR Benchmark

Reflects: uncommitted changes on `9d6c9ef`. **No numeric accuracy or latency measurements are
reported here because no device/emulator or authorized CI run was available in this session.**
The harness and metric definitions are implemented/reproducible; measured results belong in
`docs/INKREST_BENCHMARK_RESULTS.md` after execution.

## 1. Engines evaluated in the codebase

| Task | Engine in app | Status | Notes |
|---|---|---|---|
| Printed English OCR | ML Kit Text Recognition v2 (bundled Latin, `com.google.mlkit:text-recognition:16.0.1`) | Implemented, default engine, unchanged | Line text, bounding boxes, line confidence |
| Handwritten-line HTR (optional) | TrOCR Small Handwritten ONNX quantized (`Xenova/trocr-small-handwritten`, MIT) + bundled XLMRoberta/Unigram tokenizer | **Implemented in code, runtime-unverified** | User-downloaded encoder (23,082,942 B) + decoder (40,159,904 B), SHA-256 verified, ONNX Runtime Android 1.20.0; 384×384 line crops; greedy decode; falls back to ML Kit |
| Context-aware review | `ContextAwareRecognitionEngine` (offline lexicon/phrase/geometry heuristic) | Implemented in this working tree | Raw/context/user separation, alternatives, reviewable tokens |
| Handwriting-specific HTR weights bundled | none | Optional download | Tokenizer is the only TrOCR asset in the APK; ONNX weights are not committed |

## 2. Candidate inputs for OCR

The original and recovered variants are all available as OCR candidates on the
`Original Image` tab (`RecognitionScreen`), and `RecognitionViewModel.compareAllVariants`
runs ML Kit on original, Natural, Ink Enhanced and Pencil Enhanced, storing per-variant
results. The default automatic recognition uses the diagnosis-preferred recovered variant
or Ink Enhanced. The app does **not** assume the whitest image is best; benchmark runs must
measure CER/WER per candidate.

## 3. Metrics and harness

`app/src/main/java/com/inkrest/app/engine/quality/TextQualityEvaluator.kt`:
- normalizes case/whitespace only (punctuation remains in strings);
- CER = Levenshtein character edits / reference character length (including spaces);
- WER = Levenshtein word edits / reference word count;
- returns reference lengths and raw edit count for auditability.
Pure unit tests: `TextQualityEvaluatorTest` (identical transcripts, word/character error
case, missing words).

Image-quality metrics: `RecoveryQualityEvaluator` (dark-pixel ratios, stroke retention,
mean absolute luma difference, contrast standard deviation) are used by advanced artifact
checks and are intended for benchmark reporting alongside human readability review.

## 4. Reproducible corpus

`tools/benchmark/generate_corpus.py` + `reference_transcripts.json` generate eleven
deterministic synthetic degraded pages (seed 4701): faded blue ink, faded black ink, light
pencil, cursive notes, strong shadow, shadow+noise, bleed-through, blurred low-res print,
yellowed printed, perspective photo, and a ruled notebook page with shadow/uneven lighting.
This is a synthetic regression corpus, not a substitute for real handwriting validation;
the real handwritten notebook original image and verified transcript should be added when
available (app screenshots are not quantitative input files).

## 5. Execution procedure (when device/CI is available)

1. Generate corpus (`python3 tools/benchmark/generate_corpus.py`) or add real pages.
2. For each page and each input candidate (original, Natural, Ink Enhanced, Pencil Enhanced):
   run recovery/OCR on-device, export the text and record the active engine/config.
3. Compute CER/WER with `TextQualityEvaluator` against verified transcripts.
4. Run context-aware correction and record changed tokens, raw context, alternatives and
   human judgment (correct/incorrect/uncertain) — never rely only on OCR confidence.
5. Record stroke retention/artifact findings from `RecoveryQualityEvaluator` plus a human
   readability rating; save before/after images and intermediate neural outputs.
6. Enter only observed values in `docs/INKREST_BENCHMARK_RESULTS.md`.

## 6. TrOCR integration status and evaluation notes

TrOCR Small Handwritten is the dedicated image-based HTR model integrated in the working tree:
- **Manifest and integrity:** `assets/models/trocr/manifest.json` lists encoder and decoder
  URLs, byte sizes and SHA-256 digests; `TrOcrModelManager` downloads to `.part` files,
  verifies size + SHA-256, then installs and writes a marker. Tokenizer is bundled at
  `assets/models/trocr/tokenizer.json` (XLMRoberta/Unigram; MIT attribution in
  `assets/models/LICENSE-TrOCR.txt`). Weights are not committed to the repository and are
  downloaded only when the user taps the download button.
- **Input pipeline:** line proposals come from ML Kit line bounding boxes; if none are usable,
  a horizontal-projection detector segments line bands. Each crop is resized to 384×384 RGB,
  scaled to `[0,1]`, normalized with mean=0.5/std=0.5 and fed as NCHW to the encoder.
- **Decoder:** non-merged quantized decoder (`input_ids`, `encoder_hidden_states`), greedy
  argmax, decoder start/eos token id 2, max 64 tokens, repeated-token early stop. Text is
  decoded from the bundled tokenizer (`▁` → space, byte-fallback `<0xHH>` pieces decoded as
  UTF-8, special tokens skipped). Per-line confidence is the mean softmax probability of
  chosen tokens (not calibrated).
- **Fallback:** if the model is not installed, verification fails, or no line decodes, the
  repository stores and displays printed ML Kit output instead and reports the fallback to
  the user. Per-line model failure falls back to that line's ML Kit proposal text when other
  lines succeeded.
- **UI:** Text Recognition exposes a Printed (ML Kit) / Handwriting (TrOCR) selector, model
  status, download/cancel/remove actions, provenance labels and re-recognize prompts. The
  Settings handwriting toggle only preselects TrOCR when the model is installed and ready.
- **Not yet validated:** weights were not downloaded or executed in this environment. Add
  device benchmark rows for TrOCR accuracy (CER/WER per page and line), latency per line/page,
  peak memory and failure/fallback rate before making any quality claims.
