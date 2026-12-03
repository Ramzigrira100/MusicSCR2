import { GodotFileEntry } from './types';

export function buildWorldAndAIFiles(): GodotFileEntry[] {
  const terrainShader = `shader_type spatial;
render_mode cull_back, diffuse_burley, specular_schlick_ggx;

varying vec3 world_pos;
varying vec3 world_norm;

float hash21(vec2 p) {
\tp = fract(p * vec2(123.34, 456.21));
\tp += dot(p, p + 45.32);
\treturn fract(p.x * p.y);
}

float noise2d(vec2 p) {
\tvec2 i = floor(p);
\tvec2 f = fract(p);
\tf = f * f * (3.0 - 2.0 * f);
\tfloat a = hash21(i);
\tfloat b = hash21(i + vec2(1.0, 0.0));
\tfloat c = hash21(i + vec2(0.0, 1.0));
\tfloat d = hash21(i + vec2(1.0, 1.0));
\treturn mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
}

void vertex() {
\tworld_pos = (MODEL_MATRIX * vec4(VERTEX, 1.0)).xyz;
\tworld_norm = normalize((MODEL_MATRIX * vec4(NORMAL, 0.0)).xyz);
}

void fragment() {
\tfloat n1 = noise2d(world_pos.xz * 0.28);
\tfloat n2 = noise2d(world_pos.xz * 1.45);
\tfloat slope = clamp(1.0 - world_norm.y, 0.0, 1.0);

\t// Sanctuary stone plaza near center (radius ~9m)
\tfloat plaza_dist = length(world_pos.xz);
\tfloat plaza_mask = 1.0 - smoothstep(7.5, 10.2, plaza_dist);

\t// Winding dirt path toward eastern obelisk (x > 0)
\tfloat path_line = abs(world_pos.z - sin(world_pos.x * 0.14) * 5.0);
\tfloat path_mask = (1.0 - smoothstep(1.8, 3.6, path_line)) * smoothstep(7.0, 11.0, plaza_dist);

\tvec3 grass_col = mix(vec3(0.14, 0.25, 0.13), vec3(0.22, 0.34, 0.16), n1 * 0.7 + n2 * 0.3);
\tvec3 dirt_col = mix(vec3(0.28, 0.21, 0.15), vec3(0.36, 0.28, 0.20), n2);
\tvec3 rock_col = mix(vec3(0.24, 0.26, 0.29), vec3(0.38, 0.40, 0.43), n1 * 0.6 + n2 * 0.4);
\tvec3 stone_tile = mix(vec3(0.31, 0.32, 0.34), vec3(0.42, 0.42, 0.40), step(0.15, fract(world_pos.x * 0.5)) * step(0.15, fract(world_pos.z * 0.5)));

\tvec3 col = mix(grass_col, dirt_col, path_mask * 0.85);
\tcol = mix(col, rock_col, smoothstep(0.18, 0.45, slope));
\tcol = mix(col, stone_tile, plaza_mask);

\tALBEDO = col;
\tROUGHNESS = mix(0.88, 0.68, plaza_mask + smoothstep(0.2, 0.5, slope) * 0.4);
\tMETALLIC = 0.02;
}
`;

  const worldBuilderGd = `extends Node3D
class_name WorldBuilder

const TERRAIN_SIZE := 140.0
const TERRAIN_RES := 76

@export var enemy_scene: PackedScene
@export var npc_scene: PackedScene

var _obelisk_activated: bool = false
var _obelisk_crystal: MeshInstance3D


func _ready() -> void:
\t_build_terrain()
\t_build_sanctuary_ruins()
\t_build_campfire(Vector3(-4.2, height_at(-4.2, 3.5), 3.5))
\t_build_mana_obelisk(Vector3(28.0, height_at(28.0, 2.5), 2.5))
\t_build_trees_and_rocks()
\t_spawn_entities()


static func height_at(x: float, z: float) -> float:
\tvar dist := Vector2(x, z).length()
\t# Flat central sanctuary plaza
\tif dist < 9.5:
\t\treturn 0.0
\tvar blend := smoothstep(9.5, 18.0, dist)
\tvar hills := sin(x * 0.065) * cos(z * 0.065) * 3.2 + sin(x * 0.15 + z * 0.11) * 0.85
\t# Natural mountain rim beyond radius 48m
\tvar rim := maxf(0.0, dist - 48.0) * 0.48
\treturn (hills + rim) * blend


func _build_terrain() -> void:
\tvar st := SurfaceTool.new()
\tst.begin(Mesh.PRIMITIVE_TRIANGLES)
\tvar half := TERRAIN_SIZE * 0.5
\tvar step := TERRAIN_SIZE / float(TERRAIN_RES)

\tfor gz in range(TERRAIN_RES):
\t\tfor gx in range(TERRAIN_RES):
\t\t\tvar x0 := -half + float(gx) * step
\t\t\tvar z0 := -half + float(gz) * step
\t\t\tvar x1 := x0 + step
\t\t\tvar z1 := z0 + step

\t\t\tvar p00 := Vector3(x0, height_at(x0, z0), z0)
\t\t\tvar p10 := Vector3(x1, height_at(x1, z0), z0)
\t\t\tvar p11 := Vector3(x1, height_at(x1, z1), z1)
\t\t\tvar p01 := Vector3(x0, height_at(x0, z1), z1)

\t\t\tst.add_vertex(p00); st.add_vertex(p10); st.add_vertex(p11)
\t\t\tst.add_vertex(p00); st.add_vertex(p11); st.add_vertex(p01)

\tst.generate_normals()
\tvar mesh := st.commit()

\tvar mi := MeshInstance3D.new()
\tmi.mesh = mesh
\tmi.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
\tvar shader := load("res://shaders/terrain_pbr.gdshader") as Shader
\tif shader:
\t\tvar mat := ShaderMaterial.new()
\t\tmat.shader = shader
\t\tmi.material_override = mat

\tvar body := StaticBody3D.new()
\tvar col := CollisionShape3D.new()
\tcol.shape = mesh.create_trimesh_shape()
\tbody.add_child(col)
\tbody.add_child(mi)
\tadd_child(body)


func _build_sanctuary_ruins() -> void:
\tvar stone_mat := StandardMaterial3D.new()
\tstone_mat.albedo_color = Color(0.42, 0.43, 0.45)
\tstone_mat.roughness = 0.85

\t# Raised Stone Dais
\tvar dais := StaticBody3D.new()
\tvar dais_mesh := MeshInstance3D.new()
\tvar cyl := CylinderMesh.new()
\tcyl.top_radius = 7.4
\tcyl.bottom_radius = 8.2
\tcyl.height = 0.35
\tdais_mesh.mesh = cyl
\tdais_mesh.material_override = stone_mat
\tvar dais_col := CollisionShape3D.new()
\tvar shape := CylinderShape3D.new()
\tshape.radius = 7.8
\tshape.height = 0.35
\tdais_col.shape = shape
\tdais.position = Vector3(0.0, 0.05, 0.0)
\tdais.add_child(dais_mesh)
\tdais.add_child(dais_col)
\tadd_child(dais)

\t# Ring of Ancient Stone Pillars
\tfor i in range(8):
\t\tif i == 2:
\t\t\tcontinue # Open entrance path east
\t\tvar ang := float(i) * TAU / 8.0
\t\tvar px := cos(ang) * 7.2
\t\tvar pz := sin(ang) * 7.2
\t\tvar h := 4.4 if i % 2 == 0 else 2.7
\t\t_create_pillar(Vector3(px, h * 0.5, pz), h, stone_mat)


func _create_pillar(pos: Vector3, height: float, mat: Material) -> void:
\tvar sb := StaticBody3D.new()
\tsb.position = pos
\tvar mi := MeshInstance3D.new()
\tvar cyl := CylinderMesh.new()
\tcyl.top_radius = 0.46
\tcyl.bottom_radius = 0.56
\tcyl.height = height
\tmi.mesh = cyl
\tmi.material_override = mat
\tvar cs := CollisionShape3D.new()
\tvar sh := CylinderShape3D.new()
\tsh.radius = 0.54
\tsh.height = height
\tcs.shape = sh
\tsb.add_child(mi)
\tsb.add_child(cs)
\tadd_child(sb)


func _build_campfire(pos: Vector3) -> void:
\tvar camp := Node3D.new()
\tcamp.position = pos
\tadd_child(camp)

\tvar log_mat := StandardMaterial3D.new()
\tlog_mat.albedo_color = Color(0.24, 0.14, 0.09)
\tlog_mat.roughness = 0.9
\tfor i in range(4):
\t\tvar l := MeshInstance3D.new()
\t\tvar c := CylinderMesh.new()
\t\tc.top_radius = 0.09; c.bottom_radius = 0.11; c.height = 0.95
\t\tl.mesh = c; l.material_override = log_mat
\t\tl.rotation = Vector3(deg_to_rad(78.0), float(i) * PI * 0.5, 0.0)
\t\tl.position = Vector3(0.0, 0.16, 0.0)
\t\tcamp.add_child(l)

\tvar light := OmniLight3D.new()
\tlight.light_color = Color(1.0, 0.58, 0.22)
\tlight.light_energy = 2.6
\tlight.omni_range = 10.5
\tlight.position = Vector3(0.0, 0.7, 0.0)
\tcamp.add_child(light)

\tvar embers := GPUParticles3D.new()
\tembers.position = Vector3(0.0, 0.35, 0.0)
\tembers.amount = 24
\tembers.lifetime = 1.3
\tvar pmat := ParticleProcessMaterial.new()
\tpmat.direction = Vector3(0.0, 1.0, 0.0)
\tpmat.spread = 18.0
\tpmat.initial_velocity_min = 0.8
\tpmat.initial_velocity_max = 1.6
\tpmat.gravity = Vector3(0.0, 0.4, 0.0)
\tpmat.scale_min = 0.06
\tpmat.scale_max = 0.14
\tpmat.color = Color(1.0, 0.52, 0.12)
\tembers.process_material = pmat
\tvar q := QuadMesh.new()
\tq.size = Vector2(0.18, 0.18)
\tvar qmat := StandardMaterial3D.new()
\tqmat.billboard_mode = BaseMaterial3D.BILLBOARD_PARTICLES
\tqmat.emission_enabled = true
\tqmat.emission = Color(1.0, 0.45, 0.1)
\tqmat.emission_energy_multiplier = 3.0
\tq.material = qmat
\tembers.draw_pass_1 = q
\tcamp.add_child(embers)


func _build_mana_obelisk(pos: Vector3) -> void:
\tvar ob := StaticBody3D.new()
\tob.position = pos
\tob.add_to_group("interactables")
\tvar script := GDScript.new()
\tscript.source_code = """extends StaticBody3D
var crystal: MeshInstance3D
var light: OmniLight3D
var activated := false

func _process(delta: float) -> void:
\tif crystal:
\t\tcrystal.rotation.y += delta * (2.6 if activated else 0.8)

func interact(_player: Node) -> void:
\tif activated:
\t\tGameState.toast_message.emit(GameState.tr_text("المسلّة مفعّلة بالفعل", "Obelisk is already awakened"))
\t\treturn
\tactivated = true
\tAudioSynth.play_arcane()
\tif light:
\t\tlight.light_color = Color(0.35, 0.95, 0.72)
\t\tlight.light_energy = 4.2
\tGameState.advance_quest("obelisk_seal", 1)
"""
\tscript.reload()
\tob.set_script(script)

\tvar base_mat := StandardMaterial3D.new()
\tbase_mat.albedo_color = Color(0.18, 0.21, 0.27)
\tbase_mat.roughness = 0.55
\tbase_mat.metallic = 0.35

\tvar base_mi := MeshInstance3D.new()
\tvar base_box := BoxMesh.new()
\tbase_box.size = Vector3(2.2, 0.8, 2.2)
\tbase_mi.mesh = base_box
\tbase_mi.material_override = base_mat
\tbase_mi.position = Vector3(0.0, 0.4, 0.0)
\tob.add_child(base_mi)

\tvar col := CollisionShape3D.new()
\tvar bshape := BoxShape3D.new()
\tbshape.size = Vector3(2.2, 4.0, 2.2)
\tcol.shape = bshape
\tcol.position = Vector3(0.0, 2.0, 0.0)
\tob.add_child(col)

\t_obelisk_crystal = MeshInstance3D.new()
\tvar prism := CylinderMesh.new()
\tprism.top_radius = 0.05; prism.bottom_radius = 0.55; prism.height = 3.2; prism.radial_segments = 6
\t_obelisk_crystal.mesh = prism
\tvar cry_mat := StandardMaterial3D.new()
\tcry_mat.albedo_color = Color(0.22, 0.68, 0.96)
\tcry_mat.emission_enabled = true
\tcry_mat.emission = Color(0.18, 0.62, 1.0)
\tcry_mat.emission_energy_multiplier = 2.4
\tcry_mat.roughness = 0.15
\t_obelisk_crystal.material_override = cry_mat
\t_obelisk_crystal.position = Vector3(0.0, 2.6, 0.0)
\tob.add_child(_obelisk_crystal)

\tvar ob_light := OmniLight3D.new()
\tob_light.light_color = Color(0.25, 0.72, 1.0)
\tob_light.light_energy = 2.8
\tob_light.omni_range = 12.0
\tob_light.position = Vector3(0.0, 2.8, 0.0)
\tob.add_child(ob_light)

\tob.set("crystal", _obelisk_crystal)
\tob.set("light", ob_light)
\tadd_child(ob)


func _build_trees_and_rocks() -> void:
\tvar trunk_mat := StandardMaterial3D.new()
\ttrunk_mat.albedo_color = Color(0.25, 0.17, 0.12)
\ttrunk_mat.roughness = 0.92

\tvar leaf_mat := StandardMaterial3D.new()
\tleaf_mat.albedo_color = Color(0.13, 0.28, 0.15)
\tleaf_mat.roughness = 0.78

\tvar rock_mat := StandardMaterial3D.new()
\trock_mat.albedo_color = Color(0.32, 0.34, 0.37)
\trock_mat.roughness = 0.86

\tvar rng := RandomNumberGenerator.new()
\trng.seed = 42077
\tfor i in range(44):
\t\tvar ang := rng.randf_range(0.0, TAU)
\t\tvar dist := rng.randf_range(13.5, 48.0)
\t\tvar tx := cos(ang) * dist
\t\tvar tz := sin(ang) * dist
\t\tif Vector2(tx - 28.0, tz - 2.5).length() < 4.5:
\t\t\tcontinue
\t\tvar ty := height_at(tx, tz)
\t\tvar sc := rng.randf_range(0.85, 1.45)

\t\tvar tree := StaticBody3D.new()
\t\ttree.position = Vector3(tx, ty, tz)
\t\tvar trunk := MeshInstance3D.new()
\t\tvar tcyl := CylinderMesh.new()
\t\ttcyl.top_radius = 0.18 * sc; tcyl.bottom_radius = 0.28 * sc; tcyl.height = 2.6 * sc
\t\ttrunk.mesh = tcyl; trunk.material_override = trunk_mat
\t\ttrunk.position.y = 1.3 * sc
\t\ttree.add_child(trunk)

\t\tfor layer in range(3):
\t\t\tvar crown := MeshInstance3D.new()
\t\t\tvar cone := CylinderMesh.new()
\t\t\tcone.top_radius = 0.05
\t\t\tcone.bottom_radius = (1.65 - float(layer) * 0.32) * sc
\t\t\tcone.height = 2.2 * sc
\t\t\tcone.radial_segments = 8
\t\t\tcrown.mesh = cone; crown.material_override = leaf_mat
\t\t\tcrown.position.y = (2.6 + float(layer) * 1.15) * sc
\t\t\ttree.add_child(crown)

\t\tvar cs := CollisionShape3D.new()
\t\tvar sh := CylinderShape3D.new()
\t\tsh.radius = 0.35 * sc; sh.height = 2.6 * sc
\t\tcs.shape = sh; cs.position.y = 1.3 * sc
\t\ttree.add_child(cs)
\t\tadd_child(tree)

\t# Scattered Boulders
\tfor j in range(22):
\t\tvar ang := rng.randf_range(0.0, TAU)
\t\tvar dist := rng.randf_range(12.0, 44.0)
\t\tvar rx := cos(ang) * dist
\t\tvar rz := sin(ang) * dist
\t\tvar ry := height_at(rx, rz)
\t\tvar rock := MeshInstance3D.new()
\t\tvar sp := SphereMesh.new()
\t\tsp.radius = rng.randf_range(0.55, 1.35)
\t\tsp.height = sp.radius * 1.35
\t\tsp.radial_segments = 7; sp.rings = 4
\t\trock.mesh = sp; rock.material_override = rock_mat
\t\trock.position = Vector3(rx, ry + sp.radius * 0.3, rz)
\t\trock.rotation = Vector3(rng.randf(), rng.randf(), rng.randf())
\t\tadd_child(rock)


func _spawn_entities() -> void:
\tif npc_scene:
\t\tvar npc := npc_scene.instantiate()
\t\tnpc.position = Vector3(3.2, 0.22, -2.8)
\t\tadd_child(npc)

\tvar spawn_points: Array[Vector3] = [
\t\tVector3(14.5, 0.0, -9.5),
\t\tVector3(19.0, 0.0, 10.5),
\t\tVector3(-16.0, 0.0, -13.0),
\t\tVector3(24.0, 0.0, -4.0),
\t\tVector3(-19.5, 0.0, 14.0)
\t]
\tif enemy_scene:
\t\tfor pt in spawn_points:
\t\t\tvar en := enemy_scene.instantiate()
\t\t\ten.position = Vector3(pt.x, height_at(pt.x, pt.z) + 0.3, pt.z)
\t\t\tadd_child(en)
`;

  const enemyAiGd = `extends CharacterBody3D
class_name EnemyAI

@export var max_hp: float = 95.0
@export var attack_damage: float = 14.0
@export var move_speed: float = 3.6
@export var aggro_range: float = 11.5
@export var attack_range: float = 2.1

var hp: float = 95.0
var home_pos: Vector3
var attack_cooldown: float = 0.0
var windup_timer: float = 0.0
var is_dead: bool = false
var anim_t: float = 0.0

var visual_root: Node3D
var eye_mat: StandardMaterial3D
var body_mat: StandardMaterial3D
var hp_bar_fill: MeshInstance3D


func _ready() -> void:
\tadd_to_group("enemies")
\thp = max_hp
\thome_pos = global_position
\t_build_golem_mesh()


func _build_golem_mesh() -> void:
\tvisual_root = Node3D.new()
\tadd_child(visual_root)

\tbody_mat = StandardMaterial3D.new()
\tbody_mat.albedo_color = Color(0.14, 0.15, 0.19)
\tbody_mat.roughness = 0.55
\tbody_mat.metallic = 0.45

\teye_mat = StandardMaterial3D.new()
\teye_mat.albedo_color = Color(1.0, 0.25, 0.18)
\teye_mat.emission_enabled = true
\teye_mat.emission = Color(1.0, 0.22, 0.12)
\teye_mat.emission_energy_multiplier = 2.5

\t# Torso
\tvar torso := MeshInstance3D.new()
\tvar tb := BoxMesh.new(); tb.size = Vector3(0.95, 1.05, 0.58)
\ttorso.mesh = tb; torso.material_override = body_mat
\ttorso.position.y = 1.35
\tvisual_root.add_child(torso)

\t# Head + Glowing Eyes
\tvar head := MeshInstance3D.new()
\tvar hb := BoxMesh.new(); hb.size = Vector3(0.45, 0.45, 0.45)
\thead.mesh = hb; head.material_override = body_mat
\thead.position.y = 2.12
\tvisual_root.add_child(head)

\tfor side in [-0.11, 0.11]:
\t\tvar eye := MeshInstance3D.new()
\t\tvar eb := SphereMesh.new(); eb.radius = 0.055; eb.height = 0.11
\t\teye.mesh = eb; eye.material_override = eye_mat
\t\teye.position = Vector3(side, 2.14, 0.22)
\t\tvisual_root.add_child(eye)

\t# Floating World HP Bar
\tvar bg := MeshInstance3D.new()
\tvar bg_box := BoxMesh.new(); bg_box.size = Vector3(1.1, 0.1, 0.04)
\tbg.mesh = bg_box
\tvar bg_m := StandardMaterial3D.new(); bg_m.albedo_color = Color(0.08, 0.08, 0.1); bg_m.shading_mode = BaseMaterial3D.SHADING_MODE_UNSHADED
\tbg.material_override = bg_m
\tbg.position = Vector3(0.0, 2.7, 0.0)
\tadd_child(bg)

\thp_bar_fill = MeshInstance3D.new()
\tvar f_box := BoxMesh.new(); f_box.size = Vector3(1.04, 0.07, 0.05)
\thp_bar_fill.mesh = f_box
\tvar f_m := StandardMaterial3D.new(); f_m.albedo_color = Color(0.88, 0.22, 0.24); f_m.shading_mode = BaseMaterial3D.SHADING_MODE_UNSHADED
\thp_bar_fill.material_override = f_m
\thp_bar_fill.position = Vector3(0.0, 2.7, 0.01)
\tadd_child(hp_bar_fill)


func apply_hit(dmg: float, knockback: Vector3, is_crit: bool) -> void:
\tif is_dead:
\t\treturn
\thp = maxf(0.0, hp - dmg)
\tvelocity += knockback
\tAudioSynth.play_hit()

\tif hp_bar_fill:
\t\tvar ratio := clampf(hp / max_hp, 0.0, 1.0)
\t\thp_bar_fill.scale.x = maxf(0.01, ratio)

\t# Hit flash
\tbody_mat.emission_enabled = true
\tbody_mat.emission = Color(1.0, 0.85, 0.45) if is_crit else Color(0.95, 0.35, 0.35)
\tbody_mat.emission_energy_multiplier = 1.6
\tvar tw := create_tween()
\ttw.tween_property(body_mat, "emission_energy_multiplier", 0.0, 0.16)

\tif hp <= 0.0:
\t\t_die()


func _die() -> void:
\tis_dead = true
\tvisible = false
\t$CollisionShape3D.set_deferred("disabled", true)
\tGameState.add_xp(45)
\tGameState.add_gold(25)
\tGameState.advance_quest("shadow_hunt", 1)
\tif randf() < 0.55:
\t\tGameState.add_item_count("crimson_potion", 1)
\t\tGameState.toast_message.emit(GameState.tr_text("حصلت على جرعة شفاء!", "Looted Crimson Healing Vial!"))

\t# Respawn after 18s
\tawait get_tree().create_timer(18.0).timeout
\thp = max_hp
\tif hp_bar_fill:
\t\thp_bar_fill.scale.x = 1.0
\tglobal_position = home_pos
\tis_dead = false
\tvisible = true
\t$CollisionShape3D.set_deferred("disabled", false)


func _physics_process(delta: float) -> void:
\tif is_dead:
\t\treturn
\tanim_t += delta
\tif not is_on_floor():
\t\tvelocity.y -= 20.0 * delta
\telse:
\t\tvelocity.y = 0.0

\tif attack_cooldown > 0.0:
\t\tattack_cooldown -= delta

\tvar player := get_tree().get_first_node_in_group("player") as Node3D
\tif player:
\t\tvar to_player := player.global_position - global_position
\t\tvar flat_dist := Vector2(to_player.x, to_player.z).length()
\t\tif flat_dist < aggro_range:
\t\t\tvar look_ang := atan2(to_player.x, to_player.z)
\t\t\tvisual_root.rotation.y = lerp_angle(visual_root.rotation.y, look_ang, 8.0 * delta)
\t\t\tif flat_dist <= attack_range:
\t\t\t\tvelocity.x = lerpf(velocity.x, 0.0, 10.0 * delta)
\t\t\t\tvelocity.z = lerpf(velocity.z, 0.0, 10.0 * delta)
\t\t\t\tif attack_cooldown <= 0.0:
\t\t\t\t\tattack_cooldown = 1.85
\t\t\t\t\t_execute_attack(player)
\t\t\telse:
\t\t\t\tvar dir := Vector2(to_player.x, to_player.z).normalized()
\t\t\t\tvelocity.x = lerpf(velocity.x, dir.x * move_speed, 6.0 * delta)
\t\t\t\tvelocity.z = lerpf(velocity.z, dir.y * move_speed, 6.0 * delta)
\t\t\t\tvisual_root.position.y = absf(sin(anim_t * 6.0)) * 0.08
\t\telse:
\t\t\tvelocity.x = lerpf(velocity.x, 0.0, 5.0 * delta)
\t\t\tvelocity.z = lerpf(velocity.z, 0.0, 5.0 * delta)

\tmove_and_slide()


func _execute_attack(player: Node3D) -> void:
\teye_mat.emission_energy_multiplier = 6.0
\tvar tw := create_tween()
\ttw.tween_property(visual_root, "scale", Vector3(1.12, 0.92, 1.12), 0.25)
\ttw.tween_callback(func() -> void:
\t\tif is_dead or not is_instance_valid(player):
\t\t\treturn
\t\teye_mat.emission_energy_multiplier = 2.5
\t\tvisual_root.scale = Vector3.ONE
\t\tif player.global_position.distance_to(global_position) <= attack_range + 0.8 and player.has_method("receive_damage"):
\t\t\tvar kb := (player.global_position - global_position).normalized() * 6.0
\t\t\tplayer.receive_damage(attack_damage, kb)
\t)
`;

  const questNpcGd = `extends Node3D
class_name QuestNPC

@export var npc_name_ar: String = "الحكيمة ليرا"
@export var npc_name_en: String = "Elder Lyra"

var marker: MeshInstance3D
var t_acc: float = 0.0


func _ready() -> void:
\tadd_to_group("interactables")
\t_build_npc_visual()


func _build_npc_visual() -> void:
\tvar robe_mat := StandardMaterial3D.new()
\trobe_mat.albedo_color = Color(0.18, 0.28, 0.42)
\trobe_mat.roughness = 0.78

\tvar skin_mat := StandardMaterial3D.new()
\tskin_mat.albedo_color = Color(0.88, 0.70, 0.58)
\tskin_mat.subsurf_scatter_enabled = true
\tskin_mat.subsurf_scatter_strength = 0.4

\tvar gold_mat := StandardMaterial3D.new()
\tgold_mat.albedo_color = Color(0.95, 0.75, 0.28)
\tgold_mat.emission_enabled = true
\tgold_mat.emission = Color(0.95, 0.75, 0.28)
\tgold_mat.emission_energy_multiplier = 1.6

\tvar robe := MeshInstance3D.new()
\tvar cyl := CylinderMesh.new(); cyl.top_radius = 0.20; cyl.bottom_radius = 0.36; cyl.height = 1.35
\trobe.mesh = cyl; robe.material_override = robe_mat
\trobe.position.y = 0.68
\tadd_child(robe)

\tvar head := MeshInstance3D.new()
\tvar sp := SphereMesh.new(); sp.radius = 0.14; sp.height = 0.28
\thead.mesh = sp; head.material_override = skin_mat
\thead.position.y = 1.52
\tadd_child(head)

\tmarker = MeshInstance3D.new()
\tvar diamond := PrismMesh.new(); diamond.size = Vector3(0.22, 0.32, 0.22)
\tmarker.mesh = diamond; marker.material_override = gold_mat
\tmarker.position.y = 2.08
\tadd_child(marker)


func _process(delta: float) -> void:
\tt_acc += delta
\tif marker:
\t\tmarker.rotation.y += delta * 2.0
\t\tmarker.position.y = 2.08 + sin(t_acc * 3.0) * 0.09


func interact(_player: Node) -> void:
\tGameState.advance_quest("elder_greeting", 1)
\tvar lines := [
\t\tGameState.tr_text(
\t\t\t"مرحباً بكِ يا %s في وادي الرماد. لقد استيقظ حراس الظلال حول الأنقاض." % GameState.heroine_profile["name"],
\t\t\t"Welcome, %s, to the Ashen Valley. Shadow Sentinels have awakened around the ruins." % GameState.heroine_profile["name"]
\t\t),
\t\tGameState.tr_text(
\t\t\t"اهزمي 3 من حراس الظلال ثم فعّلي مسلّة النور شرق الوادي لتستعيدي توازن الأرض.",
\t\t\t"Purge 3 Shadow Sentinels and awaken the eastern Mana Obelisk to restore balance."
\t\t)
\t]
\tGameState.dialogue_requested.emit(GameState.tr_text(npc_name_ar, npc_name_en), lines)
`;

  return [
    {
      path: 'shaders/terrain_pbr.gdshader',
      category: 'shader',
      language: 'glsl',
      summaryAr: 'مظلل تضاريس PBR ثلاثي الأبعاد يدمج العشب والمسارات الترابية والصخور وساحة المعبد',
      content: terrainShader,
    },
    {
      path: 'scripts/world/WorldBuilder.gd',
      category: 'script',
      language: 'gdscript',
      summaryAr: 'مولد عالم الوادي ثلاثي الأبعاد: التضاريس، أطلال المعبد، نار المخيم، مسلّة المانا، والأشجار',
      content: worldBuilderGd,
    },
    {
      path: 'scripts/enemies/EnemyAI.gd',
      category: 'script',
      language: 'gdscript',
      summaryAr: 'ذكاء اصطناعي لأعداء حراس الظلال مع شريط صحة ثلاثي الأبعاد، هجوم، غنائم، وإعادة ظهور',
      content: enemyAiGd,
    },
    {
      path: 'scripts/npc/QuestNPC.gd',
      category: 'script',
      language: 'gdscript',
      summaryAr: 'شخصية الحكيمة ليرا التفاعلية بنظام المهام والحوار العربي والإنجليزي',
      content: questNpcGd,
    },
  ];
}
