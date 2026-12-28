# SpeedyBee Master 3X in Unreal Engine: design

## Intent
A realistic 3D model of the SpeedyBee Master 3X with the DJI O4 Pro camera, built and rendered
in Unreal Engine on the owner's PC, shown assembled and exploded. Main parts only.
Assumed use (not confirmed): showing the build off.

## Goals
- Parts, each a separate mesh: top, middle and bottom plates; four arms; side plates; rear module;
  aluminum O4 Pro head; O4 Pro camera and its transmitter unit; flight controller board;
  four motors; four props.
- Dark studio lighting; carbon weave, anodized metal and glass lens materials; colors matched to product photos.
- Stills: front three-quarter, top, and exploded with labels. An explode animation.

## Non-goals
Battery, wiring, screws and other small hardware. Machining or printing accuracy.

## Constraints
- No official CAD file has been found, so shapes come from photos, the manual and published specs.
- Frame: 171 mm wheelbase, 4 mm arms, 2 mm plates, 25.5 x 25.5 mm stack, 9-12 mm motor holes.
- Motors (1507), 3.5" props and the flight controller board are not in the frame kit; the board is generic.
- Camera and transmitter dimensions still need to be looked up.

## Sources
- Manual: https://spcdn.speedybee.cn/cdn/142107666636869632.pdf?attname=sbee_master3x_frame_manual-en.pdf
- Specs: https://www.getfpv.com/speedybee-master3x-modular-3-3-6-frame-kit.html
- Product: https://www.speedybee.com/speedybee-master3x-drone/

## Approaches
1. Blender in the cloud, export to Unreal. No PC needed, but the Unreal import cannot be tested there.
2. **Unreal on the owner's PC (chosen by the owner).** Built and rendered in the real engine; needs the PC connected.
3. AI mesh generator. Fast, but tends to give one fused shape that is hard to explode.

## Left to the builder
Unreal version and renderer settings, how meshes are generated (script or modeling tool), camera angles.

## Update, 2026-12-28
The owner asked for the build in the cloud session, so it was modelled and rendered with Blender (approach 1),
with an Unreal import script for the PC (Unreal is on the Z: drive; script untested). The owner's product photos
set the look: yellow printed parts, two O4 antennas, lettered motors, hex cut-outs, white studio. The model and
scripts are in `speedybee-master3x/`.
