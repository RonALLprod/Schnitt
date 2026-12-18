# Next: BS-RoFormer stem engine

Planned for the update after 5.37.3. The split-audio sheet already ships vocals/instrumental
from the stereo centre (shared/kotlin/app/absentmotion/audio/Stems.kt); this replaces that
approximation with model separation.

## What to add

1. Vendor BSRoformer.cpp (MIT, GGML-based C++ inference) under `third_party/`, reusing the
   ggml already built for whisper.cpp.
2. Native target in `shared/cpp/CMakeLists.txt` plus a `stems_jni.cpp` bridge:
   `load(gguf)`, `process(pcm, chunkSize, overlap, progress)`, `cancel()`, `release()`.
3. The GGUF weights (q8_0) as a downloadable AI model next to the existing ones, with the
   usual install/remove UI.
4. `Stems.split` uses the native engine when the model is installed and keeps the centre
   extraction as the fallback.
5. Progress and cancel through the sheet; keep the work off the main thread.

## Honest limits

- BS-RoFormer separates vocals from accompaniment. Drums, bass, guitar and other stems stay
  unavailable in the sheet - do not fake them with frequency bands.
- Input is 44.1 kHz; resample project audio before inference.
