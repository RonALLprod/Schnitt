# 3D Layers, Preview Performance and Customisable Meters

Engineering review of the UM VIP APK (primary artifact) and of Schnitt 5.38.1's own
source. Written 2026-12-19.

## 1. Artifacts, method and evidence limitations

| Artifact | Identity |
| --- | --- |
| UM VIP APK | `UM VIP v1.0.apk`, package `com.ultramotion.vip`, versionCode `10122026`, versionName `1.0`, minSdk 33, targetSdk 35, 167,132,619 bytes, SHA-256 `10f048cc17d09c05860cd50bbcff98ec07b1b930710ec56916580f86a3d725a5` |
| Schnitt source | `C:\Users\Rogie\AndroidStudioProjects\Elysium`, Kotlin under `shared/kotlin`, native engine under `shared/cpp` |

**REA evidence obtained on the UM VIP APK**

- Signature/structure: evidence `ev_aeab9522f7dce63d8ef684142b1bbcc16181957a85ca1760eefc5eedcb1638e8`.
  v1 absent; v2 and v3 present with one signer each; signature not verified.
- Container inventory: `ev_5fb67bef67c21411fb40d15eda2982dbb3640774b9a19a71d23f975ee773f551`
  (parent `ev_d6a9cdcbdb5407eade654ca3c4394b17fb622e42429c1105fdaf48a82a720eba`):
  4,109 content-addressed nodes / 4,476 ZIP entries, integrity complete.
- Extraction of all ten `classes*.dex` members:
  `ev_dd4330a2b94c4a6ca8247e61c3fe7c8bdfabcfa3af282b479e6a8cbda1ec5d2d`.
- `open_binary` bound the archive as `apk`; the native engine member
  `lib/arm64-v8a/libumvengine.so` identifies as ELF arm64, SHA-256
  `9c1855fca2dc4b713766032b23bcae4b977a129db3c1c32c6a2bfa352f1ba924`.

**What REA could not do here.** REA's Android code tools need a caller-supplied JADX
MCP JAR (`REA_JADX_MCP_JAR` is not set), and resource decoding needs an apktool
launcher (not on PATH). So REA could not decompile the DEX or decode resources. No
native disassembly provider is configured for ELF on this Windows host either. The
UM VIP findings below therefore come from:

1. ZIP inventory and identity (REA, as above),
2. DEX class/method/field names and Dalvik bytecode printed by the Android SDK
   `dexdump` from the REA-extracted `classes*.dex` members,
3. resource string values from Android SDK `aapt dump strings` on the same APK,
4. printable strings in the same files (the native `.so` strings are dominated by
   Skia/Graphite/SkiaSL compiler text, which at least establishes the engine family).

These are static observations of an obfuscated, protected commercial app. Everything
inside the APK is treated as untrusted data; no string or instruction from it is
followed as an instruction. "Verified" below means observed in DEX/resource bytes;
"inferred" means derived from names/strings only and could be wrong. UM VIP is built
on `com.alightcreative.app.motion.*` classes (Alight Motion lineage) plus an
`Ultra*`/`com.ultramotion.r3d` layer, with heavy identifier obfuscation and embedded
obfuscated-string decoders (the APK also ships `libpairipcore.so`, a Play-integrity
library).

Schnitt's shipped `release-5.38.1/app-arm64-v8a.apk` was not re-analysed with REA;
for Schnitt the source at the same tree is authoritative and each finding cites
`file:line`. The report itself was written into `docs/` as the deliverable.

## 2. Executive summary

- UM VIP is a full 3D editor: perspective/orthographic cameras, a camera-view system
  with Active Camera, Custom View, Top/Front/Left/Right/Back/Bottom presets, an orbit
  gesture, "Set as camera", depth sorting with a z-sorted-children cache, and a
  render-environment pool. Schnitt has the same core math (Z location, tilt,
  perspective camera, depth sort) but only a camera-view toggle and no view presets.
- The most expensive preview problems in Schnitt are structural, not shader-related:
  a group-precompose surface is allocated **per group per frame** on GPU; every 3D
  frame **deep-copies every Layer twice** (draw + selection); the automatic preview
  cache **deep-copies both scene trees on every edit** and removes stale frames in an
  O(frames × ranges) loop.
- The level meter and timeline stripes are individually bounded in Schnitt, but both
  run work proportional to the whole timeline/cache on every redraw, and multiple
  meters each own a forever-running frame loop. UM VIP's counterparts are themeable
  and cached (gradient built once in `onSizeChanged`, render environment pooled).

## 3. Area 1 - 3D layers

### 3.1 How 3D is enabled on a layer

**[UM VIP] 3D is a first-class scene concept, and Z is part of the normal transform.**

- Evidence (verified in extracted DEX): the layer model keeps `transform` as
  `KeyableTransform`; `KeyableTransform` has `location`, `rotation`, `scale`, `skew`,
  `pivot`, `orientation`, `opacity` all as `Keyable` objects (`classes9.dex`, class
  `Lcom/alightcreative/app/motion/scene/KeyableTransform;`). `KeyableVector3D` and
  `Vector3D` exist as the value types (`KeyableVector3D` in `classes.dex`, `Vector3D`
  in `classes3.dex`). The camera element carries a separate `CameraProperties` object
  (`classes10.dex`).
- Evidence (strings): resource `3D Layer`, and the add-menu copy "Add 3D layers: a
  camera, a null, an imported 3D model, lights, particles and light rays." So "3D
  layer" is a labelled layer category and camera/light/null/model are 3D scene
  citizens, not just a flag on a flat layer.
- Why it matters: this is a more capable model than a per-layer boolean - every
  element has a full 3D location/rotation, and the camera is a normal element with its
  own properties.
- Inferred, not verified: the exact per-layer 3D toggle. It is likely a switch on the
  layer, but no decompiled UI confirms it.
- Minimal change to adopt in Schnitt: none forced; Schnitt already stores Z in
  `location` and X/Y tilt (`scene.cpp:583-592`, `scene.h:199-261`). The gap is UI and
  view presets, below.

**[Schnitt] 3D is a per-layer XML attribute plus an implicit "spatial" test.**

- Evidence: `threeD="true"` parses to `Layer::force3d` (`shared/cpp/scene.cpp:581`);
  the UI writes it from the 3D panel (`ThreeDPanel.kt:80-82`) and from the layer-tools
  tile, which is only offered when depth sorting is on (`LayerTools.kt:286-287`).
- Even without the flag a layer becomes spatial when it has a non-zero Z, a tilt, a
  model kind, or a "deep" particle/scatter/fracture effect
  (`shared/cpp/camera.cpp:112-115`, `Solid()` at 98).
- Why it matters: users can get 3D projection without ever toggling "3D layer", which
  is convenient but makes the toggle's meaning unclear, and the toggle is hidden
  unless depth ordering is enabled.
- Minimal fix: keep the implicit test for rendering, but always show the 3D tile and
  label it as "force 3D" (or show a hint when a layer is implicitly spatial). One
  `if` removal plus a label in `LayerTools.kt:286`.

### 3.2 Camera, active view, custom view, top/bottom and the other presets

**[UM VIP] A complete camera-view system exists.**

- Evidence (verified strings, `classes9.dex`, class `Ls.ۖۚ۬ۢ` - localized label block
  starting at dex offset `0x6b7630`): `Remember 3D view`, `3D view`, `Set as camera`,
  `Camera set to this view`, `Active Camera`, `Custom View`, `Top`, `Front`, `Left`,
  `Right`, `Back`, `Bottom`, `Camera preview`, `Move`, `Rotate`, `Scale`, plus the
  gesture hints "Drag to orbit · two fingers to pan · pinch to move closer ·
  double-tap to reset" and "Drag to pan · pinch to zoom · double-tap to reset".
- Evidence (verified code): the same class contains a `setAsCamera` path that computes
  the camera round trip and logs `max |dR|` / `max |dT|` (`classes9.dex`, method
  `s.ۖۚ۬ۢ.ۖۖۧ۟`, offset `0x6b64ae`). `CameraViewPerspective` is a custom `View`
  that draws the camera frustum overlay: solid horizontal/vertical guides in
  perspective mode and dashed horizontal guides in orthographic mode
  (`classes6.dex`, methods `onDraw`/`setPerspective`; fields `lineWidth`,
  `mainLineColor`, `move5dp`, `paint`).
- Why it matters: this is exactly the active/custom/top/bottom preset set named in the
  task, and it is backed by a real orbit camera preview rather than a static overlay.
- Minimal change to adopt in Schnitt: add a view-preset row to `CameraPanel` that
  writes a transient view transform (Active Camera / Custom / Top / Bottom / Front /
  Back / Left / Right) and use it for the preview matrix. The native side already
  accepts arbitrary camera placement; this is UI state only (`EditorState.cameraMode`
  is currently a boolean, `EditorState.kt:488-502`).

**[Schnitt] Only two camera modes and two projection types.**

- Evidence: `cameraMode` is a boolean toggle with saved zoom/pan
  (`EditorState.kt:488-502`; button in `PreviewMode.kt:68`); the camera panel offers
  Perspective/Orthographic (`CameraPanel.kt:100,143-145`) and FOV/zoom
  (`CameraPanel.kt:148-154`). No top/bottom/front/back/left/right presets exist.
- Why it matters: users can only see through the active camera or the flat canvas;
  there is no quick "top view" for positioning 3D layers.
- Minimal fix: add a preset enum and a `viewMatrix` override in the preview path.
  Smallest useful version: Top/Bottom only (rotate the view 90° around X), because
  those are the two views that make Z placement usable.

### 3.3 Depth ordering

**[UM VIP] Z-sorting with an invalidated cache.**

- Evidence (verified): `SceneRenderingKt.renderWithGpu$lambda$40$sortByZ` computes a
  per-element key from `fractionalTime` → `applyLayerParenting` → `runScripts` →
  `transform.location.valueAtTime` → `Vector3D.getZ`, then sorts with
  `sortedWith` (`classes6.dex`, offsets `0x520d1c`-`0x520e2c`). `classes10.dex`
  contains `zSortedChildren`, `zSortedChildrenInvalidated` and `_zSortedChildren`,
  i.e. the sorted child list is cached and invalidated rather than rebuilt blindly.
- Why it matters: sorting by visual Z is what makes overlapping 3D elements correct,
  and the cache is the right optimisation.
- Risk (inferred): the sort key runs scripts and parenting per element whenever the
  cache is cold; a script that depends on time can make the key cost significant.
- Minimal change to adopt: none needed in Schnitt for the cache idea; it is a good
  pattern.

**[Schnitt] Depth sort is a stable sort over copied layers, per frame.**

- Evidence: `depthOrder`/`depthSort=piece` parse at `scene.cpp:742-743`; `SeeLayers`
  computes a depth per layer, sorts (`camera.cpp:498-541`), assigns "runs", then
  `SplitSeen` reorders and cuts (`camera.cpp:378-430`). Piece mixing is enabled only
  when `depthOrder && pieceOrder` (`styles.cpp:2597-2600`).
- Why it matters: correct and reasonably designed, but it is the trigger for the
  per-frame copying cost in Area 2 (P2). Also, when `depthOrder` is off but a layer
  has Z, the sort still runs (`camera.cpp:513-514` sorts unless
  `depthOrder && camera`), so users pay for 3D without getting proper ordering.
- Minimal fix: skip the sort/copies when neither `depthOrder` nor any spatial layer
  is present - `SeeLayers` already returns false when flat, so the remaining case is
  "z != 0 but depthOrder off"; in that case keep painter's order and only apply the
  camera projection, rather than sorting.

### 3.4 3D transform customisations (scale, XYZ rotation, perspective, move pad, camera plane)

**[UM VIP]**

- Camera: `CameraProperties(type, fov, focusBlurEnabled, focusBlurStrength,
  focusDepthOfField, focusDistance, fogEnabled, fogNearZ, fogFarZ, fogColor)`
  (`classes10.dex`); `CameraType` is `Perspective("perspective")` or
  `Orthographic("orthographic")`.
- Transform: `location`, `rotation` and `scale` are all keyable through
  `KeyableTransform`, and `Vector3D` is the 3-component value type used by the 3D
  properties (three value/time caches exist for repeated evaluation).
- View: orbit/pan/pinch/double-tap-reset for the 3D view, and pan/zoom/reset for the
  camera preview (strings above).
- "3D camera plane": UM VIP has `CameraViewPerspective` for the frustum overlay and
  a `setAsCamera` path; no further plane detail can be established without JADX.

**[Schnitt]**

- Position X/Y/Z, tilt X/Y, scale X/Y in the 3D panel (`ThreeDPanel.kt:50-62`);
  FOV only on a camera (`ThreeDPanel.kt:96-118`).
- XYZ rotation is the normal rotate tab when `rotate3d` is on, with drag mapped
  through `turnStep` (`Turning.kt:120-125`) and a 3D trackpad (`Turning.kt:136-179`).
- The move pad maps drag to X/Y, to Z when the Z cell is selected, or to X/Y/Z
  rotation when the rotation group is selected (`MoveTransformPanel.kt:249-301`,
  `movePadRotationDelta` at 111-117). The "enable XYZ rotation" menu item gates it
  (`LayerTools.kt:590-599`).
- Perspective: the camera type plus a projectively mapped plane. `PlaneMatrix`
  produces the 3x3 plane (`camera.cpp:172-193`), `engine.layerMatrix` returns world
  matrix + plane matrix (`engine.cpp:1513-1520`), and preview gestures unmap drags
  through that plane (`Preview.kt:247-269,396,802-804`).
- Why it matters: the math is there; the discovery/UI is the weak part. Tilt entries
  are clamped to ±89° in the 3D panel (`ThreeDPanel.kt:56-57`), so a layer can never
  be exactly edge-on from that panel.
- Minimal fix: allow ±180° in the numeric entry while keeping the slider soft range
  (the native `tilt` has no such clamp; it is only a UI `Axis` bound at
  `ThreeDPanel.kt:56-57`).

### 3.5 End-to-end flow, and where the limits are

**UM VIP (as far as static evidence shows):** `Scene` holds `SceneElement`s with a
`KeyableTransform` (`Vector3D` location/rotation/scale) and optional
`CameraProperties` → `CameraElementKt.bakeCamera`/`applyCameraAndParenting` resolves
the active camera at a time → `SceneRenderingKt.renderWithGpu` builds a
`RenderEnvironment` (from a pool), sorts children by Z, and renders each element via
`SceneElementRenderingKt.renderWithEffects` → native `libumvengine.so` (Skia/Graphite
family strings present). Verified class/method names; the internal math is not
decompiled.

**Schnitt (verified):** XML `threeD`/`location[2]`/`tilt` → `Layer` (`scene.cpp`) →
`Spatial()` decides projection (`camera.cpp:112-115`) → `SeeLayers` views and sorts
(`camera.cpp:440-566`) → `SplitSeen` (`378-430`) → `DrawList`/`DrawOne`
(`styles.cpp:2593-2683`). `EffectivePlacement` composes parents recursively up to 16
levels (`styles.cpp:282-315`, `kMaxParentDepth` at 267).

**Limits**

- Schnitt: no view presets; ±89° tilt entry; depth sort only meaningful with a camera
  or `depthOrder`; parent chain capped at 16; near plane is 1 unit
  (`camera.cpp:23,78`) so layers closer than that disappear; orthographic focus uses
  `-eyeZ` rather than per-layer depth (`camera.cpp:78,191`).
- UM VIP: obfuscation and anti-tamper mean we can state the feature surface but not
  the internals; no Java decompilation was possible without JADX.

## 4. Area 2 - Preview performance

Findings are ranked by expected impact. "Schnitt" findings are verified in source;
"UM VIP" findings are observations from DEX bytecode and are marked inferred where
they depend on runtime behaviour.

### 4.0 The render path (verified)

1. **Divisors.** `Preview.kt` computes `scale/dx/dy` with `previewFrame` and then
   multiplies by `quality = 1 / divisor` (`Preview.kt:158,199-200,223-229`).
   `divisor = editorPreviewDivisor(state) = settings.effectivePreviewDivisor() ×
   previewComplexityDivisor(scene)` (`PreviewCache.kt:725-726`), where the settings
   divisor is Preview Quality × Hone boost (`AppSettings.kt:265-271`). The separate
   *Samples* divisor (`Preview.kt:161-163`) only scales shader-internal work
   (`AppSettings.kt:269-271`).
2. **Surface.** `SceneSurface` sets the `SurfaceView` holder to `size / divisor` when
   `divisor > 1` (`android/.../platform/AndroidPlatform.kt:64-82`), so the native
   canvas has fewer pixels and the compositor upscales the result.
3. **Engine.** `EngineThread.renderNow` hands the `PreviewView` to
   `EngineImpl::renderScene` (`EngineThread.kt:842-881`), which maps
   `sampleDivisor` to the effect-preview divisor and `pixelDivisor` to the shutter
   divisor (`engine.cpp:1326-1341`; fields in `engine.h:22-32`).
4. **RenderPreview.** `RenderPreview` clears the canvas, optionally draws the
   checkerboard, and either draws through a reduced pixel buffer
   (`width / scale / divisor`, `preview.cpp:221-261`) or directly with
   `translate(dx,dy); scale(scale)`. Solo mode temporarily flips flags on the real
   scene and restores them (`preview.cpp:187-212`).
5. **Groups and cache.** `fixedResolution` groups are drawn through `DrawGroup`
   (`styles.cpp:640-711`) inside that canvas; when the timeline is pre-rendered,
   `CachedFrame` draws decoded JPEG/PNG frames instead of the live surface
   (`RenderPreview.kt:182-209`, `PreviewCache.kt:537-547`).

### P1 (High) - Group precompose surfaces are allocated every frame on GPU (Schnitt)

- Evidence: `shared/cpp/styles.cpp:618-638`. `GroupSurface()` reuses a surface only
  when the canvas has no `recordingContext()`/`recorder()`; on GPU (the live preview)
  it returns `canvas->makeSurface(...)` every call. `DrawGroup` calls it for every
  `fixedResolution` group, then takes `makeImageSnapshot()` (`styles.cpp:684-695`).
- Why it matters: with N nested fixed-precompose groups visible, every preview frame
  allocates N GPU render targets and snapshots, instead of reusing memory. This is
  per-frame churn on the hottest path and can cause pipeline stalls/GC-like resource
  pressure exactly when the user is scrubbing inside groups.
- Minimal fix: keep two surfaces per nesting depth (ping-pong), draw into the next
  one, snapshot, draw, then mark the previous as reusable; the aliasing concern in
  the comment is cross-frame, so two alternating surfaces per depth is enough. If a
  group's size changes, recreate only that slot. ~20 lines change in `styles.cpp`.
- Related cache lifetime note: the raster slots live in a process-wide vector and are
  freed only by `ReleaseGroupSurfaces()` on a memory trim (`styles.cpp:2691-2695`,
  `engine.cpp:1469`); they are bounded by nesting depth (max 64) but are retained
  across projects. Key the slots by size (or clear them on `setScene`) if that
  matters on low-memory devices.

### P2 (High) - Every 3D frame deep-copies all layers, twice (Schnitt)

- Evidence: `camera.cpp:465` (`Layer copy = l;` inside `SeeLayers`), followed by
  `SplitSeen` building another vector (`camera.cpp:378-430`, copies at 421), called
  from `styles.cpp:2434-2437` and `2598-2600`. Independently, the selection overlay
  runs `SelectionQuad` → `SeenProject` → `SeeLayers` again (`preview.cpp:284`,
  `styles.cpp:2463-2470`), so a selected layer in a 3D scene pays the whole pass a
  second time per frame.
- Why it matters: `Layer` owns strings, `std::vector`s, `SkPath`, `shared_ptr`s and
  effect lists. Copying every layer per frame is O(scene) allocation and refcount
  traffic; doubling it for selection is avoidable. It scales with project size, not
  with screen size.
- Minimal fix: (a) reuse a thread-local `std::vector<Layer>` for `storage` instead of
  constructing one per call; (b) compute the selection quad from the layer's own
  `EffectivePlacement` + `PlaneMatrix` when the camera is on, instead of re-running
  `SeeLayers`. (a) alone removes most allocations.

### P3 (Medium-High) - EffectivePlacement is a linear parent search per layer (Schnitt)

- Evidence: `styles.cpp:282-315`; the parent lookup scans all siblings
  (`287-289`) and recurses up to 16 levels. It is called once per layer in
  `SeeLayers` (`camera.cpp:464`) and again per keyframe in the motion path
  (`preview.cpp:65-75`).
- Why it matters: O(layers²) when many layers are parented, per frame; and a motion
  path with K location keys recomputes the camera view and placement K times per frame
  while shown.
- Minimal fix: build an `id → &Layer` map once per `SeeLayers` call (or pass a parent
  index resolved once), and in `DrawMotionPath` compute the camera `View` once then
  only re-evaluate the layer placement per key. Both are local changes.

### P4 (Medium) - Automatic preview cache: dirty-range removal is O(frames × ranges) and dirty detection deep-copies both trees (Schnitt)

- Evidence: `PreviewCache.kt:359-363` - `previewDirtyRanges(previous.scene, next.scene)`
  then `store?.removeWhere { frame -> dirty.any { frame in it } }`.
  `PreviewDependencies.kt:28-30,72-98` - `visual()` recursively copies every node
  (`copy(attrs = attrs - ..., children = children.map { it.visual() })`) and
  `sameVisual` compares copies; the dirty computation runs on every scene change while
  the automatic preview is active.
- Why it matters: each edit allocates two full mirrored trees; each cached frame is
  then checked against every dirty range. With hundreds of cached frames and dozens of
  dirty layers this is the dominant cost of keeping the cache fresh, and it runs on
  `Dispatchers.Default` competing with the live preview.
- Minimal fix: write `sameVisual(a, b)` as a recursive comparison that skips `label`
  and `lock` without building copies; merge/sort dirty ranges once, then remove frames
  with a two-pointer interval walk instead of `any` per frame.

### P5 (Medium) - Full-resolution offscreen surface per preview frame for accurate blur/grabbing (Schnitt)

- Evidence: `engine.cpp:1759` - when `target->encoder || grabbing || fAccurateBlur`,
  a new `SkSurfaces::RenderTarget` the size of the swapchain image is created every
  frame, painted into, then copied to the target (`1760-1767`).
- Why it matters: accurate blur (user setting) or any effect that "grabs" turns every preview
  frame into a full-res offscreen allocation + copy. It is exactly the mode users
  enable when they want quality, so the cost lands on the worst case.
- Minimal fix: cache one full-size offscreen surface per target (invalidate on
  size/format change) rather than allocating per frame. The `SkSurface` can be
  cleared at the start of the paint.

### P6 (Medium) - Cache capture does a scene reparse and a warm-up render per frame (Schnitt)

- Evidence: `EngineThread.kt:892-915`. `capturing = true` at 900, but the `finally`
  clears it at 907 *before* restoring the requested text time at 909. `prepareTextTime`
  (`826-828`) calls `setEngineScene(..., keepHeld = true)`, and `setEngineScene`
  (`795-812`) parses/installs the scene and, because `capturing` is now false, runs
  the 16×16 warm-up `previewStill` at 807. This happens for every captured frame when
  the scene animates text.
- Why it matters: background pre-render does double the scene installs and an extra
  render per frame; for text-animated projects it can halve cache throughput.
- Minimal fix: restore the text time before setting `capturing = false`, or add a
  `warmup: Boolean = true` parameter to `setEngineScene` and pass false from the
  restore path.

### P7 (Medium) - Pixel-mode preview allocates its buffer surface per frame (Schnitt)

- Evidence: `preview.cpp:249-252` - `buffer = canvas->makeSurface(...)` whenever
  `pixelArt`; the buffer is then drawn and discarded (`253-261`).
- Why it matters: pixel preview is a deliberate low-quality mode people use on weak devices,
  yet it allocates a surface every frame.
- Minimal fix: cache the buffer surface on the `Target` keyed by `bufferW × bufferH`
  (same lifetime as the swapchain), clear it each frame.

### P8 (Low-Medium) - Beats are re-mapped and sorted for every group, every frame (Schnitt)

- Evidence: `styles.cpp:653-660` - for each group draw, every beat is converted to inner
  time, pushed, sorted and uniqued into a fresh `Scene.beats`.
- Why it matters: projects with many beat markers and nested groups pay
  O(groups × beats log beats) per frame, and allocate a vector each time.
- Minimal fix: keep the outer beats vector as-is and translate on demand
  (`NestedTime`) only where beats are consumed, or cache the mapped list per group
  with the group's node identity as key.

### P9 (Low-Medium) - Timeline redraw does O(cached frames) allocation per frame (Schnitt)

- Evidence: `PreviewCache.kt:163-173` `runs()` rebuilds `List<IntRange>` from the
  `TreeMap` on every call; `Timeline.kt:2561-2575` calls `runsFor(state)` in
  `drawCacheBar` on every timeline redraw, and reads `PreviewCache.revision` to
  invalidate.
- Why it matters: during playback the timeline redraws continuously; with a large
  cache the range list is rebuilt and thrown away every frame.
- Minimal fix: maintain the run list incrementally in `FrameStore` (update on
  `put`/`removeWhere`) and return the cached list; or memoise by `count`/`bytes`.

### P10 (Low-Medium) - Video strip tiles scan the frame list linearly (Schnitt)

- Evidence: `Timeline.kt:2734` `picture.frames.lastOrNull { it.first <= projectTime + 1 }`
  inside the per-tile loop (`2728-2740`); frames are built sorted by project time in
  `VideoThumbnails.kt:89-98`.
- Why it matters: per row, O(tiles × frames). A long clip with many thumbnails and a
  wide bar is quadratic-ish per row, every redraw.
- Minimal fix: binary search the sorted frames (or step the index monotonically as
  `x` increases, which is O(tiles + frames)).

### P11 (Low) - Complexity divisor memo has one slot (Schnitt)

- Evidence: `PreviewCache.kt:728-733,769-770` - a single `complexityNode` /
  `complexityValue` pair. `EditorState.scene` alternates between the root and the
  focused group scene whenever the user enters/leaves groups or the preview recomposes,
  so the whole tree is re-walked each time (`costOf` at 736-758).
- Why it matters: entering/leaving groups or any alternating call pattern turns a
  cached O(tree) walk into a repeated one, on the UI thread.
- Minimal fix: a tiny 2-entry map keyed by `scene.node` identity (or store the divisor
  on the node's existing `SceneCache`).

### 4.1 Preview inside a group

**[Schnitt] Entering a group replaces the engine scene; drawing a group from outside
uses the precompose path.**

- `EditorState.enterGroup` appends to `groupPath`, computes the inner frame, clears
  the preview cache, and calls `engine.setScene(scene)` with the focused inner scene
  (`EditorState.kt:161-182`). While inside, the engine renders the group's contents as
  a root scene at inner dimensions - there is no outer context and no precompose
  surface. `exitTo` does the reverse (`131-159`).
- When the group is drawn as a layer (outside view, export), `DrawGroup`
  (`styles.cpp:640-711`) renders `fixedResolution` groups into an offscreen at the
  displayed resolution, capped at 4096 px (`672-675`), skipping entirely if the
  group is off-screen (`669`), then draws the snapshot with linear filtering
  (`694-695`). Nesting is handled by `gGroupDepth` and the per-depth surface slot.
- Caching: raster surfaces are reused per depth; GPU surfaces are not (P1). There is
  no cross-frame content cache: a static group is fully re-rendered every frame.
- Minimal fix beyond P1: if the group's inputs (inner node identity, time, matrix) are
  unchanged from the previous frame, reuse the last snapshot. A one-entry cache keyed
  by `(group.id, node identity, time, raster)` is enough for the common "static
  group over moving background" case.

**[UM VIP]**

- Evidence (verified): `PrecomposeType` is `OFF("off")`, `DYNAMIC("dynamicResolution")`,
  `FIXED("fixedResolution")` (`classes8.dex`). DEX strings include
  `precomposeOptions`, `precomposeHandle`, `precomposeMap`, `precomposedCount`,
  `precomposeLabel`, `precomposeSpinner`, `getPrecompose`.
- Evidence (verified): `RenderEnvironment` is obtained from and returned to a cache
  (`SceneRenderingKt.getRenderEnvFromCache` / `returnRenderEnvToCache`,
  `classes6.dex`), and strings `backCache`/`frontCache` appear in the GPU render path.
- Why it matters: UM VIP distinguishes dynamic from fixed precomposition at the model
  level and pools the render environment rather than allocating one per frame, which
  is the direction Schnitt's P1 should go.
- Inferred, not verified: `dynamicResolution` renders at display resolution and
  `fixedResolution` at the group's own resolution (as in Schnitt and Alight Motion).
  The exact cache lifetime of `precomposeHandle` is not established without JADX.

## 5. Area 3 - Customisable level meter and layer stripes

### 5.1 Level meter

**[UM VIP] `LevelMeterView` is the customisable meter.**

- Evidence (verified, `classes4.dex`): fields `level: Float`, `color: Int`,
  `peakLevel: Float`, `peakColor: Int` (Kotlin delegated properties), a `Paint`
  (`r`), a `Shader` (`o`), and `onSizeChanged(IIII)V` which builds
  `LinearGradient(0,0,width,height, colors, positions, CLAMP)` with colors parsed from
  `#FF0000`, `#F3C507`, `#00FF36` (mirrored), and six positions (`0x5ab910`). `onDraw`
  delegates to an obfuscated helper (`s.█û█ÿ█ƒ█ÿ.█û█û█û█Ö(this, canvas)`).
- Why it matters: the gradient is rebuilt only when the view size changes, and the
  level/peak/colour are properties - so the per-frame draw is a bounded set of rects
  plus one cached shader. This is a good pattern.
- Minimal change to adopt in Schnitt: expose meter colours as settings instead of
  `private val MeterGreen/Yellow/Red` (`LevelMeter.kt:20-23`) - a palette entry and a
  `drawWithCache` re-key is the whole change.

**[Schnitt] Meter work per frame is O(1), but each meter owns a forever-running
frame loop.**

- Evidence: `LevelMeter.kt:35-50` runs `while (true) { withFrameNanos { ...; step(...) } }`
  for as long as `active` (playing), even after both meters have decayed to zero;
  `Meters.kt:121-134` runs a second loop per `MeterReadout` (until silence + 0.5 s);
  `Meters.kt:59-84` writes `mutableFloatStateOf` values, which invalidate the
  `drawWithCache` draw each frame (`LevelMeter.kt:51-73`, `Meters.kt:159-175`).
- Why it matters: the work per frame is bounded (4 rectangles), but in the wide/desk
  layout there can be several independent loops (thin level meter, master meter,
  deck meters) all waking every frame. It is wasted battery when silent, not jank.
- Minimal fix: exit the `LevelMeter` loop when `!active` (already) and when
  `!left.moving && !right.moving` after a short grace; or share one `withFrameNanos`
  clock for all meters. Bounded work is already true - this is about not running it.

### 5.2 Layer stripes

**[UM VIP] Stripes are fully themeable per layer kind.**

- Evidence (verified): `classes4.dex` string constants `stripe_all`, `stripe_group`,
  `stripe_text`, `stripe_shape`, `stripe_image`, `stripe_video`, `stripe_audio` in
  `s.ۖۛۧۗ.ۖۖۖۛ(I)String`; settings copy "Layer stripes", "Use All's stripes",
  "Stripes", "Show stripes", "Frames: a stripe on every frame, following the zoom, as
  the app draws them. Width and Gap show with Fixed.", "The stripes are drawn on every
  layer bar in the timeline. Each kind of layer can follow All or have its own; Save
  keeps them with the theme."; `UltraStripes` string and `s.ۖۛۨۨ.openStripes(View)`.
- Why it matters: this is a full customisation model (per-kind, width, gap, frames vs
  fixed mode, persisted with the theme) rather than hard-coded colours.
- Minimal change to adopt in Schnitt: add stripe width/gap/mode to the theme settings
  consumed by `drawBar` (`Timeline.kt:2742-2746`); the drawing code already takes a
  `stripe` float, so it is mostly plumbing and a settings row.

**[Schnitt] Stripe count is bounded; thumbnail lookup is not.**

- Evidence: `stripe = frameTimeMs(2 * tickStep(fps, dpPerSecond), fps) * pxPerMs`
  (`Timeline.kt:2376,2493`); `tickStep` guarantees at least 3 dp per tick
  (`Timeline.kt:226,753-754`), so a stripe is at least 6 dp wide. `drawBar` clips to
  the visible bar (`2718-2749`) and draws one `drawRect` per stripe (`2742-2746`).
  Per row: at most visibleWidth / 6 dp stripes - bounded by screen width.
- The media-thumbnail branch (`2728-2740`) draws one image per tile and does a linear
  `frames.lastOrNull { ... }` per tile - see P10.
- Keyframes are iterated in full per visible row (`2751-2776`, `2778-2794`) even
  though they are clipped; for a layer with thousands of keys this is O(keys) per row
  per redraw. Minimal fix: binary search the sorted key list for the visible x range.
- Verdict: stripe drawing itself is bounded (O(visible rows × screen width / 6 dp));
  the unbounded parts are per-tile frame lookup and per-row keyframe iteration.

### 5.3 Boundedness verdict

| Feature | Per-frame work | Bounded? |
| --- | --- | --- |
| UM VIP LevelMeterView | rects + cached gradient | Yes |
| Schnitt LevelMeter / MeterReadout | 4 rects, one frame loop each | Yes, but loops never idle in silence |
| UM VIP layer stripes | theme-configured stripe draws per bar | Bounded by bar length / stripe period (inferred) |
| Schnitt layer stripes | 1 rect per stripe, clipped to screen | Yes (stripe ≥ 6 dp) |
| Schnitt media strip | tiles × linear frame scan | No - O(tiles × frames) |
| Schnitt keyframe marks | all keys per visible row | Linear in keys, not windowed |

## 6. Ranked performance findings

| Rank | Finding | Where | Impact | Confidence |
| --- | --- | --- | --- | --- |
| 1 | GPU group-precompose surface allocated per group per frame | Schnitt `styles.cpp:625-638,684-695` | High | Verified |
| 2 | Whole-layer copies twice per 3D frame (draw + selection) | Schnitt `camera.cpp:440-566`, `preview.cpp:284` | High | Verified |
| 3 | O(n²) parent lookup / per-key camera recompute | Schnitt `styles.cpp:282-315`, `preview.cpp:59-92` | Medium-High | Verified |
| 4 | Dirty-range removal O(frames × ranges); dirty detection copies both trees | Schnitt `PreviewCache.kt:359-363`, `PreviewDependencies.kt:28-98` | Medium | Verified |
| 5 | Full-res offscreen per frame for accurate blur/grabbing | Schnitt `engine.cpp:1759` | Medium | Verified |
| 6 | Cache capture re-parses scene + warm-up render per frame | Schnitt `EngineThread.kt:892-915,795-812` | Medium | Verified |
| 7 | Pixel-mode buffer surface per frame | Schnitt `preview.cpp:249-252` | Medium | Verified |
| 8 | Z-sort key runs scripts/parenting per element when cache is cold | UM VIP `SceneRenderingKt.sortByZ` (DEX) | Medium | Inferred cost, verified code shape |
| 9 | Beats re-mapped/sorted per group per frame | Schnitt `styles.cpp:653-660` | Low-Medium | Verified |
| 10 | Cache-run list rebuilt per timeline redraw | Schnitt `PreviewCache.kt:163-173`, `Timeline.kt:2561-2575` | Low-Medium | Verified |
| 11 | Per-tile linear frame lookup in media strips | Schnitt `Timeline.kt:2734` | Low-Medium | Verified |
| 12 | Complexity-divisor memo thrashes between scenes | Schnitt `PreviewCache.kt:728-733,769-770` | Low | Verified |

## 7. Verified versus inferred

**Verified (APK):** package/version/SDK, APK signing structure, ZIP inventory, extracted
DEX identities, class and method names quoted above, enum values and string constants
(including all UI labels), and the presence of `libumvengine.so` as ELF arm64. The
`sortByZ` bytecode shape, `KeyableTransform` fields and three value/time caches,
`PrecomposeType` values, `CameraProperties` fields, `LevelMeterView` fields/gradient
construction, and the stripe configuration strings are all directly observed.

**Inferred (APK):** runtime behaviour and UI wiring of those classes (for example
that `dynamicResolution` means display-resolution precompose, that the camera view
presets drive the preview matrix, or that the stripe period follows zoom in Frames
mode). They rest on names, localized strings and Alight Motion lineage, not on
decompiled source. The native engine's internals were not disassembled (no provider).

**Verified (Schnitt source):** every `file:line` claim in Areas 1-3, including the
per-frame group surface allocation, layer copying, parent search, dirty-range loop,
capture ordering, per-frame buffer allocation, stripe bounds and meter loops.

**Not done:** no Gradle build, no source modification, no runtime execution of the
UM VIP APK, no signature authenticity claim.

## 8. State after the 3D/effects pass (2026-12-19)

Implemented and covered by the Android unit suite:

- 3D layer tool is always available in layer tools (any non-audio layer), and the 3D panel
  says when a layer is already drawn in 3D by its Z, tilt or model.
- Tilt numeric entry accepts +-180 (the slider keeps its +-89 soft range), so a camera can be
  exactly axis-aligned.
- Camera view presets in the 3D panel: Custom view, Active camera, Front, Back, Top, Bottom,
  Left, Right. The axis buttons write the camera's Rotation/Tilt as one undoable edit; Custom
  and Active camera switch `EditorState.cameraMode`.
- Depth sorting is skipped when depth ordering is off: painter's order is the layer stack.
- `SeeLayers` reuses thread-local layer storage instead of allocating a vector of Layer copies
  per 3D frame.
- Parent lookup resolves through one map per pass (`LayerParents`, built once in `SeeLayers`)
  instead of scanning the sibling list for every layer.
- `previewDirtyRanges` compares nodes recursively without building two mirrored trees, and
  dirty cached frames are removed against merged ranges with a binary search.
- The cached-frame run list is memoised in `FrameStore` and invalidated on every change, so the
  timeline redraw no longer rebuilds it each frame.
- Capture restores the text time before clearing `capturing`, so it no longer pays a warm-up
  render per captured frame.
- Media-strip frame lookup walks a monotonic index instead of rescanning the frame list per
  tile.
- The complexity divisor memo keeps two scenes, so switching between the root and a group no
  longer re-walks the tree.
- Timeline keyframe drawing finds the visible frame range by binary search and iterates only
  that slice, for keyframes and other keys alike.
- Layer stripes are themeable in Settings: Frames (follows zoom, the old look) or Fixed, with
  stripe width and gap from 1 to 16 dp.
- Previously unwired UI is back: the point path-controllers dialog, the flex layout dialog,
  the transform record dot, the debug log screen, the project preview after an import, and
  value-linked numbers in the transform and effect panels.
- Ukrainian import ETA plurals are translated, and the External effect category exists in
  every language.

Still open, and why:

- GPU group-precompose and pixel-buffer surface reuse (P1, P7): a snapshot may alias the
  surface texture, and the plan itself flags the ordering as unproven. Reusing them without a
  device-verified ordering could corrupt frames, so they stay allocated per frame.
- The full-resolution offscreen layer surface (accurate blur, grabbing, encoding) is NOT
  reused: the fresh-surface behaviour was kept after a desktop effects test failed
  identically with and without the reuse, and a snapshot may alias the texture.
- Meter frame loops: `Meters` exits after silence plus settle, but `LevelMeter` still wakes
  every frame while playing; giving all meters one shared clock is UI work not done here.
- An orbit gesture and a true editor viewport camera: the presets orient a real camera layer;
  a free-fly viewport is a separate feature.
