"""Run inside the Unreal Editor (UE 5.x): Tools > Execute Python Script.
Needs the "Python Editor Script Plugin" enabled. Imports the parts, makes materials,
builds a studio level with cameras and an "Explode" Level Sequence.
NOT yet tested in Unreal: it was written without access to an editor."""
import json, os, unreal

ROOT = os.path.dirname(os.path.abspath(__file__))
PARTS = os.path.join(ROOT, "..", "parts")
GAME = "/Game/Master3X"
tools = unreal.AssetToolsHelpers.get_asset_tools()
assets = unreal.EditorAssetLibrary
mel = unreal.MaterialEditingLibrary
actors = unreal.get_editor_subsystem(unreal.EditorActorSubsystem)
levels = unreal.get_editor_subsystem(unreal.LevelEditorSubsystem)

def import_file(path, dest):
    t = unreal.AssetImportTask()
    for k, v in dict(filename=os.path.abspath(path), destination_path=dest, automated=True,
                     replace_existing=True, save=True).items():
        t.set_editor_property(k, v)
    tools.import_asset_tasks([t])
    return [unreal.load_asset(p) for p in t.get_editor_property("imported_object_paths")]

# name: (colour, metallic, roughness, opacity)
SPEC = {
    "Carbon": ((.02, .02, .022), 0, .5, 1), "Anodized": ((.012, .012, .014), .85, .38, 1),
    "Aluminium": ((.55, .56, .58), 1, .28, 1), "TPU": ((.018, .018, .02), 0, .62, 1),
    "PCB": ((.008, .025, .018), .1, .4, 1), "Chip": ((.015, .015, .017), 0, .35, 1),
    "Gold": ((.8, .55, .16), 1, .3, 1), "Copper": ((.62, .2, .08), 1, .35, 1),
    "Bell": ((.028, .03, .034), 1, .24, 1), "Prop": ((.20, .215, .235), .25, .2, .68), "Yellow": ((.88, .66, .004), 0, .4, 1),
    "White": ((.75, .75, .75), 0, .45, 1),
    "Lens": ((.004, .007, .014), .2, .02, 1), "Glint": ((.01, .09, .07), .8, .1, 1), "DJIBody": ((.05, .052, .058), .6, .42, 1),
    "Floor": ((.6, .6, .62), 0, .5, 1),
}

def make_materials():
    weave = import_file(os.path.join(ROOT, "carbon_weave.png"), GAME + "/Textures")[0]
    out = {}
    for name, (col, metal, rough, opacity) in SPEC.items():
        path = f"{GAME}/Materials/M_{name}"
        m = unreal.load_asset(path) if assets.does_asset_exist(path) else \
            tools.create_asset(f"M_{name}", GAME + "/Materials", unreal.Material, unreal.MaterialFactoryNew())
        mel.delete_all_material_expressions(m)
        def const(value, prop):
            e = mel.create_material_expression(m, unreal.MaterialExpressionConstant, -350, 0)
            e.set_editor_property("r", value)
            mel.connect_material_property(e, "", prop)
        if name == "Carbon":
            e = mel.create_material_expression(m, unreal.MaterialExpressionTextureSample, -350, -200)
            e.set_editor_property("texture", weave)
            mel.connect_material_property(e, "RGB", unreal.MaterialProperty.MP_BASE_COLOR)
        else:
            e = mel.create_material_expression(m, unreal.MaterialExpressionConstant3Vector, -350, -200)
            e.set_editor_property("constant", unreal.LinearColor(*col, 1))
            mel.connect_material_property(e, "", unreal.MaterialProperty.MP_BASE_COLOR)
        const(metal, unreal.MaterialProperty.MP_METALLIC)
        const(rough, unreal.MaterialProperty.MP_ROUGHNESS)
        if opacity < 1:
            m.set_editor_property("blend_mode", unreal.BlendMode.BLEND_TRANSLUCENT)
            m.set_editor_property("translucency_lighting_mode", unreal.TranslucencyLightingMode.TLM_SURFACE_PER_PIXEL_LIGHTING)
            m.set_editor_property("two_sided", True)
            const(opacity, unreal.MaterialProperty.MP_OPACITY)
        mel.recompile_material(m)
        assets.save_loaded_asset(m)
        out[name] = m
    return out

def spawn(cls_or_asset, loc=unreal.Vector(0, 0, 0), rot=unreal.Rotator(0, 0, 0), label=None):
    f = actors.spawn_actor_from_class if isinstance(cls_or_asset, type) else actors.spawn_actor_from_object
    a = f(cls_or_asset, loc, rot)
    a.set_editor_property("tags", ["m3x"])
    if label:
        a.set_actor_label(label)
    return a

def main():
    level = GAME + "/L_Master3X"
    if assets.does_asset_exist(level):
        levels.load_level(level)
        for a in actors.get_all_level_actors():
            if "m3x" in [str(t) for t in a.tags]:
                actors.destroy_actor(a)
    else:
        levels.new_level(level)

    mats = make_materials()
    manifest = json.load(open(os.path.join(PARTS, "manifest.json")))
    parts = {}
    for p in manifest:
        imported = import_file(os.path.join(PARTS, p["name"] + ".glb"), f"{GAME}/Parts/{p['name']}")
        mesh = next(a for a in imported if isinstance(a, unreal.StaticMesh))
        a = spawn(mesh, label=p["name"])
        comp = a.static_mesh_component
        comp.set_mobility(unreal.ComponentMobility.MOVABLE)
        for i, slot in enumerate(mesh.get_editor_property("static_materials")):
            key = str(slot.get_editor_property("material_slot_name"))
            match = next((n for n in mats if key.startswith(n)), None)
            if match:
                comp.set_material(i, mats[match])
            else:
                unreal.log_warning(f"{p['name']}: no material for slot {key}")
        parts[p["name"]] = (a, p["explode_mm"])

    # Work out the model's forward/right axes from where the importer actually put things.
    def centre(n):
        return parts[n][0].get_actor_bounds(False)[0]
    c = centre("o4_camera")
    fwd = unreal.Vector(c.x, c.y, 0).normal()
    side = centre("prop_fr")
    side = unreal.Vector(side.x, side.y, 0)
    right = (side - fwd * side.dot(fwd)).normal()
    up = unreal.Vector(0, 0, 1)
    def at(x, y, z):  # model millimetres -> Unreal centimetres
        return right * (x * .1) + fwd * (y * .1) + up * (z * .1)

    # studio
    plane = unreal.load_asset("/Engine/BasicShapes/Plane")
    floor = spawn(plane, at(0, 0, -90), label="floor")
    floor.set_actor_scale3d(unreal.Vector(30, 30, 1))
    floor.static_mesh_component.set_material(0, mats["Floor"])
    def rect(label, pos, candela, size, colour):
        loc = at(*pos)
        a = spawn(unreal.RectLight, loc, unreal.MathLibrary.find_look_at_rotation(loc, at(0, 0, 10)), label)
        l = a.rect_light_component
        l.set_mobility(unreal.ComponentMobility.MOVABLE)
        l.set_editor_property("intensity_units", unreal.LightUnits.CANDELAS)
        l.set_intensity(candela)
        l.set_editor_property("source_width", size)
        l.set_editor_property("source_height", size)
        l.set_light_color(unreal.LinearColor(*colour, 1))
    rect("key", (-300, 250, 420), 2.0, 30, (1, 1, 1))
    rect("fill", (420, 50, 160), 0.9, 20, (.75, .85, 1))
    rect("rim", (0, -400, 200), 2.2, 25, (1, .86, .72))
    sky = spawn(unreal.SkyLight, at(0, 0, 500), label="sky")
    sky.light_component.set_intensity(0.3)
    ppv = spawn(unreal.PostProcessVolume, label="exposure")
    ppv.set_editor_property("unbound", True)
    s = ppv.get_editor_property("settings")
    for k, v in dict(auto_exposure_method=unreal.AutoExposureMethod.AEM_MANUAL,
                     auto_exposure_apply_physical_camera_exposure=False, auto_exposure_bias=0.0).items():
        s.set_editor_property("override_" + k, True)
        s.set_editor_property(k, v)
    ppv.set_editor_property("settings", s)

    def camera(label, pos, target, lens):
        loc = at(*pos)
        a = spawn(unreal.CineCameraActor, loc, unreal.MathLibrary.find_look_at_rotation(loc, at(*target)), label)
        cc = a.get_cine_camera_component()
        fb = cc.get_editor_property("filmback")
        fb.set_editor_property("sensor_width", 36.0)
        fb.set_editor_property("sensor_height", 20.25)
        cc.set_editor_property("filmback", fb)
        cc.set_editor_property("current_focal_length", float(lens))
        fs = cc.get_editor_property("focus_settings")
        fs.set_editor_property("focus_method", unreal.CameraFocusMethod.DISABLE)
        cc.set_editor_property("focus_settings", fs)
        return a
    camera("cam_hero", (-300, 470, 190), (0, 0, 12), 89)
    camera("cam_front", (0, 460, 460), (0, -6, 8), 80)
    camera("cam_top", (0, -1, 620), (0, 0, 0), 70)
    cam_x = camera("cam_exploded", (860, 300, 560), (0, 6, 12), 70)

    # explode animation: 120 frames at 30 fps
    if assets.does_asset_exist(GAME + "/Explode"):
        assets.delete_asset(GAME + "/Explode")
    seq = tools.create_asset("Explode", GAME, unreal.LevelSequence, unreal.LevelSequenceFactoryNew())
    seq.set_display_rate(unreal.FrameRate(30, 1))
    seq.set_playback_start(0)
    seq.set_playback_end(120)
    for name, (a, ex) in parts.items():
        track = seq.add_possessable(a).add_track(unreal.MovieScene3DTransformTrack)
        sec = track.add_section()
        sec.set_range(0, 120)
        ch = sec.get_all_channels()
        for i in range(6, 9):
            ch[i].set_default(1.0)
        off = at(*ex)
        for i, v in enumerate((off.x, off.y, off.z)):
            ch[i].add_key(unreal.FrameNumber(0), 0.0)
            ch[i].add_key(unreal.FrameNumber(20), 0.0)
            ch[i].add_key(unreal.FrameNumber(100), v)
    cam_binding = seq.add_possessable(cam_x)
    cut = seq.add_track(unreal.MovieSceneCameraCutTrack).add_section()
    cut.set_range(0, 120)
    cut.set_camera_binding_id(seq.get_binding_id(cam_binding))
    assets.save_loaded_asset(seq)
    levels.save_current_level()
    unreal.log("Master 3X: done. Open /Game/Master3X/Explode and press play.")

main()
