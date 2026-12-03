import { GodotFileEntry } from './types';

export function buildCharacterFiles(): GodotFileEntry[] {
  const builderGd = `extends Node3D
class_name RealisticFemaleBuilder

# Builds an anatomically proportioned, articulated 3D realistic female RPG heroine
# using lofted SurfaceTool meshes, procedural PBR skin/eye/leather/steel textures,
# subsurface scattering, and layered flowing hair.
# Also supports optional custom GLB override at res://assets/models/heroine.glb.

const CUSTOM_GLB_PATH := "res://assets/models/heroine.glb"

var joints: Dictionary = {}
var hair_strands: Array[Node3D] = []
var cloak_panels: Array[Node3D] = []
var slash_arc: MeshInstance3D


func build_heroine(profile: Dictionary) -> Dictionary:
\tfor child in get_children():
\t\tchild.queue_free()
\tjoints.clear()
\thair_strands.clear()
\tcloak_panels.clear()

\tif ResourceLoader.exists(CUSTOM_GLB_PATH):
\t\tvar packed := load(CUSTOM_GLB_PATH) as PackedScene
\t\tif packed:
\t\t\tvar custom_model := packed.instantiate()
\t\t\tadd_child(custom_model)
\t\t\treturn {"custom_glb": true, "root": custom_model}

\tvar skin_col: Color = profile.get("skin_color", Color(0.86, 0.65, 0.51))
\tvar hair_col: Color = profile.get("hair_color", Color(0.24, 0.14, 0.09))
\tvar eye_col: Color = profile.get("eye_color", Color(0.18, 0.48, 0.43))
\tvar hair_style: String = str(profile.get("hair_style", "long_wavy"))
\tvar armor_pri: Color = profile.get("armor_primary", Color(0.43, 0.11, 0.16))
\tvar armor_sec: Color = profile.get("armor_secondary", Color(0.15, 0.12, 0.14))
\tvar armor_met: Color = profile.get("armor_metal", Color(0.77, 0.80, 0.85))
\tvar armor_acc: Color = profile.get("armor_accent", Color(0.85, 0.64, 0.29))
\tvar cloak_col: Color = profile.get("cloak_color", Color(0.33, 0.08, 0.12))

\t# Materials (PBR + Subsurface Scattering for Realistic Skin)
\tvar mat_skin := _make_skin_material(skin_col)
\tvar mat_lip := _make_skin_material(skin_col.lerp(Color(0.66, 0.24, 0.26), 0.42))
\tmat_lip.roughness = 0.28
\tvar mat_hair := _make_hair_material(hair_col)
\tvar mat_eye := _make_eye_material(eye_col)
\tvar mat_sclera := _make_simple_pbr(Color(0.96, 0.95, 0.94), 0.12, 0.0)
\tvar mat_leather := _make_leather_material(armor_sec)
\tvar mat_corset := _make_leather_material(armor_pri)
\tvar mat_steel := _make_steel_material(armor_met)
\tvar mat_gold := _make_steel_material(armor_acc)
\tmat_gold.roughness = 0.22
\tvar mat_cloak := _make_fabric_material(cloak_col)

\t# Joint Hierarchy (Realistic 1.70m Female Proportions)
\tvar hips := _add_joint("Hips", self, Vector3(0.0, 0.95, 0.0))
\tvar spine := _add_joint("Spine", hips, Vector3(0.0, 0.12, 0.0))
\tvar chest := _add_joint("Chest", spine, Vector3(0.0, 0.18, 0.0))
\tvar neck := _add_joint("Neck", chest, Vector3(0.0, 0.23, 0.0))
\tvar head := _add_joint("Head", neck, Vector3(0.0, 0.11, 0.01))

\t# Pelvis & Sculpted Corset Skirt / Tassets
\t_add_mesh(hips, _loft_ellipse([
\t\t[0.08, 0.145, 0.105, 0.0],
\t\t[0.02, 0.165, 0.118, 0.015],
\t\t[-0.08, 0.148, 0.105, 0.01]
\t], 22), mat_leather)

\t# Pleated Battle Skirt Panels (Layered front/back/side tassets)
\tfor s_idx in range(6):
\t\tvar ang := float(s_idx) * TAU / 6.0
\t\tvar tasset := _add_joint("Tasset_%d" % s_idx, hips, Vector3(sin(ang) * 0.145, -0.02, cos(ang) * 0.105))
\t\ttasset.rotation.y = ang
\t\tvar panel := _loft_box_panel(0.14, 0.34, 0.018, 0.08)
\t\t_add_mesh(tasset, panel, mat_corset if s_idx % 2 == 0 else mat_leather, Vector3(0, -0.17, 0.01))
\t\tcloak_panels.append(tasset)

\t# Sculpted Female Torso (Waist -> Ribcage -> Bust -> Clavicle)
\t_add_mesh(spine, _loft_ellipse([
\t\t[-0.04, 0.132, 0.095, 0.0],
\t\t[0.04, 0.112, 0.085, 0.004],
\t\t[0.14, 0.132, 0.098, 0.008]
\t], 24), mat_corset)

\t_add_mesh(chest, _loft_ellipse([
\t\t[-0.04, 0.132, 0.098, 0.008],
\t\t[0.05, 0.156, 0.118, 0.026],
\t\t[0.13, 0.162, 0.106, 0.012],
\t\t[0.21, 0.145, 0.084, 0.0]
\t], 24), mat_corset)

\t# Exposed Realistic Collarbone / Upper Neckline Skin
\t_add_mesh(chest, _loft_ellipse([
\t\t[0.15, 0.125, 0.075, 0.006],
\t\t[0.22, 0.095, 0.062, 0.0]
\t], 20), mat_skin)

\t# Gold Trim Breastplate Accent & Belt Buckle
\t_add_mesh(chest, _loft_ellipse([
\t\t[0.08, 0.158, 0.116, 0.016],
\t\t[0.105, 0.161, 0.117, 0.016]
\t], 20), mat_gold)
\t_add_mesh(hips, _make_belt_buckle(), mat_gold, Vector3(0.0, 0.06, 0.118))

\t# Neck
\t_add_mesh(neck, _loft_ellipse([
\t\t[-0.02, 0.056, 0.056, 0.0],
\t\t[0.06, 0.048, 0.049, 0.0],
\t\t[0.12, 0.051, 0.053, 0.005]
\t], 18), mat_skin)

\t# Sculpted Realistic Female Head & Facial Features
\t_add_mesh(head, _build_sculpted_head(), mat_skin)
\t_build_face_details(head, mat_skin, mat_lip, mat_sclera, mat_eye, mat_hair)

\t# Layered Hair System
\t_build_hair(head, mat_hair, mat_gold, hair_style)

\t# Billowing Ranger Cloak
\tvar cloak_pivot := _add_joint("CloakPivot", chest, Vector3(0.0, 0.20, -0.09))
\t_add_mesh(cloak_pivot, _loft_box_panel(0.38, 0.92, 0.022, 0.16), mat_cloak, Vector3(0.0, -0.46, -0.02))
\tcloak_panels.append(cloak_pivot)

\t# Arms (Left & Right) + Articulated Pauldrons + Leather Bracers
\tfor side in [-1.0, 1.0]:
\t\tvar s_name := "L" if side < 0.0 else "R"
\t\tvar shoulder := _add_joint("Shoulder" + s_name, chest, Vector3(side * 0.175, 0.185, 0.0))
\t\tvar pauldron := _loft_ellipse([
\t\t\t[0.04, 0.068, 0.072, 0.0],
\t\t\t[0.0, 0.082, 0.086, 0.0],
\t\t\t[-0.05, 0.065, 0.068, 0.0]
\t\t], 16)
\t\t_add_mesh(shoulder, pauldron, mat_steel, Vector3(side * 0.015, 0.01, 0.0))

\t\tvar upper_arm := _add_joint("UpperArm" + s_name, shoulder, Vector3(side * 0.02, -0.02, 0.0))
\t\t_add_mesh(upper_arm, _loft_ellipse([
\t\t\t[0.0, 0.048, 0.048, 0.0],
\t\t\t[-0.14, 0.041, 0.042, 0.0],
\t\t\t[-0.27, 0.036, 0.036, 0.0]
\t\t], 16), mat_skin)

\t\tvar forearm := _add_joint("Forearm" + s_name, upper_arm, Vector3(0.0, -0.27, 0.0))
\t\t_add_mesh(forearm, _loft_ellipse([
\t\t\t[0.0, 0.036, 0.036, 0.0],
\t\t\t[-0.09, 0.039, 0.037, 0.0],
\t\t\t[-0.24, 0.028, 0.026, 0.0]
\t\t], 16), mat_leather)

\t\tvar hand := _add_joint("Hand" + s_name, forearm, Vector3(0.0, -0.25, 0.0))
\t\t_add_mesh(hand, _loft_ellipse([
\t\t\t[0.0, 0.026, 0.020, 0.0],
\t\t\t[-0.07, 0.030, 0.016, 0.0],
\t\t\t[-0.13, 0.018, 0.010, 0.0]
\t\t], 12), mat_skin)

\t\tif side > 0.0:
\t\t\tvar weapon_socket := _add_joint("WeaponSocket", hand, Vector3(0.0, -0.08, 0.02))
\t\t\t_build_longsword(weapon_socket, mat_steel, mat_gold, mat_leather)

\t# Legs (Left & Right) + Realistic Thighs + Knee-High Leather Boots
\tfor side in [-1.0, 1.0]:
\t\tvar s_name := "L" if side < 0.0 else "R"
\t\tvar thigh := _add_joint("Thigh" + s_name, hips, Vector3(side * 0.095, -0.05, 0.0))
\t\t_add_mesh(thigh, _loft_ellipse([
\t\t\t[0.02, 0.082, 0.084, 0.0],
\t\t\t[-0.18, 0.068, 0.070, 0.005],
\t\t\t[-0.41, 0.051, 0.052, 0.0]
\t\t], 18), mat_skin)

\t\tvar shin := _add_joint("Shin" + s_name, thigh, Vector3(0.0, -0.42, 0.0))
\t\t# Upper knee guard
\t\t_add_mesh(shin, _loft_ellipse([
\t\t\t[0.03, 0.054, 0.056, 0.008],
\t\t\t[-0.04, 0.052, 0.054, 0.004]
\t\t], 14), mat_steel)
\t\t# Sculpted leather boot with calf curve
\t\t_add_mesh(shin, _loft_ellipse([
\t\t\t[-0.02, 0.053, 0.055, 0.0],
\t\t\t[-0.14, 0.056, 0.058, -0.008],
\t\t\t[-0.31, 0.039, 0.041, 0.0],
\t\t\t[-0.41, 0.037, 0.040, 0.0]
\t\t], 16), mat_leather)

\t\tvar foot := _add_joint("Foot" + s_name, shin, Vector3(0.0, -0.42, 0.0))
\t\t_add_mesh(foot, _loft_ellipse([
\t\t\t[0.01, 0.038, 0.042, 0.02],
\t\t\t[-0.04, 0.044, 0.095, 0.045],
\t\t\t[-0.06, 0.040, 0.088, 0.045]
\t\t], 14), mat_leather)

\t# Glowing Sword Slash Arc Mesh (hidden until attack)
\tslash_arc = _build_slash_arc(armor_acc)
\tadd_child(slash_arc)
\tslash_arc.visible = false

\treturn {
\t\t"custom_glb": false,
\t\t"joints": joints,
\t\t"hair_strands": hair_strands,
\t\t"cloak_panels": cloak_panels,
\t\t"slash_arc": slash_arc
\t}


func _add_joint(j_name: String, parent_node: Node3D, pos: Vector3) -> Node3D:
\tvar n := Node3D.new()
\tn.name = j_name
\tn.position = pos
\tparent_node.add_child(n)
\tjoints[j_name] = n
\treturn n


func _add_mesh(parent_node: Node3D, mesh: Mesh, mat: Material, offset: Vector3 = Vector3.ZERO) -> MeshInstance3D:
\tvar mi := MeshInstance3D.new()
\tmi.mesh = mesh
\tmi.material_override = mat
\tmi.position = offset
\tmi.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_ON
\tparent_node.add_child(mi)
\treturn mi


func _build_sculpted_head() -> ArrayMesh:
\t# Anatomically contoured female head profile (chin -> jaw -> cheeks -> brow -> crown)
\treturn _loft_ellipse([
\t\t[0.00, 0.036, 0.042, 0.018],
\t\t[0.03, 0.062, 0.068, 0.022],
\t\t[0.075, 0.074, 0.082, 0.018],
\t\t[0.125, 0.078, 0.088, 0.012],
\t\t[0.175, 0.076, 0.086, 0.004],
\t\t[0.215, 0.062, 0.072, -0.004],
\t\t[0.240, 0.025, 0.030, -0.006]
\t], 24)


func _build_face_details(head: Node3D, mat_skin: Material, mat_lip: Material, mat_sclera: Material, mat_eye: Material, mat_hair: Material) -> void:
\t# Delicate nose bridge
\tvar nose := PrismMesh.new()
\tnose.size = Vector3(0.018, 0.042, 0.024)
\tvar nose_mi := _add_mesh(head, nose, mat_skin, Vector3(0.0, 0.105, 0.086))
\tnose_mi.rotation.x = deg_to_rad(-18.0)

\t# Sculpted lips
\tvar upper_lip := SphereMesh.new()
\tupper_lip.radius = 0.017
\tupper_lip.height = 0.014
\tvar ul_mi := _add_mesh(head, upper_lip, mat_lip, Vector3(0.0, 0.066, 0.081))
\tul_mi.scale = Vector3(1.35, 0.65, 0.65)

\tvar lower_lip := SphereMesh.new()
\tlower_lip.radius = 0.016
\tlower_lip.height = 0.014
\tvar ll_mi := _add_mesh(head, lower_lip, mat_lip, Vector3(0.0, 0.056, 0.079))
\tll_mi.scale = Vector3(1.2, 0.72, 0.68)

\t# Eyes (Sclera + Textured Iris/Pupil + Upper Eyelash/Brow Arch)
\tfor side in [-1.0, 1.0]:
\t\tvar eye_x := side * 0.031
\t\tvar sclera := SphereMesh.new()
\t\tsclera.radius = 0.0135
\t\tsclera.height = 0.024
\t\t_add_mesh(head, sclera, mat_sclera, Vector3(eye_x, 0.128, 0.074))

\t\tvar iris := SphereMesh.new()
\t\tiris.radius = 0.0085
\t\tiris.height = 0.014
\t\tvar iris_mi := _add_mesh(head, iris, mat_eye, Vector3(eye_x, 0.128, 0.083))
\t\tiris_mi.scale = Vector3(1.0, 1.0, 0.55)

\t\t# Eyebrow arch
\t\tvar brow := BoxMesh.new()
\t\tbrow.size = Vector3(0.030, 0.0045, 0.006)
\t\tvar brow_mi := _add_mesh(head, brow, mat_hair, Vector3(eye_x, 0.148, 0.084))
\t\tbrow_mi.rotation.z = side * deg_to_rad(-8.0)

\t\t# Ears
\t\tvar ear := SphereMesh.new()
\t\tear.radius = 0.015
\t\tear.height = 0.034
\t\tvar ear_mi := _add_mesh(head, ear, mat_skin, Vector3(side * 0.076, 0.118, -0.002))
\t\tear_mi.scale = Vector3(0.45, 1.0, 0.75)


func _build_hair(head: Node3D, mat_hair: Material, mat_gold: Material, hair_style: String) -> void:
\t# Crown hair cap
\tvar cap := _loft_ellipse([
\t\t[0.115, 0.078, 0.088, -0.012],
\t\t[0.175, 0.083, 0.094, -0.006],
\t\t[0.222, 0.068, 0.078, -0.005],
\t\t[0.252, 0.025, 0.032, -0.006]
\t], 20)
\t_add_mesh(head, cap, mat_hair)

\t# Side face-framing bangs
\tfor side in [-1.0, 1.0]:
\t\tvar bang := _loft_ellipse([
\t\t\t[0.0, 0.026, 0.018, 0.0],
\t\t\t[-0.08, 0.022, 0.016, 0.005],
\t\t\t[-0.17, 0.010, 0.010, 0.012]
\t\t], 10)
\t\tvar b_pivot := _add_joint("Bang_" + str(int(side)), head, Vector3(side * 0.062, 0.185, 0.052))
\t\t_add_mesh(b_pivot, bang, mat_hair)
\t\thair_strands.append(b_pivot)

\tif hair_style == "high_ponytail":
\t\t_add_mesh(head, TorusMesh.new(), mat_gold, Vector3(0.0, 0.19, -0.09)).scale = Vector3(0.03, 0.03, 0.03)
\t\tvar tail := _add_joint("HairTail", head, Vector3(0.0, 0.19, -0.095))
\t\t_add_mesh(tail, _loft_ellipse([
\t\t\t[0.0, 0.032, 0.032, 0.0],
\t\t\t[-0.16, 0.052, 0.045, -0.04],
\t\t\t[-0.42, 0.028, 0.028, -0.07]
\t\t], 14), mat_hair)
\t\thair_strands.append(tail)
\telse:
\t\t# Long wavy layered strands or braided crown
\t\tvar strand_count := 5
\t\tfor i in range(strand_count):
\t\t\tvar t := float(i) / float(strand_count - 1) - 0.5
\t\t\tvar pivot := _add_joint("HairBack_%d" % i, head, Vector3(t * 0.11, 0.16, -0.068 + absf(t) * 0.025))
\t\t\tvar len_scale := 0.44 if hair_style == "long_wavy" else 0.34
\t\t\tvar strand := _loft_ellipse([
\t\t\t\t[0.0, 0.036, 0.026, 0.0],
\t\t\t\t[-len_scale * 0.45, 0.042, 0.030, -0.035],
\t\t\t\t[-len_scale, 0.022, 0.018, -0.05]
\t\t\t], 12)
\t\t\t_add_mesh(pivot, strand, mat_hair)
\t\t\thair_strands.append(pivot)


func _build_longsword(socket: Node3D, mat_steel: Material, mat_gold: Material, mat_leather: Material) -> void:
\t# Handle
\tvar grip := CylinderMesh.new()
\tgrip.top_radius = 0.015
\tgrip.bottom_radius = 0.014
\tgrip.height = 0.22
\tvar grip_mi := _add_mesh(socket, grip, mat_leather, Vector3(0.0, 0.0, 0.02))
\tgrip_mi.rotation.x = deg_to_rad(90.0)

\t# Pommel
\tvar pommel := SphereMesh.new()
\tpommel.radius = 0.024
\tpommel.height = 0.048
\t_add_mesh(socket, pommel, mat_gold, Vector3(0.0, 0.0, -0.10))

\t# Crossguard
\tvar guard := BoxMesh.new()
\tguard.size = Vector3(0.22, 0.024, 0.032)
\t_add_mesh(socket, guard, mat_gold, Vector3(0.0, 0.0, 0.13))

\t# Tapered Steel Blade
\tvar blade := _loft_ellipse([
\t\t[0.0, 0.028, 0.007, 0.0],
\t\t[0.62, 0.021, 0.005, 0.0],
\t\t[0.84, 0.004, 0.002, 0.0]
\t], 8)
\tvar blade_mi := _add_mesh(socket, blade, mat_steel, Vector3(0.0, 0.0, 0.145))
\tblade_mi.rotation.x = deg_to_rad(90.0)


func _build_slash_arc(accent_col: Color) -> MeshInstance3D:
\tvar st := SurfaceTool.new()
\tst.begin(Mesh.PRIMITIVE_TRIANGLES)
\tvar segs := 20
\tvar r_in := 0.95
\tvar r_out := 1.75
\tfor i in range(segs):
\t\tvar a0 := lerpf(-1.25, 1.25, float(i) / float(segs))
\t\tvar a1 := lerpf(-1.25, 1.25, float(i + 1) / float(segs))
\t\tvar u0 := float(i) / float(segs)
\t\tvar u1 := float(i + 1) / float(segs)
\t\tvar p0 := Vector3(sin(a0) * r_in, 1.05, cos(a0) * r_in)
\t\tvar p1 := Vector3(sin(a0) * r_out, 1.05, cos(a0) * r_out)
\t\tvar p2 := Vector3(sin(a1) * r_out, 1.05, cos(a1) * r_out)
\t\tvar p3 := Vector3(sin(a1) * r_in, 1.05, cos(a1) * r_in)
\t\tst.set_uv(Vector2(u0, 0.0)); st.add_vertex(p0)
\t\tst.set_uv(Vector2(u0, 1.0)); st.add_vertex(p1)
\t\tst.set_uv(Vector2(u1, 1.0)); st.add_vertex(p2)
\t\tst.set_uv(Vector2(u0, 0.0)); st.add_vertex(p0)
\t\tst.set_uv(Vector2(u1, 1.0)); st.add_vertex(p2)
\t\tst.set_uv(Vector2(u1, 0.0)); st.add_vertex(p3)
\tst.generate_normals()
\tvar mi := MeshInstance3D.new()
\tmi.mesh = st.commit()
\tvar shader := load("res://shaders/slash_trail.gdshader") as Shader
\tif shader:
\t\tvar sm := ShaderMaterial.new()
\t\tsm.shader = shader
\t\tsm.set_shader_parameter("trail_color", accent_col)
\t\tmi.material_override = sm
\treturn mi


func _loft_ellipse(rings: Array, segs: int) -> ArrayMesh:
\t# rings: [[y, rx, rz, z_offset], ...]
\tvar st := SurfaceTool.new()
\tst.begin(Mesh.PRIMITIVE_TRIANGLES)
\tfor r in range(rings.size() - 1):
\t\tvar a: Array = rings[r]
\t\tvar b: Array = rings[r + 1]
\t\tfor s in range(segs):
\t\t\tvar th0 := float(s) * TAU / float(segs)
\t\t\tvar th1 := float((s + 1) % segs) * TAU / float(segs)
\t\t\tvar v0 := Vector3(cos(th0) * float(a[1]), float(a[0]), sin(th0) * float(a[2]) + float(a[3]))
\t\t\tvar v1 := Vector3(cos(th1) * float(a[1]), float(a[0]), sin(th1) * float(a[2]) + float(a[3]))
\t\t\tvar v2 := Vector3(cos(th1) * float(b[1]), float(b[0]), sin(th1) * float(b[2]) + float(b[3]))
\t\t\tvar v3 := Vector3(cos(th0) * float(b[1]), float(b[0]), sin(th0) * float(b[2]) + float(b[3]))
\t\t\tvar u0 := float(s) / float(segs)
\t\t\tvar u1 := float(s + 1) / float(segs)
\t\t\tvar w0 := float(r) / float(rings.size() - 1)
\t\t\tvar w1 := float(r + 1) / float(rings.size() - 1)
\t\t\tst.set_uv(Vector2(u0, w0)); st.add_vertex(v0)
\t\t\tst.set_uv(Vector2(u1, w0)); st.add_vertex(v1)
\t\t\tst.set_uv(Vector2(u1, w1)); st.add_vertex(v2)
\t\t\tst.set_uv(Vector2(u0, w0)); st.add_vertex(v0)
\t\t\tst.set_uv(Vector2(u1, w1)); st.add_vertex(v2)
\t\t\tst.set_uv(Vector2(u0, w1)); st.add_vertex(v3)
\tst.generate_normals()
\tst.generate_tangents()
\treturn st.commit()


func _loft_box_panel(w: float, h: float, d: float, flare: float) -> ArrayMesh:
\treturn _loft_ellipse([
\t\t[h * 0.5, w * 0.5, d * 0.5, 0.0],
\t\t[0.0, (w + flare * 0.5) * 0.5, d * 0.55, -0.015],
\t\t[-h * 0.5, (w + flare) * 0.5, d * 0.4, -0.03]
\t], 12)


func _make_belt_buckle() -> BoxMesh:
\tvar b := BoxMesh.new()
\tb.size = Vector3(0.06, 0.045, 0.018)
\treturn b


func _make_skin_material(base_col: Color) -> StandardMaterial3D:
\tvar mat := StandardMaterial3D.new()
\tmat.albedo_color = base_col
\tmat.albedo_texture = _gen_skin_texture(base_col)
\tmat.roughness = 0.44
\tmat.metallic = 0.0
\tmat.subsurf_scatter_enabled = true
\tmat.subsurf_scatter_strength = 0.45
\tmat.rim_enabled = true
\tmat.rim = 0.25
\tmat.rim_tint = 0.45
\treturn mat


func _make_hair_material(col: Color) -> StandardMaterial3D:
\tvar mat := StandardMaterial3D.new()
\tmat.albedo_color = col
\tmat.roughness = 0.34
\tmat.metallic = 0.12
\tmat.rim_enabled = true
\tmat.rim = 0.35
\treturn mat


func _make_eye_material(iris_col: Color) -> StandardMaterial3D:
\tvar mat := StandardMaterial3D.new()
\tmat.albedo_texture = _gen_iris_texture(iris_col)
\tmat.roughness = 0.08
\tmat.metallic = 0.05
\treturn mat


func _make_leather_material(col: Color) -> StandardMaterial3D:
\tvar mat := StandardMaterial3D.new()
\tmat.albedo_color = col
\tmat.albedo_texture = _gen_grain_texture(col, 0.07)
\tmat.roughness = 0.58
\tmat.metallic = 0.06
\treturn mat


func _make_steel_material(col: Color) -> StandardMaterial3D:
\tvar mat := StandardMaterial3D.new()
\tmat.albedo_color = col
\tmat.roughness = 0.26
\tmat.metallic = 0.88
\treturn mat


func _make_fabric_material(col: Color) -> StandardMaterial3D:
\tvar mat := StandardMaterial3D.new()
\tmat.albedo_color = col
\tmat.albedo_texture = _gen_grain_texture(col, 0.05)
\tmat.roughness = 0.82
\tmat.cull_mode = BaseMaterial3D.CULL_DISABLED
\treturn mat


func _make_simple_pbr(col: Color, rough: float, met: float) -> StandardMaterial3D:
\tvar mat := StandardMaterial3D.new()
\tmat.albedo_color = col
\tmat.roughness = rough
\tmat.metallic = met
\treturn mat


func _gen_skin_texture(base_col: Color) -> ImageTexture:
\tvar img := Image.create(64, 64, false, Image.FORMAT_RGBA8)
\tfor y in range(64):
\t\tfor x in range(64):
\t\t\tvar n := sin(float(x) * 0.7) * cos(float(y) * 0.7) * 0.02 + randf_range(-0.012, 0.012)
\t\t\timg.set_pixel(x, y, Color(
\t\t\t\tclampf(1.0 + n, 0.92, 1.05),
\t\t\t\tclampf(0.99 + n * 0.8, 0.90, 1.04),
\t\t\t\tclampf(0.98 + n * 0.6, 0.88, 1.03),
\t\t\t\t1.0
\t\t\t))
\treturn ImageTexture.create_from_image(img)


func _gen_grain_texture(base_col: Color, variance: float) -> ImageTexture:
\tvar img := Image.create(64, 64, false, Image.FORMAT_RGBA8)
\tfor y in range(64):
\t\tfor x in range(64):
\t\t\tvar n := randf_range(-variance, variance)
\t\t\timg.set_pixel(x, y, Color(
\t\t\t\tclampf(1.0 + n, 0.75, 1.15),
\t\t\t\tclampf(1.0 + n, 0.75, 1.15),
\t\t\t\tclampf(1.0 + n, 0.75, 1.15),
\t\t\t\t1.0
\t\t\t))
\treturn ImageTexture.create_from_image(img)


func _gen_iris_texture(iris_col: Color) -> ImageTexture:
\tvar img := Image.create(64, 64, false, Image.FORMAT_RGBA8)
\tvar center := Vector2(32.0, 32.0)
\tfor y in range(64):
\t\tfor x in range(64):
\t\t\tvar d := Vector2(float(x), float(y)).distance_to(center) / 32.0
\t\t\tvar ang := atan2(float(y) - 32.0, float(x) - 32.0)
\t\t\tvar fibers := 0.85 + 0.15 * sin(ang * 18.0)
\t\t\tif d < 0.34:
\t\t\t\timg.set_pixel(x, y, Color(0.04, 0.04, 0.05, 1.0))
\t\t\telif d < 0.85:
\t\t\t\timg.set_pixel(x, y, iris_col * fibers)
\t\t\telse:
\t\t\t\timg.set_pixel(x, y, iris_col.darkened(0.65))
\treturn ImageTexture.create_from_image(img)
`;

  const playerControllerGd = `extends CharacterBody3D
class_name PlayerController

const WALK_SPEED := 5.4
const SPRINT_SPEED := 8.6
const DODGE_SPEED := 12.2
const GRAVITY := 22.0

@onready var spring_arm: SpringArm3D = $CameraPivot/SpringArm3D
@onready var camera_pivot: Node3D = $CameraPivot
@onready var model_root: Node3D = $ModelRoot
@onready var attack_area: Area3D = $ModelRoot/AttackArea

var builder: RealisticFemaleBuilder
var rig: Dictionary = {}

# Touch & Mobile Input
var move_vector: Vector2 = Vector2.ZERO
var is_sprinting: bool = false

# Camera Orbit
var cam_yaw: float = 0.0
var cam_pitch: float = -0.32
var target_yaw: float = 0.0
var target_pitch: float = -0.32

# Combat & Locomotion State
enum State { IDLE, RUN, ATTACK, SKILL, DODGE, HURT }
var state: int = State.IDLE
var combo_step: int = 0
var combo_reset_timer: float = 0.0
var state_timer: float = 0.0
var dodge_dir: Vector3 = Vector3.FORWARD
var invuln_timer: float = 0.0
var skill_cooldown: float = 0.0
var anim_time: float = 0.0
var step_accum: float = 0.0
var nearby_interactable: Node = null


func _ready() -> void:
\tadd_to_group("player")
\tbuilder = RealisticFemaleBuilder.new()
\tbuilder.name = "HeroineRig"
\tmodel_root.add_child(builder)
\trig = builder.build_heroine(GameState.heroine_profile)


func set_move_input(vec: Vector2) -> void:
\tmove_vector = vec.limit_length(1.0)
\tis_sprinting = move_vector.length() > 0.88 and GameState.stamina > 6.0


func rotate_camera(delta_xy: Vector2) -> void:
\ttarget_yaw -= delta_xy.x * 0.0055
\ttarget_pitch = clampf(target_pitch - delta_xy.y * 0.0045, -1.05, 0.35)


func trigger_attack() -> void:
\tif state == State.DODGE or state == State.SKILL or GameState.hp <= 0.0:
\t\treturn
\tstate = State.ATTACK
\tcombo_step = (combo_step % 3) + 1
\tcombo_reset_timer = 1.15
\tstate_timer = 0.34 if combo_step < 3 else 0.44
\tAudioSynth.play_slash()

\t# Forward lunge
\tvar fwd := -model_root.global_transform.basis.z.normalized()
\tvelocity.x = fwd.x * 4.2
\tvelocity.z = fwd.z * 4.2

\tif rig.has("slash_arc") and rig["slash_arc"] != null:
\t\tvar arc: MeshInstance3D = rig["slash_arc"]
\t\tarc.visible = true
\t\tarc.rotation.z = deg_to_rad(-18.0 if combo_step == 1 else (22.0 if combo_step == 2 else 0.0))

\t_perform_melee_hit(1.0 if combo_step < 3 else 1.45)


func trigger_dodge() -> void:
\tif state == State.DODGE or GameState.hp <= 0.0:
\t\treturn
\tif not GameState.consume_stamina(24.0):
\t\treturn
\tstate = State.DODGE
\tstate_timer = 0.36
\tinvuln_timer = 0.38
\tvar move_dir := _get_camera_relative_move()
\tdodge_dir = move_dir if move_dir.length() > 0.1 else -model_root.global_transform.basis.z.normalized()
\tmodel_root.rotation.y = atan2(-dodge_dir.x, -dodge_dir.z)
\tAudioSynth.play_slash()


func trigger_skill() -> void:
\tif skill_cooldown > 0.0 or state == State.DODGE or GameState.hp <= 0.0:
\t\treturn
\tif GameState.mana < 25.0:
\t\tGameState.toast_message.emit(GameState.tr_text("المانا غير كافية", "Not enough Mana"))
\t\treturn
\tGameState.mana -= 25.0
\tGameState.stats_changed.emit()
\tskill_cooldown = 4.5
\tstate = State.SKILL
\tstate_timer = 0.48
\tAudioSynth.play_arcane()
\t_spawn_arcane_nova()

\tfor enemy in get_tree().get_nodes_in_group("enemies"):
\t\tif enemy.global_position.distance_to(global_position) <= 5.0 and enemy.has_method("apply_hit"):
\t\t\tvar push: Vector3 = (enemy.global_position - global_position).normalized()
\t\t\tenemy.apply_hit(GameState.get_total_attack() * 1.9, push * 7.5, true)


func trigger_interact() -> void:
\tif nearby_interactable and nearby_interactable.has_method("interact"):
\t\tnearby_interactable.interact(self)


func receive_damage(raw_dmg: float, knockback: Vector3) -> void:
\tif invuln_timer > 0.0 or GameState.hp <= 0.0:
\t\treturn
\tGameState.take_damage(raw_dmg)
\tinvuln_timer = 0.45
\tAudioSynth.play_hit()
\tvelocity += knockback
\tif GameState.hp <= 0.0:
\t\tGameState.toast_message.emit(GameState.tr_text("سقطت المحاربة! تمت إعادة الإحياء في المعبد", "Fallen! Respawned at Sanctuary"))
\t\tglobal_position = Vector3(0.0, 2.0, 0.0)
\t\tGameState.hp = GameState.max_hp
\t\tGameState.mana = GameState.max_mana
\t\tGameState.stats_changed.emit()


func _physics_process(delta: float) -> void:
\tanim_time += delta
\tif invuln_timer > 0.0:
\t\tinvuln_timer -= delta
\tif skill_cooldown > 0.0:
\t\tskill_cooldown = maxf(0.0, skill_cooldown - delta)
\tif combo_reset_timer > 0.0:
\t\tcombo_reset_timer -= delta
\t\tif combo_reset_timer <= 0.0:
\t\t\tcombo_step = 0

\t# Keyboard fallback for Desktop Godot testing
\tvar kb := Vector2(
\t\tInput.get_action_strength("ui_right") - Input.get_action_strength("ui_left"),
\t\tInput.get_action_strength("ui_down") - Input.get_action_strength("ui_up")
\t)
\tvar active_input := kb.normalized() if kb.length() > 0.1 else move_vector

\t# Smooth camera damping
\tcam_yaw = lerp_angle(cam_yaw, target_yaw, 14.0 * delta)
\tcam_pitch = lerpf(cam_pitch, target_pitch, 14.0 * delta)
\tcamera_pivot.rotation = Vector3(cam_pitch, cam_yaw, 0.0)

\t# Gravity
\tif not is_on_floor():
\t\tvelocity.y -= GRAVITY * delta
\telse:
\t\tvelocity.y = 0.0

\t# State machine
\tif state_timer > 0.0:
\t\tstate_timer -= delta
\t\tif state == State.DODGE:
\t\t\tvelocity.x = dodge_dir.x * DODGE_SPEED
\t\t\tvelocity.z = dodge_dir.z * DODGE_SPEED
\t\tif state_timer <= 0.0:
\t\t\tstate = State.IDLE
\t\t\tif rig.has("slash_arc") and rig["slash_arc"] != null:
\t\t\t\trig["slash_arc"].visible = false
\telse:
\t\tvar move_dir := _dir_from_input(active_input)
\t\tif move_dir.length() > 0.05:
\t\t\tstate = State.RUN
\t\t\tvar spd := SPRINT_SPEED if is_sprinting else WALK_SPEED
\t\t\tif is_sprinting:
\t\t\t\tGameState.consume_stamina(14.0 * delta)
\t\t\tvelocity.x = lerpf(velocity.x, move_dir.x * spd, 11.0 * delta)
\t\t\tvelocity.z = lerpf(velocity.z, move_dir.z * spd, 11.0 * delta)
\t\t\tvar target_angle := atan2(-move_dir.x, -move_dir.z)
\t\t\tmodel_root.rotation.y = lerp_angle(model_root.rotation.y, target_angle, 12.0 * delta)
\t\t\tstep_accum += delta * (1.8 if is_sprinting else 1.2)
\t\t\tif step_accum >= 0.48 and is_on_floor():
\t\t\t\tstep_accum = 0.0
\t\t\t\tAudioSynth.play_step()
\t\telse:
\t\t\tstate = State.IDLE
\t\t\tvelocity.x = lerpf(velocity.x, 0.0, 12.0 * delta)
\t\t\tvelocity.z = lerpf(velocity.z, 0.0, 12.0 * delta)

\tGameState.regenerate_resources(delta, is_sprinting and state == State.RUN)
\tmove_and_slide()
\t_animate_procedural_rig(delta)
\t_check_nearby_interactables()


func _dir_from_input(inp: Vector2) -> Vector3:
\tif inp.length() < 0.05:
\t\treturn Vector3.ZERO
\tvar cam_basis := Basis(Vector3.UP, cam_yaw)
\tvar fwd := -cam_basis.z
\tvar right := cam_basis.x
\treturn (right * inp.x - fwd * inp.y).normalized()


func _get_camera_relative_move() -> Vector3:
\treturn _dir_from_input(move_vector)


func _perform_melee_hit(mult: float) -> void:
\tvar bodies := attack_area.get_overlapping_bodies()
\tvar dmg := GameState.get_total_attack() * mult
\tvar is_crit := randf() < GameState.crit_chance
\tif is_crit:
\t\tdmg *= 1.65
\tfor body in bodies:
\t\tif body.is_in_group("enemies") and body.has_method("apply_hit"):
\t\t\tvar push: Vector3 = (body.global_position - global_position).normalized() * 5.0
\t\t\tbody.apply_hit(dmg, push, is_crit)


func _spawn_arcane_nova() -> void:
\tvar ring := MeshInstance3D.new()
\tvar torus := TorusMesh.new()
\ttorus.inner_radius = 0.6
\ttorus.outer_radius = 0.85
\tring.mesh = torus
\tvar mat := StandardMaterial3D.new()
\tmat.albedo_color = Color(0.35, 0.78, 1.0, 0.85)
\tmat.emission_enabled = true
\tmat.emission = Color(0.25, 0.72, 1.0)
\tmat.emission_energy_multiplier = 3.0
\tmat.transparency = BaseMaterial3D.TRANSPARENCY_ALPHA
\tring.material_override = mat
\tget_parent().add_child(ring)
\tring.global_position = global_position + Vector3(0.0, 0.4, 0.0)
\tvar tw := create_tween()
\ttw.set_parallel(true)
\ttw.tween_property(ring, "scale", Vector3(5.5, 0.4, 5.5), 0.42)
\ttw.tween_property(mat, "albedo_color:a", 0.0, 0.42)
\ttw.chain().tween_callback(ring.queue_free)


func _check_nearby_interactables() -> void:
\tvar nearest: Node = null
\tvar best_d := 3.4
\tfor node in get_tree().get_nodes_in_group("interactables"):
\t\tvar d: float = node.global_position.distance_to(global_position)
\t\tif d < best_d:
\t\t\tbest_d = d
\t\t\tnearest = node
\tnearby_interactable = nearest


func _animate_procedural_rig(delta: float) -> void:
\tif rig.get("custom_glb", false) or not rig.has("joints"):
\t\treturn
\tvar j: Dictionary = rig["joints"]
\tvar speed := Vector2(velocity.x, velocity.z).length()
\tvar run_blend := clampf(speed / WALK_SPEED, 0.0, 1.35)
\tvar stride := sin(anim_time * (9.5 if is_sprinting else 7.2))

\t# Hips & Spine
\tvar hips: Node3D = j["Hips"]
\tvar spine: Node3D = j["Spine"]
\tvar chest: Node3D = j["Chest"]
\tvar head: Node3D = j["Head"]

\tif state == State.DODGE:
\t\thips.position.y = lerpf(hips.position.y, 0.68, 14.0 * delta)
\t\tspine.rotation.x = lerpf(spine.rotation.x, 0.75, 14.0 * delta)
\telif state == State.ATTACK:
\t\thips.position.y = lerpf(hips.position.y, 0.90, 14.0 * delta)
\t\tvar swing_dir := -1.0 if combo_step % 2 == 1 else 1.0
\t\tspine.rotation.y = lerpf(spine.rotation.y, swing_dir * 0.52, 16.0 * delta)
\t\tchest.rotation.x = lerpf(chest.rotation.x, 0.18, 14.0 * delta)
\telse:
\t\thips.position.y = lerpf(hips.position.y, 0.95 + absf(stride) * 0.035 * run_blend + sin(anim_time * 2.2) * 0.01, 12.0 * delta)
\t\thips.rotation.z = lerpf(hips.rotation.z, stride * 0.055 * run_blend, 10.0 * delta)
\t\tspine.rotation.x = lerpf(spine.rotation.x, 0.14 * run_blend, 10.0 * delta)
\t\tspine.rotation.y = lerpf(spine.rotation.y, -stride * 0.08 * run_blend, 10.0 * delta)
\t\tchest.rotation.x = lerpf(chest.rotation.x, sin(anim_time * 2.2) * 0.025, 10.0 * delta)

\thead.rotation.x = lerpf(head.rotation.x, -0.05 * run_blend, 8.0 * delta)

\t# Legs
\tvar thigh_l: Node3D = j["ThighL"]
\tvar thigh_r: Node3D = j["ThighR"]
\tvar shin_l: Node3D = j["ShinL"]
\tvar shin_r: Node3D = j["ShinR"]

\tthigh_l.rotation.x = lerpf(thigh_l.rotation.x, stride * 0.62 * run_blend, 14.0 * delta)
\tthigh_r.rotation.x = lerpf(thigh_r.rotation.x, -stride * 0.62 * run_blend, 14.0 * delta)
\tshin_l.rotation.x = lerpf(shin_l.rotation.x, maxf(0.0, -stride) * 0.65 * run_blend, 14.0 * delta)
\tshin_r.rotation.x = lerpf(shin_r.rotation.x, maxf(0.0, stride) * 0.65 * run_blend, 14.0 * delta)

\t# Arms & Sword Swing
\tvar arm_l: Node3D = j["UpperArmL"]
\tvar arm_r: Node3D = j["UpperArmR"]
\tvar fore_l: Node3D = j["ForearmL"]
\tvar fore_r: Node3D = j["ForearmR"]

\tif state == State.ATTACK:
\t\tvar t_swing := 1.0 - (state_timer / 0.36)
\t\tarm_r.rotation.x = lerpf(-1.6, 0.45, t_swing)
\t\tarm_r.rotation.z = lerpf(0.75, -0.85, t_swing) if combo_step % 2 == 1 else lerpf(-0.85, 0.75, t_swing)
\t\tfore_r.rotation.x = -0.35
\t\tarm_l.rotation.x = 0.35
\telif state == State.SKILL:
\t\tarm_l.rotation.x = lerpf(arm_l.rotation.x, -1.75, 14.0 * delta)
\t\tarm_r.rotation.x = lerpf(arm_r.rotation.x, -1.75, 14.0 * delta)
\telse:
\t\tarm_l.rotation.x = lerpf(arm_l.rotation.x, -stride * 0.45 * run_blend, 12.0 * delta)
\t\tarm_r.rotation.x = lerpf(arm_r.rotation.x, stride * 0.35 * run_blend - 0.15, 12.0 * delta)
\t\tarm_l.rotation.z = lerpf(arm_l.rotation.z, -0.14, 10.0 * delta)
\t\tarm_r.rotation.z = lerpf(arm_r.rotation.z, 0.18, 10.0 * delta)
\t\tfore_l.rotation.x = lerpf(fore_l.rotation.x, -0.35 * run_blend - 0.12, 10.0 * delta)
\t\tfore_r.rotation.x = lerpf(fore_r.rotation.x, -0.45 * run_blend - 0.18, 10.0 * delta)

\t# Flowing Hair & Cloak Wind Sway
\tvar wind := sin(anim_time * 3.8) * 0.08 + run_blend * 0.32
\tfor s in rig.get("hair_strands", []):
\t\tvar strand: Node3D = s
\t\tstrand.rotation.x = lerpf(strand.rotation.x, wind * 0.65, 8.0 * delta)
\tfor c in rig.get("cloak_panels", []):
\t\tvar panel: Node3D = c
\t\tpanel.rotation.x = lerpf(panel.rotation.x, wind * 0.85, 8.0 * delta)
`;

  const slashShader = `shader_type spatial;
render_mode unshaded, cull_disabled, blend_add;

uniform vec4 trail_color : source_color = vec4(0.95, 0.72, 0.32, 1.0);

void fragment() {
\tfloat arc_fade = sin(UV.x * 3.14159);
\tfloat edge = smoothstep(0.0, 0.55, UV.y) * (1.0 - smoothstep(0.82, 1.0, UV.y));
\tfloat alpha = arc_fade * edge * 0.88;
\tALBEDO = trail_color.rgb * 1.8;
\tALPHA = alpha;
}
`;

  return [
    {
      path: 'scripts/character/RealisticFemaleBuilder.gd',
      category: 'script',
      language: 'gdscript',
      summaryAr: 'منشئ الشخصية الأنثوية الواقعية ثلاثية الأبعاد (نحت تشريحي، Subsurface Scattering، عيون وشعر متدفق، ودعم GLB)',
      content: builderGd,
    },
    {
      path: 'scripts/player/PlayerController.gd',
      category: 'script',
      language: 'gdscript',
      summaryAr: 'تحكم RPG من المنظور الثالث للأندرويد: جري، تفادي، كومبو سيف ثلاثي، مهارة سحرية، وكاميرا لمس سلسة',
      content: playerControllerGd,
    },
    {
      path: 'shaders/slash_trail.gdshader',
      category: 'shader',
      language: 'glsl',
      summaryAr: 'مظلل أثر ضربة السيف المضيء المحسن لمعالج Vulkan Mobile',
      content: slashShader,
    },
  ];
}
