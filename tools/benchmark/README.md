# INKREST benchmark corpus

`generate_corpus.py` deterministically creates eleven degraded document pages in `corpus/`
using Pillow and NumPy, plus `reference_transcripts.json`.

The corpus covers faded blue ink, faded black ink, light pencil, cursive notes, strong
shadows, uneven lighting with noise, bleed-through, blurred low-resolution print, yellowed
printed paper, a perspective photograph and a ruled notebook page with shadow/uneven light.
It is a **synthetic regression corpus** and is not a substitute for human-reviewed real
documents (add the real notebook original image with verified transcript before release
claims).

## Generate

```bash
python3 -m pip install -r tools/benchmark/requirements.txt
python3 tools/benchmark/generate_corpus.py
```

The generated images are intentionally not committed by default because they are fully
reproducible from the script and RNG seed `4701`. Add your own real degraded documents under
`corpus/` with verified transcripts in `reference_transcripts.json` for release evaluation.

## Run

Running the recovery/recognition benchmark requires an Android device or emulator 26+ with
the debug build installed, or a future host-side JVM OpenCV harness. In this environment no
Android device/emulator runtime is available, so no benchmark numbers are reported here.
