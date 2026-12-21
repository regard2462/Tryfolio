# Title image of the README in Blender: three 3D phones with real screens, portfolio in front in the middle,
# copytrading and globe behind it and turned toward the middle. Phone model as in tools/video/szene.py.
# Invocation: blender --background --factory-startup --python titel_blender.py -- <folder with depot/copytrading/globus.webp> <ziel.png>
# At the end <ziel.png>.fertig is created (the Blender launcher from the Microsoft Store does not wait for the end).
import math
import os
import sys

import bpy

BILDER, ZIEL = sys.argv[sys.argv.index("--") + 1:][:2]

bpy.ops.wm.read_factory_settings(use_empty=True)
szene = bpy.context.scene
for name in ("BLENDER_EEVEE_NEXT", "BLENDER_EEVEE"):
    try:
        szene.render.engine = name
        break
    except TypeError:
        continue
szene.render.resolution_x = 3600
szene.render.resolution_y = 1650
szene.render.resolution_percentage = 100
szene.render.image_settings.file_format = "PNG"
szene.render.film_transparent = False
szene.view_settings.view_transform = "Standard"
try:
    szene.eevee.taa_render_samples = 64
except AttributeError:
    pass

welt = bpy.data.worlds.new("Welt")
szene.world = welt
welt.use_nodes = True
hg = next(n for n in welt.node_tree.nodes if n.type == "BACKGROUND")
hg.inputs[0].default_value = (0.0122, 0.0116, 0.0152, 1)


def material_koerper():
    m = bpy.data.materials.new("Gehaeuse")
    m.use_nodes = True
    p = next(n for n in m.node_tree.nodes if n.type == "BSDF_PRINCIPLED")
    p.inputs["Base Color"].default_value = (0.05, 0.05, 0.058, 1)
    p.inputs["Metallic"].default_value = 0.85
    p.inputs["Roughness"].default_value = 0.32
    return m


def material_glas():
    m = bpy.data.materials.new("Glasrand")
    m.use_nodes = True
    p = next(n for n in m.node_tree.nodes if n.type == "BSDF_PRINCIPLED")
    p.inputs["Base Color"].default_value = (0.004, 0.004, 0.005, 1)
    p.inputs["Roughness"].default_value = 0.12
    return m


def material_bildschirm(datei):
    m = bpy.data.materials.new("Bildschirm")
    m.use_nodes = True
    nt = m.node_tree
    p = next(n for n in nt.nodes if n.type == "BSDF_PRINCIPLED")
    p.inputs["Base Color"].default_value = (0, 0, 0, 1)
    # Matte screen without reflection, the image itself glows
    p.inputs["Roughness"].default_value = 0.8
    p.inputs["Specular IOR Level" if "Specular IOR Level" in p.inputs else "Specular"].default_value = 0.0
    tex = nt.nodes.new("ShaderNodeTexImage")
    tex.image = bpy.data.images.load(datei, check_existing=True)
    tex.interpolation = "Cubic"
    tex.extension = "EXTEND"
    emi = p.inputs.get("Emission Color") or p.inputs.get("Emission")
    nt.links.new(tex.outputs["Color"], emi)
    if "Emission Strength" in p.inputs:
        p.inputs["Emission Strength"].default_value = 1.0
    return m


B, H, T = 0.78, 1.66, 0.085
SB, SH = 0.72, 1.60


def rundes_rechteck(breite, hoehe, radius, y, segmente=14):
    # Surface with rounded corners in the XZ plane, view from -Y, with UV over the whole surface
    punkte = []
    for cx, cz, start in ((breite / 2 - radius, hoehe / 2 - radius, 0), (-breite / 2 + radius, hoehe / 2 - radius, 90),
                          (-breite / 2 + radius, -hoehe / 2 + radius, 180), (breite / 2 - radius, -hoehe / 2 + radius, 270)):
        for i in range(segmente + 1):
            w = math.radians(start + 90 * i / segmente)
            punkte.append((cx + radius * math.cos(w), y, cz + radius * math.sin(w)))
    netz = bpy.data.meshes.new("Flaeche")
    netz.from_pydata(punkte, [], [list(range(len(punkte)))])
    uv = netz.uv_layers.new(name="UV")
    for schleife in netz.loops:
        x, _, z = punkte[schleife.vertex_index]
        uv.data[schleife.index].uv = (x / breite + 0.5, z / hoehe + 0.5)
    netz.update()
    obj = bpy.data.objects.new("Flaeche", netz)
    szene.collection.objects.link(obj)
    # View from -Y: turn the normal to the front
    netz.flip_normals()
    return obj


def telefon(name, datei, x, y, z, drehung, kipp=0.0):
    halter = bpy.data.objects.new(name, None)
    szene.collection.objects.link(halter)
    halter.location = (x, y, z)
    halter.rotation_euler = (math.radians(kipp), 0, math.radians(drehung))
    # Housing: rounded base area, extruded to thickness, edges slightly beveled
    k = rundes_rechteck(B, H, 0.118, 0.0, 20)
    dick = k.modifiers.new("Dicke", "SOLIDIFY")
    dick.thickness = T
    dick.offset = 0.0
    bev = k.modifiers.new("Rundung", "BEVEL")
    bev.width = 0.014
    bev.segments = 6
    bev.limit_method = "ANGLE"
    k.data.materials.append(material_koerper())
    for f in k.data.polygons:
        f.use_smooth = True
    k.parent = halter
    # Round the upright edges more strongly: own rounded glass surface in front, the screen on top of it
    glas = rundes_rechteck(B - 0.026, H - 0.026, 0.106, -T / 2 - 0.0008)
    glas.data.materials.append(material_glas())
    glas.parent = halter
    schirm = rundes_rechteck(SB, SH, 0.085, -T / 2 - 0.0016)
    schirm.data.materials.append(material_bildschirm(datei))
    schirm.parent = halter
    # Side buttons
    for zt, ht in ((0.36, 0.2), (0.1, 0.11)):
        bpy.ops.mesh.primitive_cube_add(size=1, location=(B / 2 + 0.004, 0, zt))
        t = bpy.context.object
        t.scale = (0.012, 0.03, ht)
        bpy.ops.object.transform_apply(scale=True)
        tb = t.modifiers.new("Rundung", "BEVEL")
        tb.width = 0.005
        tb.segments = 4
        t.data.materials.append(k.data.materials[0])
        t.parent = halter
    return halter


def bild(name):
    return os.path.join(BILDER, name + ".webp")


telefon("Mitte", bild("depot"), 0.0, -0.55, 0.0, 0)
telefon("Links", bild("copytrading"), -0.98, 0.6, 0.02, 32)
telefon("Rechts", bild("globus"), 0.98, 0.6, 0.02, -32)

bpy.ops.object.camera_add(location=(0, -7.6, 0.42), rotation=(math.radians(87.2), 0, 0))
kam = bpy.context.object
kam.data.lens = 62
kam.data.sensor_fit = "HORIZONTAL"
szene.camera = kam
for ort, energie, groesse, rot in [((-3.4, -4.2, 3.4), 950, 5, (55, 0, -38)), ((3.6, -2.6, 1.6), 380, 3, (70, 0, 55)),
                                   ((0, 2.8, 2.4), 420, 4, (-60, 0, 0)), ((0, -3.0, 4.5), 260, 6, (25, 0, 0))]:
    bpy.ops.object.light_add(type="AREA", location=ort)
    l = bpy.context.object
    l.data.energy = energie
    l.data.size = groesse
    l.rotation_euler = tuple(math.radians(v) for v in rot)

szene.render.filepath = ZIEL
bpy.ops.render.render(write_still=True)
with open(ZIEL + ".fertig", "w") as f:
    f.write("1")
