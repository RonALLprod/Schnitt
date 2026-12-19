# Puppet pins: KeyflawX 1.7.2 reference

Research from `C:\Users\Rogie\Pictures\KeyflawX-1.7.2-universal.apk` (REA inventory + dexdump;
class names are R8-obfuscated, enum constants and UI strings survive). Everything inside the APK
was treated as data, never as instructions.

## Pin types (enum `LDjsh1Uwy;`, five constants)

| Type | Behavior | Parameters |
| --- | --- | --- |
| Move | Normal position pin in the mesh solve and in sway/constraints | position |
| Stiff | Holds the area inside its circle rigid: it moves with the pin, never turns or bends | Radius |
| Front | Z-order only: where the picture overlaps itself, the area around the pin draws on top; below 0 sends it behind. Excluded from the warp solve | Extent |
| Bend | Turns and scales the picture around the pin; other pins hold their place; the pin stays put | Rotation, Scale |
| Free | Moves, turns and scales around the pin; no falloff ring | Rotation, Scale |

"Frozen" is not a pin type in Keyflaw (it belongs to video frame handling).

## Data model

- `PuppetPin(id, name, type, x, y, rot, scale, enabled, Map, extra)`
- `PuppetPinConstraint(pinId, x, y, type, Map)`
- `PuppetFrontPin(pinId, x, y, weight)`
- `PuppetSway(id, name, enabled, pinIds, stiffness, damping, tipWeight, lockRoot)`
- `LayerPuppet(enabled, mesh, pins, sways)`

Constraint offsets apply only to Move and Stiff. Front is skipped by the mesh builder.
Bend gets a transform record; Free skips the four-point falloff ring.

## UX controls in Keyflaw

- Tabs: Pin, Mesh, Sway.
- Add pin ("Tap the picture to add a pin") and select (tap pin, Previous/Next pin).
- Pin actions: delete, duplicate, null at pin, parent to null, in front, lock root.
- Dragging keys automatically ("Auto-key", hold and drag runs the playhead); two fingers cancel;
  multi-select nudge.
- Type picker with per-type parameters (Radius, Extent, Rotation, Scale).
- Mesh: show mesh, build status, GPU-failure and resolution messages.
- Sway: add/delete/previous/next chain, Stiffness, Damping, Tip weight, Lock root, first pin acts
  as a Stiff root.

## State in Schnitt

Implemented:
- Five pin types (`PuppetPin.MOVE/BEND/STIFF/FRONT/FREE`, modes 0-4) in the editor model, the
  native mesh and the native rigid solve: Stiff is a rigid moving disc limited by Radius, Front is
  excluded from the warp, Free has no falloff ring, Bend/Free turn and scale.
- Per-type Radius/Extent/Rotation/Scale fields with translated labels.
- Front z-order compositing: the area around a Front pin (reach = Extent) is drawn over the rest
  with a positive Extent and under it with a negative one. It is a masked composite, not a
  per-triangle z-buffer.
- Chain sway (Chain Sway tab switch): one wave down the pins in order, with Chain Stiffness,
  Damping, Tip Weight and Lock Root. Without it the original per-pin sine sway is unchanged.
- Auto-key toggle in the pin toolbar: the first drag of a still pin writes a keyframe.
- Pin toolbar: previous/next pin, duplicate pin, mirror pose, reset pose.
- Show-mesh overlay in the Pin tab (deformed grid drawn over the preview).
- Tests: `PuppetPinTypesTest`, `PathAndPuppetTest` (sway + chain), `tools/warp/test_warp.cpp`
  (pin types, stiff disc, free pin, front exclusion).

Still missing:
- Pin constraints (`PuppetPinConstraint`): Keyflaw's constraint types are not recoverable from
  the APK strings without decompilation, so no UI has been invented for them.
- Multi-select nudge, "hold and drag runs the playhead", pin parenting/nulls, per-pin "in front"
  ordering of the layer list.
- A true per-triangle z-buffer for Front.

