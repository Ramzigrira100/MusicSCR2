extends Node3D
class_name WorldBuilder

const TERRAIN_SIZE := 140.0
const TERRAIN_RES := 76

@export var enemy_scene: PackedScene
@export var npc_scene: PackedScene

var _obelisk_activated: bool = false
var _obelisk_crystal: MeshInstance3D


func _ready() -> void:
	_build_terrain()
	_build_sanctuary_ruins()
	_build_campfire(Vector3(-4.2, height_at(-4.2, 3.5), 3.5))
	_build_mana_obelisk(Vector3(28.0, height_at(28.0, 2.5), 2.5))
	_build_trees_and_rocks()
	_spawn_entities()


static func height_at(x: float, z: float) -> float:
	var dist := Vector2(x, z).length()
	# Flat central sanctuary plaza
	if dist < 9.5:
		return 0.0
	var blend := smoothstep(9.5, 18.0, dist)
	var hills := sin(x * 0.065) * cos(z * 0.065) * 3.2 + sin(x * 0.15 + z * 0.11) * 0.85
	# Natural mountain rim beyond radius 48m
	var rim := maxf(0.0, dist - 48.0) * 0.48
	return (hills + rim) * blend


func _build_terrain() -> void:
	var st := SurfaceTool.new()
	st.begin(Mesh.PRIMITIVE_TRIANGLES)
	var half := TERRAIN_SIZE * 0.5
	var step := TERRAIN_SIZE / float(TERRAIN_RES)

	for gz in range(TERRAIN_RES):
		for gx in range(TERRAIN_RES):
			var x0 := -half + float(gx) * step
			var z0 := -half + float(gz) * step
			var x1 := x0 + step
			var z1 := z0 + step

			var p00 := Vector3(x0, height_at(x0, z0), z0)
			var p10 := Vector3(x1, height_at(x1, z0), z0)
			var p11 := Vector3(x1, height_at(x1, z1), z1)
			var p01 := Vector3(x0, height_at(x0, z1), z1)

			st.add_vertex(p00); st.add_vertex(p10); st.add_vertex(p11)
			st.add_vertex(p00); st.add_vertex(p11); st.add_vertex(p01)

	st.generate_normals()
	var mesh := st.commit()

	var mi := MeshInstance3D.new()
	mi.mesh = mesh
	mi.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
	var shader := load("res://shaders/terrain_pbr.gdshader") as Shader
	if shader:
		var mat := ShaderMaterial.new()
		mat.shader = shader
		mi.material_override = mat

	var body := StaticBody3D.new()
	var col := CollisionShape3D.new()
	col.shape = mesh.create_trimesh_shape()
	body.add_child(col)
	body.add_child(mi)
	add_child(body)


func _build_sanctuary_ruins() -> void:
	var stone_mat := StandardMaterial3D.new()
	stone_mat.albedo_color = Color(0.42, 0.43, 0.45)
	stone_mat.roughness = 0.85

	# Raised Stone Dais
	var dais := StaticBody3D.new()
	var dais_mesh := MeshInstance3D.new()
	var cyl := CylinderMesh.new()
	cyl.top_radius = 7.4
	cyl.bottom_radius = 8.2
	cyl.height = 0.35
	dais_mesh.mesh = cyl
	dais_mesh.material_override = stone_mat
	var dais_col := CollisionShape3D.new()
	var shape := CylinderShape3D.new()
	shape.radius = 7.8
	shape.height = 0.35
	dais_col.shape = shape
	dais.position = Vector3(0.0, 0.05, 0.0)
	dais.add_child(dais_mesh)
	dais.add_child(dais_col)
	add_child(dais)

	# Ring of Ancient Stone Pillars
	for i in range(8):
		if i == 2:
			continue # Open entrance path east
		var ang := float(i) * TAU / 8.0
		var px := cos(ang) * 7.2
		var pz := sin(ang) * 7.2
		var h := 4.4 if i % 2 == 0 else 2.7
		_create_pillar(Vector3(px, h * 0.5, pz), h, stone_mat)


func _create_pillar(pos: Vector3, height: float, mat: Material) -> void:
	var sb := StaticBody3D.new()
	sb.position = pos
	var mi := MeshInstance3D.new()
	var cyl := CylinderMesh.new()
	cyl.top_radius = 0.46
	cyl.bottom_radius = 0.56
	cyl.height = height
	mi.mesh = cyl
	mi.material_override = mat
	var cs := CollisionShape3D.new()
	var sh := CylinderShape3D.new()
	sh.radius = 0.54
	sh.height = height
	cs.shape = sh
	sb.add_child(mi)
	sb.add_child(cs)
	add_child(sb)


func _build_campfire(pos: Vector3) -> void:
	var camp := Node3D.new()
	camp.position = pos
	add_child(camp)

	var log_mat := StandardMaterial3D.new()
	log_mat.albedo_color = Color(0.24, 0.14, 0.09)
	log_mat.roughness = 0.9
	for i in range(4):
		var l := MeshInstance3D.new()
		var c := CylinderMesh.new()
		c.top_radius = 0.09; c.bottom_radius = 0.11; c.height = 0.95
		l.mesh = c; l.material_override = log_mat
		l.rotation = Vector3(deg_to_rad(78.0), float(i) * PI * 0.5, 0.0)
		l.position = Vector3(0.0, 0.16, 0.0)
		camp.add_child(l)

	var light := OmniLight3D.new()
	light.light_color = Color(1.0, 0.58, 0.22)
	light.light_energy = 2.6
	light.omni_range = 10.5
	light.position = Vector3(0.0, 0.7, 0.0)
	camp.add_child(light)

	var embers := GPUParticles3D.new()
	embers.position = Vector3(0.0, 0.35, 0.0)
	embers.amount = 24
	embers.lifetime = 1.3
	var pmat := ParticleProcessMaterial.new()
	pmat.direction = Vector3(0.0, 1.0, 0.0)
	pmat.spread = 18.0
	pmat.initial_velocity_min = 0.8
	pmat.initial_velocity_max = 1.6
	pmat.gravity = Vector3(0.0, 0.4, 0.0)
	pmat.scale_min = 0.06
	pmat.scale_max = 0.14
	pmat.color = Color(1.0, 0.52, 0.12)
	embers.process_material = pmat
	var q := QuadMesh.new()
	q.size = Vector2(0.18, 0.18)
	var qmat := StandardMaterial3D.new()
	qmat.billboard_mode = BaseMaterial3D.BILLBOARD_PARTICLES
	qmat.emission_enabled = true
	qmat.emission = Color(1.0, 0.45, 0.1)
	qmat.emission_energy_multiplier = 3.0
	q.material = qmat
	embers.draw_pass_1 = q
	camp.add_child(embers)


func _build_mana_obelisk(pos: Vector3) -> void:
	var ob := StaticBody3D.new()
	ob.position = pos
	ob.add_to_group("interactables")
	var script := GDScript.new()
	script.source_code = """extends StaticBody3D
var crystal: MeshInstance3D
var light: OmniLight3D
var activated := false

func _process(delta: float) -> void:
	if crystal:
		crystal.rotation.y += delta * (2.6 if activated else 0.8)

func interact(_player: Node) -> void:
	if activated:
		GameState.toast_message.emit(GameState.tr_text("المسلّة مفعّلة بالفعل", "Obelisk is already awakened"))
		return
	activated = true
	AudioSynth.play_arcane()
	if light:
		light.light_color = Color(0.35, 0.95, 0.72)
		light.light_energy = 4.2
	GameState.advance_quest("obelisk_seal", 1)
"""
	script.reload()
	ob.set_script(script)

	var base_mat := StandardMaterial3D.new()
	base_mat.albedo_color = Color(0.18, 0.21, 0.27)
	base_mat.roughness = 0.55
	base_mat.metallic = 0.35

	var base_mi := MeshInstance3D.new()
	var base_box := BoxMesh.new()
	base_box.size = Vector3(2.2, 0.8, 2.2)
	base_mi.mesh = base_box
	base_mi.material_override = base_mat
	base_mi.position = Vector3(0.0, 0.4, 0.0)
	ob.add_child(base_mi)

	var col := CollisionShape3D.new()
	var bshape := BoxShape3D.new()
	bshape.size = Vector3(2.2, 4.0, 2.2)
	col.shape = bshape
	col.position = Vector3(0.0, 2.0, 0.0)
	ob.add_child(col)

	_obelisk_crystal = MeshInstance3D.new()
	var prism := CylinderMesh.new()
	prism.top_radius = 0.05; prism.bottom_radius = 0.55; prism.height = 3.2; prism.radial_segments = 6
	_obelisk_crystal.mesh = prism
	var cry_mat := StandardMaterial3D.new()
	cry_mat.albedo_color = Color(0.22, 0.68, 0.96)
	cry_mat.emission_enabled = true
	cry_mat.emission = Color(0.18, 0.62, 1.0)
	cry_mat.emission_energy_multiplier = 2.4
	cry_mat.roughness = 0.15
	_obelisk_crystal.material_override = cry_mat
	_obelisk_crystal.position = Vector3(0.0, 2.6, 0.0)
	ob.add_child(_obelisk_crystal)

	var ob_light := OmniLight3D.new()
	ob_light.light_color = Color(0.25, 0.72, 1.0)
	ob_light.light_energy = 2.8
	ob_light.omni_range = 12.0
	ob_light.position = Vector3(0.0, 2.8, 0.0)
	ob.add_child(ob_light)

	ob.set("crystal", _obelisk_crystal)
	ob.set("light", ob_light)
	add_child(ob)


func _build_trees_and_rocks() -> void:
	var trunk_mat := StandardMaterial3D.new()
	trunk_mat.albedo_color = Color(0.25, 0.17, 0.12)
	trunk_mat.roughness = 0.92

	var leaf_mat := StandardMaterial3D.new()
	leaf_mat.albedo_color = Color(0.13, 0.28, 0.15)
	leaf_mat.roughness = 0.78

	var rock_mat := StandardMaterial3D.new()
	rock_mat.albedo_color = Color(0.32, 0.34, 0.37)
	rock_mat.roughness = 0.86

	var rng := RandomNumberGenerator.new()
	rng.seed = 42077
	for i in range(44):
		var ang := rng.randf_range(0.0, TAU)
		var dist := rng.randf_range(13.5, 48.0)
		var tx := cos(ang) * dist
		var tz := sin(ang) * dist
		if Vector2(tx - 28.0, tz - 2.5).length() < 4.5:
			continue
		var ty := height_at(tx, tz)
		var sc := rng.randf_range(0.85, 1.45)

		var tree := StaticBody3D.new()
		tree.position = Vector3(tx, ty, tz)
		var trunk := MeshInstance3D.new()
		var tcyl := CylinderMesh.new()
		tcyl.top_radius = 0.18 * sc; tcyl.bottom_radius = 0.28 * sc; tcyl.height = 2.6 * sc
		trunk.mesh = tcyl; trunk.material_override = trunk_mat
		trunk.position.y = 1.3 * sc
		tree.add_child(trunk)

		for layer in range(3):
			var crown := MeshInstance3D.new()
			var cone := CylinderMesh.new()
			cone.top_radius = 0.05
			cone.bottom_radius = (1.65 - float(layer) * 0.32) * sc
			cone.height = 2.2 * sc
			cone.radial_segments = 8
			crown.mesh = cone; crown.material_override = leaf_mat
			crown.position.y = (2.6 + float(layer) * 1.15) * sc
			tree.add_child(crown)

		var cs := CollisionShape3D.new()
		var sh := CylinderShape3D.new()
		sh.radius = 0.35 * sc; sh.height = 2.6 * sc
		cs.shape = sh; cs.position.y = 1.3 * sc
		tree.add_child(cs)
		add_child(tree)

	# Scattered Boulders
	for j in range(22):
		var ang := rng.randf_range(0.0, TAU)
		var dist := rng.randf_range(12.0, 44.0)
		var rx := cos(ang) * dist
		var rz := sin(ang) * dist
		var ry := height_at(rx, rz)
		var rock := MeshInstance3D.new()
		var sp := SphereMesh.new()
		sp.radius = rng.randf_range(0.55, 1.35)
		sp.height = sp.radius * 1.35
		sp.radial_segments = 7; sp.rings = 4
		rock.mesh = sp; rock.material_override = rock_mat
		rock.position = Vector3(rx, ry + sp.radius * 0.3, rz)
		rock.rotation = Vector3(rng.randf(), rng.randf(), rng.randf())
		add_child(rock)


func _spawn_entities() -> void:
	if npc_scene:
		var npc := npc_scene.instantiate()
		npc.position = Vector3(3.2, 0.22, -2.8)
		add_child(npc)

	var spawn_points: Array[Vector3] = [
		Vector3(14.5, 0.0, -9.5),
		Vector3(19.0, 0.0, 10.5),
		Vector3(-16.0, 0.0, -13.0),
		Vector3(24.0, 0.0, -4.0),
		Vector3(-19.5, 0.0, 14.0)
	]
	if enemy_scene:
		for pt in spawn_points:
			var en := enemy_scene.instantiate()
			en.position = Vector3(pt.x, height_at(pt.x, pt.z) + 0.3, pt.z)
			add_child(en)
