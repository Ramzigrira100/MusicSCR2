extends Node3D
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
	for child in get_children():
		child.queue_free()
	joints.clear()
	hair_strands.clear()
	cloak_panels.clear()

	if ResourceLoader.exists(CUSTOM_GLB_PATH):
		var packed := load(CUSTOM_GLB_PATH) as PackedScene
		if packed:
			var custom_model := packed.instantiate()
			add_child(custom_model)
			return {"custom_glb": true, "root": custom_model}

	var skin_col: Color = profile.get("skin_color", Color(0.86, 0.65, 0.51))
	var hair_col: Color = profile.get("hair_color", Color(0.24, 0.14, 0.09))
	var eye_col: Color = profile.get("eye_color", Color(0.18, 0.48, 0.43))
	var hair_style: String = str(profile.get("hair_style", "long_wavy"))
	var armor_pri: Color = profile.get("armor_primary", Color(0.43, 0.11, 0.16))
	var armor_sec: Color = profile.get("armor_secondary", Color(0.15, 0.12, 0.14))
	var armor_met: Color = profile.get("armor_metal", Color(0.77, 0.80, 0.85))
	var armor_acc: Color = profile.get("armor_accent", Color(0.85, 0.64, 0.29))
	var cloak_col: Color = profile.get("cloak_color", Color(0.33, 0.08, 0.12))

	# Materials (PBR + Subsurface Scattering for Realistic Skin)
	var mat_skin := _make_skin_material(skin_col)
	var mat_lip := _make_skin_material(skin_col.lerp(Color(0.66, 0.24, 0.26), 0.42))
	mat_lip.roughness = 0.28
	var mat_hair := _make_hair_material(hair_col)
	var mat_eye := _make_eye_material(eye_col)
	var mat_sclera := _make_simple_pbr(Color(0.96, 0.95, 0.94), 0.12, 0.0)
	var mat_leather := _make_leather_material(armor_sec)
	var mat_corset := _make_leather_material(armor_pri)
	var mat_steel := _make_steel_material(armor_met)
	var mat_gold := _make_steel_material(armor_acc)
	mat_gold.roughness = 0.22
	var mat_cloak := _make_fabric_material(cloak_col)

	# Joint Hierarchy (Realistic 1.70m Female Proportions)
	var hips := _add_joint("Hips", self, Vector3(0.0, 0.95, 0.0))
	var spine := _add_joint("Spine", hips, Vector3(0.0, 0.12, 0.0))
	var chest := _add_joint("Chest", spine, Vector3(0.0, 0.18, 0.0))
	var neck := _add_joint("Neck", chest, Vector3(0.0, 0.23, 0.0))
	var head := _add_joint("Head", neck, Vector3(0.0, 0.11, 0.01))

	# Pelvis & Sculpted Corset Skirt / Tassets
	_add_mesh(hips, _loft_ellipse([
		[0.08, 0.145, 0.105, 0.0],
		[0.02, 0.165, 0.118, 0.015],
		[-0.08, 0.148, 0.105, 0.01]
	], 22), mat_leather)

	# Pleated Battle Skirt Panels (Layered front/back/side tassets)
	for s_idx in range(6):
		var ang := float(s_idx) * TAU / 6.0
		var tasset := _add_joint("Tasset_%d" % s_idx, hips, Vector3(sin(ang) * 0.145, -0.02, cos(ang) * 0.105))
		tasset.rotation.y = ang
		var panel := _loft_box_panel(0.14, 0.34, 0.018, 0.08)
		_add_mesh(tasset, panel, mat_corset if s_idx % 2 == 0 else mat_leather, Vector3(0, -0.17, 0.01))
		cloak_panels.append(tasset)

	# Sculpted Female Torso (Waist -> Ribcage -> Bust -> Clavicle)
	_add_mesh(spine, _loft_ellipse([
		[-0.04, 0.132, 0.095, 0.0],
		[0.04, 0.112, 0.085, 0.004],
		[0.14, 0.132, 0.098, 0.008]
	], 24), mat_corset)

	_add_mesh(chest, _loft_ellipse([
		[-0.04, 0.132, 0.098, 0.008],
		[0.05, 0.156, 0.118, 0.026],
		[0.13, 0.162, 0.106, 0.012],
		[0.21, 0.145, 0.084, 0.0]
	], 24), mat_corset)

	# Exposed Realistic Collarbone / Upper Neckline Skin
	_add_mesh(chest, _loft_ellipse([
		[0.15, 0.125, 0.075, 0.006],
		[0.22, 0.095, 0.062, 0.0]
	], 20), mat_skin)

	# Gold Trim Breastplate Accent & Belt Buckle
	_add_mesh(chest, _loft_ellipse([
		[0.08, 0.158, 0.116, 0.016],
		[0.105, 0.161, 0.117, 0.016]
	], 20), mat_gold)
	_add_mesh(hips, _make_belt_buckle(), mat_gold, Vector3(0.0, 0.06, 0.118))

	# Neck
	_add_mesh(neck, _loft_ellipse([
		[-0.02, 0.056, 0.056, 0.0],
		[0.06, 0.048, 0.049, 0.0],
		[0.12, 0.051, 0.053, 0.005]
	], 18), mat_skin)

	# Sculpted Realistic Female Head & Facial Features
	_add_mesh(head, _build_sculpted_head(), mat_skin)
	_build_face_details(head, mat_skin, mat_lip, mat_sclera, mat_eye, mat_hair)

	# Layered Hair System
	_build_hair(head, mat_hair, mat_gold, hair_style)

	# Billowing Ranger Cloak
	var cloak_pivot := _add_joint("CloakPivot", chest, Vector3(0.0, 0.20, -0.09))
	_add_mesh(cloak_pivot, _loft_box_panel(0.38, 0.92, 0.022, 0.16), mat_cloak, Vector3(0.0, -0.46, -0.02))
	cloak_panels.append(cloak_pivot)

	# Arms (Left & Right) + Articulated Pauldrons + Leather Bracers
	for side in [-1.0, 1.0]:
		var s_name := "L" if side < 0.0 else "R"
		var shoulder := _add_joint("Shoulder" + s_name, chest, Vector3(side * 0.175, 0.185, 0.0))
		var pauldron := _loft_ellipse([
			[0.04, 0.068, 0.072, 0.0],
			[0.0, 0.082, 0.086, 0.0],
			[-0.05, 0.065, 0.068, 0.0]
		], 16)
		_add_mesh(shoulder, pauldron, mat_steel, Vector3(side * 0.015, 0.01, 0.0))

		var upper_arm := _add_joint("UpperArm" + s_name, shoulder, Vector3(side * 0.02, -0.02, 0.0))
		_add_mesh(upper_arm, _loft_ellipse([
			[0.0, 0.048, 0.048, 0.0],
			[-0.14, 0.041, 0.042, 0.0],
			[-0.27, 0.036, 0.036, 0.0]
		], 16), mat_skin)

		var forearm := _add_joint("Forearm" + s_name, upper_arm, Vector3(0.0, -0.27, 0.0))
		_add_mesh(forearm, _loft_ellipse([
			[0.0, 0.036, 0.036, 0.0],
			[-0.09, 0.039, 0.037, 0.0],
			[-0.24, 0.028, 0.026, 0.0]
		], 16), mat_leather)

		var hand := _add_joint("Hand" + s_name, forearm, Vector3(0.0, -0.25, 0.0))
		_add_mesh(hand, _loft_ellipse([
			[0.0, 0.026, 0.020, 0.0],
			[-0.07, 0.030, 0.016, 0.0],
			[-0.13, 0.018, 0.010, 0.0]
		], 12), mat_skin)

		if side > 0.0:
			var weapon_socket := _add_joint("WeaponSocket", hand, Vector3(0.0, -0.08, 0.02))
			_build_longsword(weapon_socket, mat_steel, mat_gold, mat_leather)

	# Legs (Left & Right) + Realistic Thighs + Knee-High Leather Boots
	for side in [-1.0, 1.0]:
		var s_name := "L" if side < 0.0 else "R"
		var thigh := _add_joint("Thigh" + s_name, hips, Vector3(side * 0.095, -0.05, 0.0))
		_add_mesh(thigh, _loft_ellipse([
			[0.02, 0.082, 0.084, 0.0],
			[-0.18, 0.068, 0.070, 0.005],
			[-0.41, 0.051, 0.052, 0.0]
		], 18), mat_skin)

		var shin := _add_joint("Shin" + s_name, thigh, Vector3(0.0, -0.42, 0.0))
		# Upper knee guard
		_add_mesh(shin, _loft_ellipse([
			[0.03, 0.054, 0.056, 0.008],
			[-0.04, 0.052, 0.054, 0.004]
		], 14), mat_steel)
		# Sculpted leather boot with calf curve
		_add_mesh(shin, _loft_ellipse([
			[-0.02, 0.053, 0.055, 0.0],
			[-0.14, 0.056, 0.058, -0.008],
			[-0.31, 0.039, 0.041, 0.0],
			[-0.41, 0.037, 0.040, 0.0]
		], 16), mat_leather)

		var foot := _add_joint("Foot" + s_name, shin, Vector3(0.0, -0.42, 0.0))
		_add_mesh(foot, _loft_ellipse([
			[0.01, 0.038, 0.042, 0.02],
			[-0.04, 0.044, 0.095, 0.045],
			[-0.06, 0.040, 0.088, 0.045]
		], 14), mat_leather)

	# Glowing Sword Slash Arc Mesh (hidden until attack)
	slash_arc = _build_slash_arc(armor_acc)
	add_child(slash_arc)
	slash_arc.visible = false

	return {
		"custom_glb": false,
		"joints": joints,
		"hair_strands": hair_strands,
		"cloak_panels": cloak_panels,
		"slash_arc": slash_arc
	}


func _add_joint(j_name: String, parent_node: Node3D, pos: Vector3) -> Node3D:
	var n := Node3D.new()
	n.name = j_name
	n.position = pos
	parent_node.add_child(n)
	joints[j_name] = n
	return n


func _add_mesh(parent_node: Node3D, mesh: Mesh, mat: Material, offset: Vector3 = Vector3.ZERO) -> MeshInstance3D:
	var mi := MeshInstance3D.new()
	mi.mesh = mesh
	mi.material_override = mat
	mi.position = offset
	mi.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_ON
	parent_node.add_child(mi)
	return mi


func _build_sculpted_head() -> ArrayMesh:
	# Anatomically contoured female head profile (chin -> jaw -> cheeks -> brow -> crown)
	return _loft_ellipse([
		[0.00, 0.036, 0.042, 0.018],
		[0.03, 0.062, 0.068, 0.022],
		[0.075, 0.074, 0.082, 0.018],
		[0.125, 0.078, 0.088, 0.012],
		[0.175, 0.076, 0.086, 0.004],
		[0.215, 0.062, 0.072, -0.004],
		[0.240, 0.025, 0.030, -0.006]
	], 24)


func _build_face_details(head: Node3D, mat_skin: Material, mat_lip: Material, mat_sclera: Material, mat_eye: Material, mat_hair: Material) -> void:
	# Delicate nose bridge
	var nose := PrismMesh.new()
	nose.size = Vector3(0.018, 0.042, 0.024)
	var nose_mi := _add_mesh(head, nose, mat_skin, Vector3(0.0, 0.105, 0.086))
	nose_mi.rotation.x = deg_to_rad(-18.0)

	# Sculpted lips
	var upper_lip := SphereMesh.new()
	upper_lip.radius = 0.017
	upper_lip.height = 0.014
	var ul_mi := _add_mesh(head, upper_lip, mat_lip, Vector3(0.0, 0.066, 0.081))
	ul_mi.scale = Vector3(1.35, 0.65, 0.65)

	var lower_lip := SphereMesh.new()
	lower_lip.radius = 0.016
	lower_lip.height = 0.014
	var ll_mi := _add_mesh(head, lower_lip, mat_lip, Vector3(0.0, 0.056, 0.079))
	ll_mi.scale = Vector3(1.2, 0.72, 0.68)

	# Eyes (Sclera + Textured Iris/Pupil + Upper Eyelash/Brow Arch)
	for side in [-1.0, 1.0]:
		var eye_x := side * 0.031
		var sclera := SphereMesh.new()
		sclera.radius = 0.0135
		sclera.height = 0.024
		_add_mesh(head, sclera, mat_sclera, Vector3(eye_x, 0.128, 0.074))

		var iris := SphereMesh.new()
		iris.radius = 0.0085
		iris.height = 0.014
		var iris_mi := _add_mesh(head, iris, mat_eye, Vector3(eye_x, 0.128, 0.083))
		iris_mi.scale = Vector3(1.0, 1.0, 0.55)

		# Eyebrow arch
		var brow := BoxMesh.new()
		brow.size = Vector3(0.030, 0.0045, 0.006)
		var brow_mi := _add_mesh(head, brow, mat_hair, Vector3(eye_x, 0.148, 0.084))
		brow_mi.rotation.z = side * deg_to_rad(-8.0)

		# Ears
		var ear := SphereMesh.new()
		ear.radius = 0.015
		ear.height = 0.034
		var ear_mi := _add_mesh(head, ear, mat_skin, Vector3(side * 0.076, 0.118, -0.002))
		ear_mi.scale = Vector3(0.45, 1.0, 0.75)


func _build_hair(head: Node3D, mat_hair: Material, mat_gold: Material, hair_style: String) -> void:
	# Crown hair cap
	var cap := _loft_ellipse([
		[0.115, 0.078, 0.088, -0.012],
		[0.175, 0.083, 0.094, -0.006],
		[0.222, 0.068, 0.078, -0.005],
		[0.252, 0.025, 0.032, -0.006]
	], 20)
	_add_mesh(head, cap, mat_hair)

	# Side face-framing bangs
	for side in [-1.0, 1.0]:
		var bang := _loft_ellipse([
			[0.0, 0.026, 0.018, 0.0],
			[-0.08, 0.022, 0.016, 0.005],
			[-0.17, 0.010, 0.010, 0.012]
		], 10)
		var b_pivot := _add_joint("Bang_" + str(int(side)), head, Vector3(side * 0.062, 0.185, 0.052))
		_add_mesh(b_pivot, bang, mat_hair)
		hair_strands.append(b_pivot)

	if hair_style == "high_ponytail":
		_add_mesh(head, TorusMesh.new(), mat_gold, Vector3(0.0, 0.19, -0.09)).scale = Vector3(0.03, 0.03, 0.03)
		var tail := _add_joint("HairTail", head, Vector3(0.0, 0.19, -0.095))
		_add_mesh(tail, _loft_ellipse([
			[0.0, 0.032, 0.032, 0.0],
			[-0.16, 0.052, 0.045, -0.04],
			[-0.42, 0.028, 0.028, -0.07]
		], 14), mat_hair)
		hair_strands.append(tail)
	else:
		# Long wavy layered strands or braided crown
		var strand_count := 5
		for i in range(strand_count):
			var t := float(i) / float(strand_count - 1) - 0.5
			var pivot := _add_joint("HairBack_%d" % i, head, Vector3(t * 0.11, 0.16, -0.068 + absf(t) * 0.025))
			var len_scale := 0.44 if hair_style == "long_wavy" else 0.34
			var strand := _loft_ellipse([
				[0.0, 0.036, 0.026, 0.0],
				[-len_scale * 0.45, 0.042, 0.030, -0.035],
				[-len_scale, 0.022, 0.018, -0.05]
			], 12)
			_add_mesh(pivot, strand, mat_hair)
			hair_strands.append(pivot)


func _build_longsword(socket: Node3D, mat_steel: Material, mat_gold: Material, mat_leather: Material) -> void:
	# Handle
	var grip := CylinderMesh.new()
	grip.top_radius = 0.015
	grip.bottom_radius = 0.014
	grip.height = 0.22
	var grip_mi := _add_mesh(socket, grip, mat_leather, Vector3(0.0, 0.0, 0.02))
	grip_mi.rotation.x = deg_to_rad(90.0)

	# Pommel
	var pommel := SphereMesh.new()
	pommel.radius = 0.024
	pommel.height = 0.048
	_add_mesh(socket, pommel, mat_gold, Vector3(0.0, 0.0, -0.10))

	# Crossguard
	var guard := BoxMesh.new()
	guard.size = Vector3(0.22, 0.024, 0.032)
	_add_mesh(socket, guard, mat_gold, Vector3(0.0, 0.0, 0.13))

	# Tapered Steel Blade
	var blade := _loft_ellipse([
		[0.0, 0.028, 0.007, 0.0],
		[0.62, 0.021, 0.005, 0.0],
		[0.84, 0.004, 0.002, 0.0]
	], 8)
	var blade_mi := _add_mesh(socket, blade, mat_steel, Vector3(0.0, 0.0, 0.145))
	blade_mi.rotation.x = deg_to_rad(90.0)


func _build_slash_arc(accent_col: Color) -> MeshInstance3D:
	var st := SurfaceTool.new()
	st.begin(Mesh.PRIMITIVE_TRIANGLES)
	var segs := 20
	var r_in := 0.95
	var r_out := 1.75
	for i in range(segs):
		var a0 := lerpf(-1.25, 1.25, float(i) / float(segs))
		var a1 := lerpf(-1.25, 1.25, float(i + 1) / float(segs))
		var u0 := float(i) / float(segs)
		var u1 := float(i + 1) / float(segs)
		var p0 := Vector3(sin(a0) * r_in, 1.05, cos(a0) * r_in)
		var p1 := Vector3(sin(a0) * r_out, 1.05, cos(a0) * r_out)
		var p2 := Vector3(sin(a1) * r_out, 1.05, cos(a1) * r_out)
		var p3 := Vector3(sin(a1) * r_in, 1.05, cos(a1) * r_in)
		st.set_uv(Vector2(u0, 0.0)); st.add_vertex(p0)
		st.set_uv(Vector2(u0, 1.0)); st.add_vertex(p1)
		st.set_uv(Vector2(u1, 1.0)); st.add_vertex(p2)
		st.set_uv(Vector2(u0, 0.0)); st.add_vertex(p0)
		st.set_uv(Vector2(u1, 1.0)); st.add_vertex(p2)
		st.set_uv(Vector2(u1, 0.0)); st.add_vertex(p3)
	st.generate_normals()
	var mi := MeshInstance3D.new()
	mi.mesh = st.commit()
	var shader := load("res://shaders/slash_trail.gdshader") as Shader
	if shader:
		var sm := ShaderMaterial.new()
		sm.shader = shader
		sm.set_shader_parameter("trail_color", accent_col)
		mi.material_override = sm
	return mi


func _loft_ellipse(rings: Array, segs: int) -> ArrayMesh:
	# rings: [[y, rx, rz, z_offset], ...]
	var st := SurfaceTool.new()
	st.begin(Mesh.PRIMITIVE_TRIANGLES)
	for r in range(rings.size() - 1):
		var a: Array = rings[r]
		var b: Array = rings[r + 1]
		for s in range(segs):
			var th0 := float(s) * TAU / float(segs)
			var th1 := float((s + 1) % segs) * TAU / float(segs)
			var v0 := Vector3(cos(th0) * float(a[1]), float(a[0]), sin(th0) * float(a[2]) + float(a[3]))
			var v1 := Vector3(cos(th1) * float(a[1]), float(a[0]), sin(th1) * float(a[2]) + float(a[3]))
			var v2 := Vector3(cos(th1) * float(b[1]), float(b[0]), sin(th1) * float(b[2]) + float(b[3]))
			var v3 := Vector3(cos(th0) * float(b[1]), float(b[0]), sin(th0) * float(b[2]) + float(b[3]))
			var u0 := float(s) / float(segs)
			var u1 := float(s + 1) / float(segs)
			var w0 := float(r) / float(rings.size() - 1)
			var w1 := float(r + 1) / float(rings.size() - 1)
			st.set_uv(Vector2(u0, w0)); st.add_vertex(v0)
			st.set_uv(Vector2(u1, w0)); st.add_vertex(v1)
			st.set_uv(Vector2(u1, w1)); st.add_vertex(v2)
			st.set_uv(Vector2(u0, w0)); st.add_vertex(v0)
			st.set_uv(Vector2(u1, w1)); st.add_vertex(v2)
			st.set_uv(Vector2(u0, w1)); st.add_vertex(v3)
	st.generate_normals()
	st.generate_tangents()
	return st.commit()


func _loft_box_panel(w: float, h: float, d: float, flare: float) -> ArrayMesh:
	return _loft_ellipse([
		[h * 0.5, w * 0.5, d * 0.5, 0.0],
		[0.0, (w + flare * 0.5) * 0.5, d * 0.55, -0.015],
		[-h * 0.5, (w + flare) * 0.5, d * 0.4, -0.03]
	], 12)


func _make_belt_buckle() -> BoxMesh:
	var b := BoxMesh.new()
	b.size = Vector3(0.06, 0.045, 0.018)
	return b


func _make_skin_material(base_col: Color) -> StandardMaterial3D:
	var mat := StandardMaterial3D.new()
	mat.albedo_color = base_col
	mat.albedo_texture = _gen_skin_texture(base_col)
	mat.roughness = 0.44
	mat.metallic = 0.0
	mat.subsurf_scatter_enabled = true
	mat.subsurf_scatter_strength = 0.45
	mat.rim_enabled = true
	mat.rim = 0.25
	mat.rim_tint = 0.45
	return mat


func _make_hair_material(col: Color) -> StandardMaterial3D:
	var mat := StandardMaterial3D.new()
	mat.albedo_color = col
	mat.roughness = 0.34
	mat.metallic = 0.12
	mat.rim_enabled = true
	mat.rim = 0.35
	return mat


func _make_eye_material(iris_col: Color) -> StandardMaterial3D:
	var mat := StandardMaterial3D.new()
	mat.albedo_texture = _gen_iris_texture(iris_col)
	mat.roughness = 0.08
	mat.metallic = 0.05
	return mat


func _make_leather_material(col: Color) -> StandardMaterial3D:
	var mat := StandardMaterial3D.new()
	mat.albedo_color = col
	mat.albedo_texture = _gen_grain_texture(col, 0.07)
	mat.roughness = 0.58
	mat.metallic = 0.06
	return mat


func _make_steel_material(col: Color) -> StandardMaterial3D:
	var mat := StandardMaterial3D.new()
	mat.albedo_color = col
	mat.roughness = 0.26
	mat.metallic = 0.88
	return mat


func _make_fabric_material(col: Color) -> StandardMaterial3D:
	var mat := StandardMaterial3D.new()
	mat.albedo_color = col
	mat.albedo_texture = _gen_grain_texture(col, 0.05)
	mat.roughness = 0.82
	mat.cull_mode = BaseMaterial3D.CULL_DISABLED
	return mat


func _make_simple_pbr(col: Color, rough: float, met: float) -> StandardMaterial3D:
	var mat := StandardMaterial3D.new()
	mat.albedo_color = col
	mat.roughness = rough
	mat.metallic = met
	return mat


func _gen_skin_texture(base_col: Color) -> ImageTexture:
	var img := Image.create(64, 64, false, Image.FORMAT_RGBA8)
	for y in range(64):
		for x in range(64):
			var n := sin(float(x) * 0.7) * cos(float(y) * 0.7) * 0.02 + randf_range(-0.012, 0.012)
			img.set_pixel(x, y, Color(
				clampf(1.0 + n, 0.92, 1.05),
				clampf(0.99 + n * 0.8, 0.90, 1.04),
				clampf(0.98 + n * 0.6, 0.88, 1.03),
				1.0
			))
	return ImageTexture.create_from_image(img)


func _gen_grain_texture(base_col: Color, variance: float) -> ImageTexture:
	var img := Image.create(64, 64, false, Image.FORMAT_RGBA8)
	for y in range(64):
		for x in range(64):
			var n := randf_range(-variance, variance)
			img.set_pixel(x, y, Color(
				clampf(1.0 + n, 0.75, 1.15),
				clampf(1.0 + n, 0.75, 1.15),
				clampf(1.0 + n, 0.75, 1.15),
				1.0
			))
	return ImageTexture.create_from_image(img)


func _gen_iris_texture(iris_col: Color) -> ImageTexture:
	var img := Image.create(64, 64, false, Image.FORMAT_RGBA8)
	var center := Vector2(32.0, 32.0)
	for y in range(64):
		for x in range(64):
			var d := Vector2(float(x), float(y)).distance_to(center) / 32.0
			var ang := atan2(float(y) - 32.0, float(x) - 32.0)
			var fibers := 0.85 + 0.15 * sin(ang * 18.0)
			if d < 0.34:
				img.set_pixel(x, y, Color(0.04, 0.04, 0.05, 1.0))
			elif d < 0.85:
				img.set_pixel(x, y, iris_col * fibers)
			else:
				img.set_pixel(x, y, iris_col.darkened(0.65))
	return ImageTexture.create_from_image(img)
