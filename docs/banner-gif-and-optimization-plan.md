# Next: profile banners, GIF avatars, and app-wide optimizations

The community backend is the Cloudflare worker in `worker/src/index.js` (one file, D1 + KV).
This is the plan for the next working session; nothing here is half-applied.

## Profile banners and GIF media

Server (`worker/src/index.js`):
- Add `banner` (asset id) and `avatarAnimated` (bool) to the profile record and its JSON.
- Accept a banner asset in the profile update endpoint, staff only at first
  (`profile.banner` may only be set by staff), reusing the existing asset upload/storage path.
- Allow `image/gif` for avatars and banners, with a size cap and the same magic-byte checks as the
  other image types.
- Return the banner in every place a profile is serialised (post/comment authors included).

Client:
- `SchnittProfile` (`shared/kotlin/app/absentmotion/social/SchnittCommunityApi.kt`): parse
  `banner` and `avatarAnimated`.
- Profile header (`SchnittSocialScreen.kt`): draw the banner behind the header; the staff avatar
  and banner may be GIFs.
- Animated GIF playback: the shared bitmap loader decodes one frame. Add an animated decoder
  (Android: `ImageDecoder`/`AnimatedImageDrawable`; desktop: a small GIF frame decoder) behind a
  `SocialAnimation` hook so a static fallback is used when it is unavailable.
- Staff-only editing UI for banner/avatar, and the achievement reward (100 hours) unlocks the
  banner choice for everyone.

## Optimizations (from docs/3d-preview-review.md, excluding 3D work)

1. `styles.cpp`: pass tight `saveLayer` bounds (layer shape bounds, outset by the effect reach)
   instead of `nullptr`, for every decorated/blended/group layer.
2. `styles.cpp`: reuse group precompose surfaces on the GPU path with an explicit flush order
   instead of allocating one per group per frame.
3. `PreviewCache.kt`: resume the background preview builder only after a quiet period following
   a memory trim, and size the decoded-frame pool by bytes rather than by count.
5. `engine.cpp`: evict uploads by bytes and shrink the video frame ring.
6. `effects.cpp`: cap the glyph atlas cache and clear it on trim.
7. `preview.cpp`: cache the pixel-art buffer surface per size instead of allocating it per frame.

Each item gets a test where one is possible, and the full Android suite plus the desktop
compile must pass before a release build.
