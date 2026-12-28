"""Builds the SpeedyBee Master 3X (O4 Pro) model, one GLB per part, plus Cycles renders.
Run: python build_model.py [parts|stills|anim]   (needs the `bpy` package, Python 3.11)
Units are millimetres here; +Y is the nose, +Z is up."""
import bpy, bmesh, math, json, sys, os
from mathutils import Vector, Matrix

HERE = os.path.dirname(os.path.abspath(__file__))
S = 0.001  # mm -> m
bpy.ops.wm.read_factory_settings(use_empty=True)
scene = bpy.context.scene

# ---------- materials ----------
def mat(name, color, metal=0.0, rough=0.5, trans=0.0, coat=0.0):
    m = bpy.data.materials.new(name); m.use_nodes = True
    b = m.node_tree.nodes["Principled BSDF"]
    for k, v in {"Base Color": (*color, 1), "Metallic": metal, "Roughness": rough,
                 "Transmission Weight": trans, "Coat Weight": coat}.items():
        b.inputs[k].default_value = v
    return m

def carbon():
    m = mat("Carbon", (.012, .012, .013), 0, .5)
    m.node_tree.nodes["Principled BSDF"].inputs["Specular IOR Level"].default_value = .18
    nt = m.node_tree; b = nt.nodes["Principled BSDF"]
    tc = nt.nodes.new("ShaderNodeTexCoord"); mp = nt.nodes.new("ShaderNodeMapping")
    mp.inputs["Rotation"].default_value[2] = math.radians(45)
    ck = nt.nodes.new("ShaderNodeTexChecker"); ck.inputs["Scale"].default_value = 900
    ck.inputs["Color1"].default_value = (.012, .012, .013, 1)
    ck.inputs["Color2"].default_value = (.032, .033, .036, 1)
    nt.links.new(tc.outputs["Object"], mp.inputs[0]); nt.links.new(mp.outputs[0], ck.inputs[0])
    nt.links.new(ck.outputs[0], b.inputs["Base Color"])
    return m

M = dict(carbon=carbon(),
         alu=mat("Anodized", (.012, .012, .014), .85, .38),
         silver=mat("Aluminium", (.55, .56, .58), 1, .28),
         tpu=mat("TPU", (.018, .018, .02), 0, .62),
         pcb=mat("PCB", (.008, .025, .018), .1, .4),
         chip=mat("Chip", (.015, .015, .017), 0, .35),
         gold=mat("Gold", (.8, .55, .16), 1, .3),
         copper=mat("Copper", (.62, .2, .08), 1, .35),
         bell=mat("Bell", (.028, .03, .034), 1, .24),
         prop=mat("Prop", (.20, .215, .235), .25, .2, trans=.32),
         anodised_green=mat("Glint", (.01, .09, .07), .8, .1),
         yellow=mat("Yellow", (.88, .66, .004), 0, .4),
         white=mat("White", (.75, .75, .75), 0, .45),
         glass=mat("Lens", (.004, .007, .014), .2, .02, coat=1),
         dji=mat("DJIBody", (.05, .052, .058), .6, .42))

# ---------- geometry helpers ----------
def obj(name, bm, m):
    me = bpy.data.meshes.new(name); bm.normal_update(); bm.to_mesh(me); bm.free()
    o = bpy.data.objects.new(name, me); scene.collection.objects.link(o)
    me.materials.append(m); return o

def prism(pts, z0, z1, m, name="p"):
    bm = bmesh.new()
    vs = [bm.verts.new((x, y, z0)) for x, y in pts]
    f = bm.faces.new(vs)
    top = bmesh.ops.extrude_face_region(bm, geom=[f])["geom"]
    bmesh.ops.translate(bm, verts=[v for v in top if isinstance(v, bmesh.types.BMVert)], vec=(0, 0, z1 - z0))
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    return obj(name, bm, m)

def rrect(cx, cy, w, h, r, n=5):
    pts = []
    for sx, sy, a in ((1, 1, 0), (-1, 1, 90), (-1, -1, 180), (1, -1, 270)):
        for i in range(n + 1):
            t = math.radians(a + 90 * i / n)
            pts.append((cx + sx * (w / 2 - r) + r * math.cos(t), cy + sy * (h / 2 - r) + r * math.sin(t)))
    return pts

def box(c, size, m, r=0.0):
    o = prism(rrect(c[0], c[1], size[0], size[1], max(r, .01)), c[2] - size[2] / 2, c[2] + size[2] / 2, m)
    return o

def cyl(c, r, h, m, axis="Z", r2=None, seg=48):
    bm = bmesh.new()
    bmesh.ops.create_cone(bm, cap_ends=True, segments=seg, radius1=r, radius2=r if r2 is None else r2, depth=h)
    R = {"Z": Matrix(), "Y": Matrix.Rotation(-math.pi / 2, 4, "X"), "X": Matrix.Rotation(math.pi / 2, 4, "Y")}[axis]
    bmesh.ops.transform(bm, matrix=Matrix.Translation(c) @ R, verts=bm.verts)
    return obj("c", bm, m)

def tube(a, b, r, m):
    a, b = Vector(a), Vector(b); d = b - a
    bm = bmesh.new()
    bmesh.ops.create_cone(bm, cap_ends=True, segments=16, radius1=r, radius2=r, depth=d.length)
    bmesh.ops.transform(bm, matrix=Matrix.Translation((a + b) / 2) @ d.to_track_quat("Z", "Y").to_matrix().to_4x4(), verts=bm.verts)
    return obj("t", bm, m)

def cut(o, cutters):
    for c in cutters:
        md = o.modifiers.new("b", "BOOLEAN"); md.object = c; md.operation = "DIFFERENCE"; md.solver = "EXACT"
        bpy.context.view_layer.objects.active = o
        bpy.ops.object.modifier_apply(modifier=md.name)
        bpy.data.objects.remove(c)
    return o

def hole(x, y, d): return cyl((x, y, 8), d / 2, 40, M["chip"], seg=24)
def slot(x, y, w, h, r): return prism(rrect(x, y, w, h, r), -12, 30, M["chip"])

def text(body, size, loc, xdir, updir, m, wrap=None):
    """Raised lettering. wrap=(cx, cy, radius) bends it around a vertical cylinder."""
    cu = bpy.data.curves.new("t", "FONT"); cu.body = body; cu.size = size; cu.extrude = .12
    cu.align_x = "CENTER"; cu.align_y = "CENTER"
    o = bpy.data.objects.new("t", cu); scene.collection.objects.link(o)
    bpy.ops.object.select_all(action="DESELECT"); o.select_set(True); bpy.context.view_layer.objects.active = o
    bpy.ops.object.convert(target="MESH"); o = bpy.context.view_layer.objects.active
    me = o.data
    if wrap:
        cx, cy, rad, ang, z = wrap
        for v in me.vertices:
            a = ang + v.co.x / rad; rr = rad + v.co.z
            v.co = (cx + rr * math.cos(a), cy + rr * math.sin(a), z + v.co.y)
    else:
        X, Y = Vector(xdir).normalized(), Vector(updir).normalized(); Z = X.cross(Y)
        me.transform(Matrix.Translation(loc) @ Matrix((X, Y, Z)).transposed().to_4x4())
    me.materials.clear(); me.materials.append(m); return o

PARTS = []  # (file, label, object, explode_mm (x,y,z))
def part(fname, label, objs, explode, bevel=0.35):
    for o in objs:
        if bevel:
            md = o.modifiers.new("bv", "BEVEL"); md.width = bevel; md.segments = 2
            md.limit_method = "ANGLE"; md.angle_limit = math.radians(40)
        bpy.context.view_layer.objects.active = o
        for md in list(o.modifiers):
            bpy.ops.object.modifier_apply(modifier=md.name)
    bpy.ops.object.select_all(action="DESELECT")
    for o in objs: o.select_set(True)
    bpy.context.view_layer.objects.active = objs[0]
    if len(objs) > 1: bpy.ops.object.join()
    o = bpy.context.view_layer.objects.active
    o.name = fname
    o.data.transform(o.matrix_world); o.matrix_world = Matrix()
    PARTS.append((fname, label, o, explode))
    return o

# ---------- frame ----------
MX, MY = 65.0, 55.5                      # motor centres: 171 mm diagonal
STACK = 12.75                            # 25.5 mm pattern
CORNERS = [(sx, sy) for sx in (-1, 1) for sy in (-1, 1)]
TAG = {(-1, 1): ("fl", "front left"), (1, 1): ("fr", "front right"), (-1, -1): ("rl", "rear left"), (1, -1): ("rr", "rear right")}
stack_holes = lambda d=2.2: [hole(sx * STACK, sy * STACK, d) for sx, sy in CORNERS]

bottom = prism([(-13, 30), (13, 30), (19, 18), (19, -18), (13, -31), (-13, -31), (-19, -18), (-19, 18)], 0, 2, M["carbon"])
cut(bottom, stack_holes() + [slot(0, 0, 14, 16, 4), slot(0, 20, 12, 7, 3), slot(0, -21, 12, 8, 3)])
part("bottom_plate", "Bottom plate (2 mm)", [bottom], (0, 0, -34))

mid = prism([(-15, 27), (15, 27), (20, 17), (20, -19), (13, -40), (-13, -40), (-20, -19), (-20, 17)], 6, 8, M["carbon"])
cut(mid, stack_holes() + [slot(0, 0, 17, 17, 5), slot(0, 19.5, 15, 6, 2.5), slot(0, -27, 11, 14, 4)])
part("middle_plate", "Middle plate (2 mm)", [mid], (0, 0, -6))

top = prism([(-12, 33), (12, 33), (18, 22), (17, -24), (13, -49), (-13, -49), (-17, -24), (-18, 22)], 19, 21, M["carbon"])
def hexa(x, y, r): return prism([(x + r * math.cos(k * math.pi / 3), y + r * math.sin(k * math.pi / 3)) for k in range(6)], -12, 30, M["chip"])
cut(top, [hexa(0, -5, 7), hexa(0, -20, 4.5), hexa(0, 8, 3.6)]
    + [slot(x, y, 2.6, 10, 1.2) for x in (-11, 11) for y in (12, -6, -23)]
    + [slot(0, -33, 14, 4, 1.8), slot(0, 24, 14, 6, 2.5)]
    + [hole(x, y, 2.2) for x, y in ((-14, 21), (14, 21), (-12, -36), (12, -36))])
deco = []
for y, r in ((-5, 10), (-20, 7)):
    h_ = prism([(r * math.cos(k * math.pi / 3), y + r * math.sin(k * math.pi / 3)) for k in range(6)], 20.9, 21.5, M["tpu"])
    cut(h_, [hexa(0, y, r - 2.6)]); deco.append(h_)
deco += [cyl((sx * 14.5, y, 21.6), 1.9, 1.2, M["bell"]) for sx in (-1, 1) for y in (4, -17)]
logos = deco + [text("SpeedyBee", 3.6, (sx * 15.6, -12, 21.05), (0, sx, 0), (-sx, 0, 0), M["yellow"]) for sx in (-1, 1)]
part("top_plate", "Top plate, 2 mm carbon", [top], (0, 0, 50))
for o in logos: o.parent = None
PARTS[-1][2].select_set(True)
bpy.ops.object.select_all(action="DESELECT")
for o in logos + [PARTS[-1][2]]: o.select_set(True)
bpy.context.view_layer.objects.active = PARTS[-1][2]; bpy.ops.object.join()

for sx, sy in CORNERS:
    m = Vector((sx * MX, sy * MY)); r = Vector((sx * 8, sy * 8)); u = (m - r).normalized(); n = Vector((-u.y, u.x))
    ring = [m + 9 * Vector((math.cos(math.atan2(u.y, u.x) + math.radians(t)), math.sin(math.atan2(u.y, u.x) + math.radians(t))))
            for t in range(-130, 131, 13)]
    pts = [r - u * 3 + n * 7, r + u * 14 + n * 6.5, r + u * 40 + n * 4] + ring[::-1] + [r + u * 40 - n * 4, r + u * 14 - n * 6.5, r - u * 3 - n * 7]
    a = prism([tuple(p) for p in pts], 2, 6, M["carbon"])
    ang = math.atan2(u.y, u.x)
    mh = [hole(m.x + 6 * math.cos(ang + k * math.pi / 2), m.y + 6 * math.sin(ang + k * math.pi / 2), 2.1) for k in range(4)]
    cut(a, [hole(sx * STACK, sy * STACK, 2.2), hole(m.x, m.y, 6)] + mh)
    def fp(f, g): q = m + u * f + n * g; return (q.x, q.y)
    foot = prism([fp(-15, 4.5), fp(-6, 10.5), fp(7, 11), fp(12, 6), fp(12, -6), fp(7, -11), fp(-6, -10.5), fp(-15, -4.5)], -2.5, 2, M["yellow"])
    cut(foot, [hole(m.x, m.y, 7)])
    heel = prism([fp(3, 8), fp(9, 7), fp(9, -7), fp(3, -8)], -7, -2.5, M["yellow"])
    guard = prism([fp(-46, 2.6), fp(-10, 2.6), fp(-10, -2.6), fp(-46, -2.6)], 6, 7.8, M["tpu"])
    clamp = prism([fp(-70, 8.5), fp(-55, 7), fp(-48, 4), fp(-48, -4), fp(-55, -7), fp(-70, -8.5)], .5, 6.6, M["yellow"])
    cut(clamp, [prism([fp(-75, 4.4), fp(-40, 4.4), fp(-40, -4.4), fp(-75, -4.4)], 1.9, 6.1, M["yellow"])])
    t, name = TAG[(sx, sy)]
    part(f"arm_{t}", "Arm, 4 mm carbon" if t == "fr" else "", [a, foot, heel, guard, clamp], (sx * 46, sy * 40, -20), .5)

    # motor 1507
    x, y = m.x, m.y
    base = cyl((x, y, 7.1), 9.4, 2.2, M["alu"])
    stator = cyl((x, y, 11), 7.6, 5.6, M["copper"])
    bell = cyl((x, y, 13.4), 9.9, 7.6, M["bell"])
    cap = cyl((x, y, 18), 9.9, 1.6, M["bell"], r2=7.6)
    cut(cap, [hole(x + 5.6 * math.cos(k * math.pi / 3), y + 5.6 * math.sin(k * math.pi / 3), 4.6) for k in range(6)])
    cut(bell, [box((x + 9.6 * math.cos(k * math.pi / 3 + .5), y + 9.6 * math.sin(k * math.pi / 3 + .5), 16.2), (4.6, 4.6, 1.6), M["bell"], .7) for k in range(6)])
    coils = [cyl((x + 5.6 * math.cos(k * math.pi / 3), y + 5.6 * math.sin(k * math.pi / 3), 16.4), 2.1, 2.6, M["copper"], seg=16) for k in range(6)]
    band = cyl((x, y, 9.3), 10, .7, M["silver"]); cut(band, [cyl((x, y, 9.3), 8.9, 3, M["silver"])])
    face = math.atan2(sy * .35 + .8, sx * .65)
    words = [text("SpeedyBee", 3.5, None, None, None, M["white"], (x, y, 9.95, face, 14.2)),
             text("CE FC RoHS", 1.3, None, None, None, M["white"], (x, y, 9.95, face, 12.2)),
             text("1507", 4.2, None, None, None, M["white"], (x, y, 9.95, face - .12, 10.6))]
    for i in range(6):
        t_ = face + .3 + (i // 2) * .07
        q = box((x + 9.95 * math.cos(t_), y + 9.95 * math.sin(t_), 10.6 + (.6 if (i + i // 2) % 2 else -.6)), (.6, .6, 1.2), M["white"], .05)
        words.append(q)
    shaft = cyl((x, y, 21.5), 1.0, 7, M["silver"])
    part(f"motor_{t}", "1507 motor" if t == "rr" else "", [base, stator, bell, cap, band, shaft] + coils + words, (sx * 46, sy * 40, 12), 0)

    # 3.5 in tri-blade prop
    spin = 1 if sx * sy > 0 else -1
    blades = [cyl((x, y, 21.2), 5.2, 5, M["prop"]), cyl((x, y, 24.2), 4.6, 1.2, M["prop"])] + [cyl((x + dx, y, 25.1), 1.3, 1.1, M["bell"]) for dx in (-2.4, 2.4)]
    for k in range(3):
        rows = 28; bm = bmesh.new(); prev = None
        for i in range(rows + 1):
            f = i / rows; rad = 4 + 40.4 * f
            chord = 6 + 7 * math.sin(math.pi * min(1, f / .9) * .85) if f < .86 else 9.6 * math.sqrt(max(.04, 1 - ((f - .86) / .14) ** 2))
            sweep = math.radians(5) * math.sin(math.pi * f) - math.radians(3) * f * f
            pitch = math.radians(24 - 16 * f)
            th = k * 2 * math.pi / 3 + spin * sweep + {(-1, 1): .4, (1, 1): 1.1, (-1, -1): 1.7, (1, -1): .1}[(sx, sy)]
            rd = Vector((math.cos(th), math.sin(th), 0)); tg = Vector((-rd.y, rd.x, 0)) * spin
            c = Vector((x, y, 21.3)) + rd * rad
            half = (tg * math.cos(pitch) + Vector((0, 0, math.sin(pitch)))) * chord / 2
            up = Vector((0, 0, .45 * (1 - .5 * f)))
            cur = [bm.verts.new(c + v) for v in (half, up, -half, -up)]
            if prev:
                for j in range(4): bm.faces.new((prev[j], prev[(j + 1) % 4], cur[(j + 1) % 4], cur[j]))
            else: bm.faces.new(cur[::-1])
            prev = cur
        bm.faces.new(prev); bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
        for f in bm.faces: f.smooth = True
        bl = obj("b", bm, M["prop"])
        bpy.context.view_layer.objects.active = bl; bl.select_set(True)
        bpy.ops.object.shade_smooth_by_angle(angle=math.radians(50)); bl.select_set(False)
        blades.append(bl)
    part(f"prop_{t}", "3.5 in prop" if t == "rr" else "", blades, (sx * 50, sy * 44, 68), 0)

# ---------- standoffs, side plates ----------
posts = []
for x, y in ((-14, 21), (14, 21), (-12, -36), (12, -36)):
    posts += [cyl((x, y, 13.5), 2.1, 11, M["silver"]), cyl((x, y, 22), 1.9, 1.2, M["bell"])]
part("standoffs", "M2 standoffs", posts, (0, 0, 27), .2)

for sx, t in ((-1, "l"), (1, "r")):
    p = prism([(y, z) for y, z in ((-27, 8), (24, 8), (30, 12), (22, 19), (-18, 19), (-27, 14))], *sorted((sx * 17.2, sx * 19.4)), M["yellow"])
    p.data.transform(Matrix(((0, 0, 1, 0), (1, 0, 0, 0), (0, 1, 0, 0), (0, 0, 0, 1))))
    cut(p, [cyl((sx * 18, y, z), 1.1, 8, M["chip"], "X", seg=16) for y in (6, 11, 16) for z in (11.5, 15.5)]
        + [box((sx * 18, y, 13.5), (8, 9, 4), M["chip"], 1.6) for y in (-16, -5)])
    sill = prism([(sx * 15, 30), (sx * 22, 20), (sx * 22, -18), (sx * 15, -30)], 3, 6, M["yellow"])
    wedge = prism([(sx * 14, 24), (sx * 27, 27), (sx * 19, 46), (sx * 14, 50)], 2, 6, M["yellow"])
    part(f"side_plate_{t}", "Yellow side plate" if t == "r" else "", [p, sill, wedge], (sx * 46, -4, 20), .25)

# ---------- flight controller (generic AIO, 36.5 mm) ----------
pcb = prism([(-13, 18.25), (13, 18.25), (18.25, 13), (18.25, -13), (13, -18.25), (-13, -18.25), (-18.25, -13), (-18.25, 13)], 10, 11.2, M["pcb"])
cut(pcb, stack_holes(3.4))
fc = [pcb, box((0, 0, 11.9), (9, 9, 1.4), M["chip"], .5), box((0, -15, 12.6), (9, 7, 2.8), M["silver"], 1),
      box((0, 9, 11.6), (4, 4, .8), M["chip"], .3)]
for sx, sy in CORNERS:
    fc += [cyl((sx * STACK, sy * STACK, 10.6), 2.6, 2.6, M["tpu"]), box((sx * 9.5, sy * 4.5, 11.8), (5, 6, 1.2), M["chip"], .4)]
    fc += [box((sx * (16.7), sy * (4 + 3 * i), 11.35), (1.8, 1.8, .3), M["gold"], .2) for i in range(3)]
for i in range(10):
    fc.append(box((-9 + 2 * i, 15.6, 11.5), (1, 1.8, .6), M["gold"], .1))
part("flight_controller", "AIO flight controller", fc, (0, 0, 12), .15)

# ---------- O4 Pro air unit ----------
# transmission module 33.5 x 33.5 x 13, camera 25.55 (L) x 20 (W) x 23.3 (H)  (DJI specs)
vt = [box((0, 44, 11.5), (33.5, 33.5, 10.6), M["dji"], 3)]
vt += [box((i, 44, 18), (1.5, 29, 3), M["dji"], .5) for i in (-12, -9, -6, 6, 9, 12)]
vt += [box((0, 44, 17.2), (7.5, 29, 1.4), M["chip"], .3), box((-1.6, 50, 18.1), (2, 9, .4), M["gold"], .1)]
vt += [cyl((sx * 10, 27.2, 11.5), 1.8, 2.4, M["gold"], "Y") for sx in (-1, 1)]
part("o4_transmitter", "O4 Pro transmission module", vt, (0, 30, 56), .3)

cy, cz = 71.5, 13.5
cam = [box((0, cy - 3, cz), (23, 18, 23), M["dji"], 5),
       cyl((0, cy + 7.4, cz), 11.2, 3, M["bell"], "Y"), cyl((0, cy + 11, cz), 10.2, 4.6, M["dji"], "Y"),
       cyl((0, cy + 13.6, cz), 9.2, .8, M["bell"], "Y"), cyl((0, cy + 14.1, cz), 7, .5, M["glass"], "Y", r2=6),
       cyl((0, cy + 14.4, cz), 2.6, .3, M["anodised_green"], "Y")]
cam += [cyl((sx * 10.4, cy - 3, cz), 2, 1.2, M["silver"], "X") for sx in (-1, 1)]
part("o4_camera", "DJI O4 Pro camera", cam, (0, 76, 36), .3)

# ---------- aluminium O4 Pro head ----------
def side_prism(pts_yz, x0, x1, m):
    o = prism([(y, z) for y, z in pts_yz], x0, x1, m)
    o.data.transform(Matrix(((0, 0, 1, 0), (1, 0, 0, 0), (0, 1, 0, 0), (0, 0, 0, 1))))
    return o
head = []
for sx in (-1, 1):
    c = side_prism([(22, 4), (62, 1), (82, 2), (89, 8), (89, 19), (83, 27), (68, 29), (52, 23), (22, 21)],
                   *sorted((sx * 17.0, sx * 19.6)), M["alu"])
    cut(c, [cyl((sx * 18, 68.5, 13.5), 3.2, 10, M["alu"], "X"), side_prism([(75, 5), (84, 6), (85, 18), (78, 24), (74, 16)], sx * 18 - 6, sx * 18 + 6, M["alu"])]
        + [box((sx * 18, y, 11.5), (10, 6, 8), M["alu"], 2.4) for y in (31, 40, 49)])
    spacer = box((sx * 13.8, 68.5, 13.5), (6.6, 10, 10), M["tpu"], 1.5)
    bolt = cyl((sx * 20, 68.5, 13.5), 2.2, 1.4, M["silver"], "X")
    head += [c, spacer, bolt]
for sx in (-1, 1):
    head.append(text("dji", 6.5, (sx * 19.75, 58, 13), (0, sx, 0), (0, 0, 1), M["white"]))
head += [cyl((0, 34, 24), 1.9, 37, M["alu"], "X")] + [box((sx * 17.5, 34, 22), (4, 6, 8), M["alu"], 1.4) for sx in (-1, 1)]
head += [box((0, 40, 3.6), (34.4, 30, 1.8), M["alu"], 1), box((0, 76, 3.4), (34.4, 7, 2), M["alu"], .8)]
part("o4_head", "Aluminium O4 Pro head", head, (0, 62, -8), 0)

# ---------- O4 antennas (flared caps on angled stalks) ----------
for sx, t in ((-1, "l"), (1, "r")):
    a, b, c = Vector((sx * 15, 36, 20)), Vector((sx * 21, 24, 30)), Vector((sx * 30, 8, 40))
    d = (c - b).normalized()
    def cone(f0, f1, r0, r1, m):
        p0, p1 = c + d * f0, c + d * f1
        o = cyl((0, 0, 0), r0, f1 - f0, m, r2=r1)
        o.data.transform(Matrix.Translation((p0 + p1) / 2) @ d.to_track_quat("Z", "Y").to_matrix().to_4x4()); return o
    ant = [tube(a, b, 3.1, M["tpu"]), tube(b, c, 1.3, M["chip"]), cone(0, 3, 2.6, 4.2, M["tpu"]),
           cone(3, 16, 5.8, 7.6, M["tpu"]), cone(16, 17.4, 7.6, 6.2, M["tpu"])]
    mid_ = (a + b) / 2; up_ = (b - a).normalized()
    ant.append(text("DJI  O4", 2.4, mid_ + Vector((0, 3.15, 1.2)), up_, Vector((-sx, 0, 0)), M["white"]))
    part(f"antenna_{t}", "O4 antenna" if t == "l" else "", ant, (sx * 66, -6, 66), 0)
    for poly in PARTS[-1][2].data.polygons: poly.use_smooth = True
    bpy.ops.object.shade_smooth_by_angle(angle=math.radians(40))

# ---------- rear module (GPS block, receiver antenna) ----------
rear = [box((0, -52, 11), (25, 13, 8), M["tpu"], 3), box((0, -49, 17), (20.5, 20.5, 4), M["tpu"], 2.5),
        box((0, -49, 19.4), (17, 17, 1), M["chip"], 1), text("GPS", 4.6, (0, -54.5, 20), (-1, 0, 0), (0, -1, 0), M["yellow"])]
rear += [cyl((0, -46, 20), 1.1, .5, M["gold"])]
for r in (2.6, 4.4):
    ring = cyl((0, -46, 20), r, .5, M["gold"]); cut(ring, [cyl((0, -46, 20), r - .8, 4, M["gold"]), box((0, -52, 20), (20, 12, 6), M["gold"])])
    rear.append(ring)
for sx in (-1, 1):
    rear.append(tube((sx * 10, -38, 11), (sx * 31, -36, 11), .8, M["chip"]))
for o in rear[1:]:
    o.data.transform(Matrix.Translation((0, -7, 0)) @ o.matrix_world); o.matrix_world = Matrix()
part("rear_module", "Rear GPS mount", rear, (0, -62, 14), 0)

# ---------- export ----------
os.makedirs(f"{HERE}/parts", exist_ok=True)
for name, label, o, ex in PARTS:
    o.data.transform(Matrix.Scale(S, 4))
    bm = bmesh.new(); bm.from_mesh(o.data); uv = bm.loops.layers.uv.verify()
    for f in bm.faces:  # box-projected UVs, 1 UV unit = 14 mm
        ax = max(range(3), key=lambda i: abs(f.normal[i])); i, j = [k for k in range(3) if k != ax]
        for l in f.loops: l[uv].uv = (l.vert.co[i] / .014, l.vert.co[j] / .014)
    bm.to_mesh(o.data); bm.free()
    bpy.ops.object.select_all(action="DESELECT"); o.select_set(True)
    bpy.ops.export_scene.gltf(filepath=f"{HERE}/parts/{name}.glb", use_selection=True, export_format="GLB")
json.dump([{"name": n, "label": l, "explode_mm": e} for n, l, o, e in PARTS], open(f"{HERE}/parts/manifest.json", "w"), indent=1)
print("parts:", len(PARTS))

# ---------- studio ----------
def look(o, at):
    o.rotation_euler = (Vector(at) - o.location).to_track_quat("-Z", "Y").to_euler()
def area(loc, energy, size, color=(1, 1, 1)):
    l = bpy.data.lights.new("a", "AREA"); l.energy = energy; l.size = size; l.color = color
    o = bpy.data.objects.new("a", l); scene.collection.objects.link(o); o.location = loc; look(o, (0, 0, .01)); return o
area((-.3, .25, .42), 3.2, .3); area((.42, .05, .2), 2.0, .25); area((0, -.4, .22), 2.6, .25); area((.05, .35, .08), .8, .15)
wd = bpy.data.worlds.new("w"); scene.world = wd; wd.use_nodes = True
nt = wd.node_tree; bg = nt.nodes["Background"]; bg.inputs[0].default_value = (.55, .56, .58, 1); bg.inputs[1].default_value = .55
white = nt.nodes.new("ShaderNodeBackground"); white.inputs[0].default_value = (.985, .985, .985, 1); white.inputs[1].default_value = 1.12
lp = nt.nodes.new("ShaderNodeLightPath"); mix = nt.nodes.new("ShaderNodeMixShader")
nt.links.new(lp.outputs["Is Camera Ray"], mix.inputs[0]); nt.links.new(bg.outputs[0], mix.inputs[1])
nt.links.new(white.outputs[0], mix.inputs[2]); nt.links.new(mix.outputs[0], nt.nodes["World Output"].inputs[0])
cam_data = bpy.data.cameras.new("cam"); cam_data.lens = 85
camera = bpy.data.objects.new("cam", cam_data); scene.collection.objects.link(camera); scene.camera = camera
scene.render.engine = "CYCLES"; scene.cycles.device = "CPU"; scene.cycles.use_denoising = True
scene.view_settings.view_transform = "Standard"; scene.view_settings.exposure = -.05

def pose(t):
    for n, l, o, e in PARTS: o.location = Vector(e) * S * t
def shoot(path, eye, at, w, h, samples, lens=85):
    camera.location = eye; look(camera, at); cam_data.lens = lens
    scene.render.resolution_x, scene.render.resolution_y = w, h
    scene.cycles.samples = samples; scene.render.filepath = path
    bpy.ops.render.render(write_still=True)

mode = sys.argv[1] if len(sys.argv) > 1 else "parts"
os.makedirs(f"{HERE}/renders", exist_ok=True)
if mode in ("stills", "draft"):
    w, h, n = (900, 675, 24) if mode == "draft" else (1800, 1350, 128)
    pose(0)
    shoot(f"{HERE}/renders/match_34.png", (-.30, .47, .19), (0, 0, .012), h, h, n, 89)
    shoot(f"{HERE}/renders/match_front.png", (0, .46, .46), (0, -.006, .008), h, h, n, 80)
    if os.environ.get("MATCH_ONLY"): sys.exit(0)
    shoot(f"{HERE}/renders/top.png", (0, -.001, .66), (0, 0, 0), w, h, n)
    pose(1)
    shoot(f"{HERE}/renders/exploded.png", (.90, .32, .62), (0, .006, .02), int(h * 16 / 9), h, n, 68)
    from bpy_extras.object_utils import world_to_camera_view
    bpy.context.view_layer.update()
    anchors = []
    for name, label, o, e in PARTS:
        if label:
            c = sum((Vector(b) for b in o.bound_box), Vector()) / 8 + o.location
            if name == "standoffs": c = Vector((14 * S, 21 * S, 13.5 * S)) + o.location
            v = world_to_camera_view(scene, camera, c)
            anchors.append({"label": label, "x": v.x, "y": 1 - v.y})
    json.dump(anchors, open(f"{HERE}/renders/anchors.json", "w"))
if mode == "anim":
    out = sys.argv[2]
    for i in range(48):
        t = min(1, max(0, (i - 6) / 34)); pose(t * t * (3 - 2 * t))
        a = math.radians(38 + 24 * i / 47)
        shoot(f"{out}/f{i:03}.png", (.98 * math.sin(a), .98 * math.cos(a), .52), (0, 0, .014), 960, 720, 32, 80)
