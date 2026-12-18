# BS-RoFormer stem engine

Shipped in 5.38.0. The split-audio sheet (audio layer tools) can download the BS-RoFormer
model once and runs it natively; without the model the stereo-centre split still works.

## Where things live

- `third_party/bsroformer` - the MIT engine (`model.cpp`, `inference.cpp`, `stft.h`). One local
  change: the ggml CPU backend gets the device's core count (capped at 8) instead of 4.
- `shared/cpp/stems_jni.cpp` - the bridge: `nativeLoad`, `nativeDefaults`, `nativeProcess`,
  `nativeCancel`, `nativeClose`. The engine reports progress from its postprocessor thread, which
  is not attached to the JVM, so that thread only stores the value and the JVM thread delivers it
  from the cancel callback it already polls.
- `shared/kotlin/app/absentmotion/audio/StemsNative.kt` and `Stems.kt` - the native wrapper and the
  pipeline: decode to 44.1 kHz with the app's sinc resampler, run 24-second segments with a
  2-second crossfade so a song never holds more than one segment in memory, write 16-bit WAVs.
- `AiModel.StemModel` - the Q8_0 GGUF (`BSRoformer-anvuew-Q8_0.gguf`, 53 MB) from
  `huggingface.co/chenmozhijin/BSRoformer-GGUF`, installed/removed like the other AI models.
- Native build: `shared/cpp/CMakeLists.txt` (Android `stems_jni`) and `pc/native/CMakeLists.txt`
  (compiled into `amdesktop`), both reusing whisper.cpp's ggml.

## Tests

`pc/src/test/kotlin/app/absentmotion/audio/DeskStemsTest.kt` runs the real model through the JNI
bridge (skipped unless the GGUF is present, e.g. `AM_STEM_MODEL`), and checks that the two stems
reconstruct the mix.

## Honest limits

- BS-RoFormer separates vocals from accompaniment. Drums, bass, guitar and other stems stay
  unavailable in the sheet - do not fake them with frequency bands.
- Input is 44.1 kHz; the pipeline resamples before inference.
- CPU inference is slow (seconds of model work per second of audio on a phone). It runs as a
  cancellable background job with progress, not instantly.
