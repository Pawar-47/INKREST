# INKREST Benchmark Results

Reflects: working tree on `9d6c9ef` (uncommitted engineering changes).
**Status: measurements pending execution.** No accuracy, latency or memory numbers are
invented here. The table is the fixed reporting template for runs on the synthetic corpus
(`tools/benchmark/generate_corpus.py`) and verified real documents.

## 1. Recovery quality (human-reviewed + metrics)

| Page | Original readability (1–5) | Faithful | Natural Ink | Pencil | Advanced neural | Stroke retention notes | Artifacts / comments |
|---|---|---|---|---|---|---|---|
| 01 faded blue | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING |
| 02 faded black | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING |
| 03 light pencil | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING |
| 04 cursive notes | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING |
| 05 strong shadow | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING |
| 06 shadow+noise | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING |
| 07 bleed-through | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING |
| 08 blur low-res | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING |
| 09 yellowed print | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING |
| 10 perspective photo | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING |

## 2. OCR CER / WER by input candidate

| Page | Original | Natural | Ink Enhanced | Pencil Enhanced | Context-aware applied | Notes |
|---|---|---|---|---|---|---|
| 01–10 | PENDING | PENDING | PENDING | PENDING | PENDING | Use `TextQualityEvaluator`; record raw vs contextual separately |

## 3. Context-aware correction audit

| Page | Raw OCR | Contextual text | Changed tokens | Human verdict | Alternatives / notes |
|---|---|---|---|---|---|
| PENDING | PENDING | PENDING | PENDING | PENDING | PENDING |

## 4. Neural restoration audit

| Page | Model available | Neural input size | Raw model output inspected | Model-enhanced / fallback | Stroke retention | Latency | Artifacts |
|---|---|---|---|---|---|---|---|
| PENDING | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING |

## 5. Handwriting model audit (TrOCR Small Handwritten, optional)

| Page | Engine / fallback | Model installed | Lines decoded / proposed | CER | WER | Latency per page | Peak memory | Notes |
|---|---|---|---|---|---|---|---|---|
| PENDING | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING | TrOCR ONNX path implemented; not executed on device in this session |

## 6. Performance

| Measurement | Device / build | Value |
|---|---|---|
| Recovery time per variant (1600 px working) | PENDING | PENDING |
| OCR time per variant (ML Kit) | PENDING | PENDING |
| OCR time per variant (TrOCR, when installed) | PENDING | PENDING |
| DocShadow inference latency / peak memory | PENDING | PENDING |
| APK size delta after engineering changes | PENDING | PENDING |

Execution procedure is documented in `docs/INKREST_OCR_HTR_BENCHMARK.md`; unit-testable
metrics are covered by `TextQualityEvaluator` and `RecoveryQualityEvaluator` code/tests.
TrOCR model weights are user-downloaded (not committed); its on-device results must be
measured separately and entered above before claiming handwriting accuracy.
