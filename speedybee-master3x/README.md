# SpeedyBee Master 3X with DJI O4 Pro

A visual replica built from product photos supplied by the owner and published specs. There is no
official CAD, so shapes are approximations. Not for machining or printing.

- `parts/`: one GLB per part (25), plus `manifest.json` with names and explode offsets.
- `renders/`: Blender Cycles stills and the explode animation. These are **not** Unreal renders.
- `unreal/build_scene.py`: imports the parts into Unreal Engine 5 (**untested**).

## Unreal (on your PC)
1. Get this folder onto the PC (keep `parts/` and `unreal/` side by side).
2. Open any UE 5 project. Enable *Python Editor Script Plugin* (Edit > Plugins) and restart.
3. Tools > Execute Python Script > `unreal/build_scene.py`.
4. Open `/Game/Master3X/Explode` in Sequencer and press play. Pilot `cam_hero`, `cam_front` or `cam_top` for stills.

If the picture is too dark or bright, change Exposure Compensation on the `exposure` volume.

## Rebuild here
`pip install bpy pillow` (Python 3.11), then `python build_model.py stills && python label.py`.
