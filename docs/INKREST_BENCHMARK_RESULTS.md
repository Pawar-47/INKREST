# INKREST Benchmark Results

Reflects: current uncommitted working tree after `84a3560` (latest CI-passing commit).
**Status: measurements pending execution.** No accuracy, latency, memory or quality numbers
are invented here. Screenshots of the app display are qualitative failure evidence only and
were not used as quantitative test inputs. The real notebook page is not present as an
original image file in this workspace; add its original camera image (when obtained and
authorized) plus verified transcripts under the benchmark corpus before quantitative claims.

Use the synthetic corpus from `tools/benchmark/generate_corpus.py` (seed 4701) and real
degraded pages with verified transcripts. Re-run after build/test authorization.

## 1. Recovery quality (human-reviewed + independent image metrics)

The old `stroke retention %` (dark-pixel ratio) is no longer reported as preservation.
Record:
- human readability 1–5 for each mode (same zoom/alignment);
- **stroke preservation** (original ink pixels still present within 1 px);
- **stroke precision** (candidate dark pixels supported by original ink);
- **ink area ratio** (thickening/thinning indicator, not a preservation score);
- **background texture change** and **paper luma spread change** (negative = cleaner);
- whether faint pencil, thin blue ink, punctuation and dots survived;
- artifacts (halos, added texture, thickened strokes, ruling damage).

| Page / input | Mode | Readability (1–5) | Stroke preservation | Stroke precision | Ink area ratio | Texture change | Paper tone spread change | Artifacts / notes |
|---|---|---|---|---|---|---|---|---|
| 01 faded blue | Original | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING |
| 01 faded blue | Background-corrected | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING |
| 01 faded blue | Natural | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING |
| 01 faded blue | Ink Enhanced | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING |
| 01 faded blue | Pencil Enhanced | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING |
| 01 faded blue | Advanced neural (DocShadow) | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING |
| 02 faded black | All modes | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING |
| 03 light pencil | All modes | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING |
| 04 cursive notes | All modes | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING |
| 05 strong shadow | All modes | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING |
| 06 shadow + noise | All modes | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING |
| 07 bleed-through | All modes | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING |
| 08 blur low-res | All modes | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING |
| 09 yellowed print | All modes | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING |
| 10 perspective photo | All modes | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING |
| 11 ruled notebook + shadow (added synthetic) | All modes | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING |
| Real handwritten notebook (screenshots' subject) | All modes | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING | Original image file + verified transcript required |

Human verdict is required alongside every metric; a pass/fail from internal artifact checks is
not proof of readability.

## 2. OCR CER / WER by input candidate and recognizer

Use `engine/quality/TextQualityEvaluator` on raw OCR, contextual text and user corrections
separately; never score context output as raw OCR. Record ML Kit and optional TrOCR separately.

| Page | Input candidate | Recognizer | Raw CER | Raw WER | Context CER | Context WER | Notes |
|---|---|---|---|---|---|---|---|
| 01–11 + real notebook | Original / Natural / Ink / Pencil / Advanced | ML Kit printed | PENDING | PENDING | PENDING | PENDING | PENDING |
| 01–11 + real notebook | Original / Natural / Ink / Pencil | TrOCR (optional, installed) | PENDING | PENDING | PENDING | PENDING | Record fallback occurrences separately |

## 3. Text-line detection evaluation

Use `engine/quality/DetectionQualityEvaluator` against hand-annotated reference line boxes
(IoU ≥0.5 greedy matching; duplicates count as false positives). Record separately for printed
and handwritten pages, and note missed lines / merged lines / ruling mistakes.

| Page type | Precision | Recall | F1 | Missed lines | Merged lines | Ruling mistaken | Notes |
|---|---|---|---|---|---|---|---|
| Printed / synthetic corpus | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING |
| Handwritten notebook | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING | Visual overlay inspect |

## 4. Context-aware correction audit

| Page | Raw token | Context final | Visual evidence used? | Alternatives | Human verdict | Notes |
|---|---|---|---|---|---|---|
| PENDING | PENDING | PENDING | PENDING | PENDING | PENDING | Never treat a context guess as verified text |

## 5. Neural restoration audit

| Page | Model installed | Input size | Paper-field correction inspected | Result kind | Stroke preservation | Stroke precision | Background texture change | Latency | Notes |
|---|---|---|---|---|---|---|---|---|---|
| PENDING | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING | ONNX path unexecuted in this session |

## 6. Performance

| Measurement | Device / build | Value |
|---|---|---|
| Recovery time per variant (1600 px working) | PENDING | PENDING |
| Background-corrected stage latency / peak memory | PENDING | PENDING |
| Text-line detection latency / peak memory | PENDING | PENDING |
| OCR time per variant (ML Kit) | PENDING | PENDING |
| OCR time per variant (TrOCR, when installed) | PENDING | PENDING |
| Validation sheet generation latency / memory | PENDING | PENDING |
| DocShadow inference latency / peak memory | PENDING | PENDING |
| APK size delta after engineering changes | PENDING | PENDING |

## 7. Build/test state recorded

- Base commit `84a3560`: CI build/tests/lint PASSED (2m 10s, job 161730792010).
- Current uncommitted working tree: build/tests/lint and device benchmarks PENDING (no local
  Gradle runner; commit/push requires authorization).
- `docs/INKREST_REGRESSION_REPORT.md` lists code changes, tests written (not executed), and
  remaining verification steps.
