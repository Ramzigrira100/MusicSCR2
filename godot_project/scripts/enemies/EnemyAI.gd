extends CharacterBody3D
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
	add_to_group("enemies")
	hp = max_hp
	home_pos = global_position
	_build_golem_mesh()


func _build_golem_mesh() -> void:
	visual_root = Node3D.new()
	add_child(visual_root)

	body_mat = StandardMaterial3D.new()
	body_mat.albedo_color = Color(0.14, 0.15, 0.19)
	body_mat.roughness = 0.55
	body_mat.metallic = 0.45

	eye_mat = StandardMaterial3D.new()
	eye_mat.albedo_color = Color(1.0, 0.25, 0.18)
	eye_mat.emission_enabled = true
	eye_mat.emission = Color(1.0, 0.22, 0.12)
	eye_mat.emission_energy_multiplier = 2.5

	# Torso
	var torso := MeshInstance3D.new()
	var tb := BoxMesh.new(); tb.size = Vector3(0.95, 1.05, 0.58)
	torso.mesh = tb; torso.material_override = body_mat
	torso.position.y = 1.35
	visual_root.add_child(torso)

	# Head + Glowing Eyes
	var head := MeshInstance3D.new()
	var hb := BoxMesh.new(); hb.size = Vector3(0.45, 0.45, 0.45)
	head.mesh = hb; head.material_override = body_mat
	head.position.y = 2.12
	visual_root.add_child(head)

	for side in [-0.11, 0.11]:
		var eye := MeshInstance3D.new()
		var eb := SphereMesh.new(); eb.radius = 0.055; eb.height = 0.11
		eye.mesh = eb; eye.material_override = eye_mat
		eye.position = Vector3(side, 2.14, 0.22)
		visual_root.add_child(eye)

	# Floating World HP Bar
	var bg := MeshInstance3D.new()
	var bg_box := BoxMesh.new(); bg_box.size = Vector3(1.1, 0.1, 0.04)
	bg.mesh = bg_box
	var bg_m := StandardMaterial3D.new(); bg_m.albedo_color = Color(0.08, 0.08, 0.1); bg_m.shading_mode = BaseMaterial3D.SHADING_MODE_UNSHADED
	bg.material_override = bg_m
	bg.position = Vector3(0.0, 2.7, 0.0)
	add_child(bg)

	hp_bar_fill = MeshInstance3D.new()
	var f_box := BoxMesh.new(); f_box.size = Vector3(1.04, 0.07, 0.05)
	hp_bar_fill.mesh = f_box
	var f_m := StandardMaterial3D.new(); f_m.albedo_color = Color(0.88, 0.22, 0.24); f_m.shading_mode = BaseMaterial3D.SHADING_MODE_UNSHADED
	hp_bar_fill.material_override = f_m
	hp_bar_fill.position = Vector3(0.0, 2.7, 0.01)
	add_child(hp_bar_fill)


func apply_hit(dmg: float, knockback: Vector3, is_crit: bool) -> void:
	if is_dead:
		return
	hp = maxf(0.0, hp - dmg)
	velocity += knockback
	AudioSynth.play_hit()

	if hp_bar_fill:
		var ratio := clampf(hp / max_hp, 0.0, 1.0)
		hp_bar_fill.scale.x = maxf(0.01, ratio)

	# Hit flash
	body_mat.emission_enabled = true
	body_mat.emission = Color(1.0, 0.85, 0.45) if is_crit else Color(0.95, 0.35, 0.35)
	body_mat.emission_energy_multiplier = 1.6
	var tw := create_tween()
	tw.tween_property(body_mat, "emission_energy_multiplier", 0.0, 0.16)

	if hp <= 0.0:
		_die()


func _die() -> void:
	is_dead = true
	visible = false
	$CollisionShape3D.set_deferred("disabled", true)
	GameState.add_xp(45)
	GameState.add_gold(25)
	GameState.advance_quest("shadow_hunt", 1)
	if randf() < 0.55:
		GameState.add_item_count("crimson_potion", 1)
		GameState.toast_message.emit(GameState.tr_text("حصلت على جرعة شفاء!", "Looted Crimson Healing Vial!"))

	# Respawn after 18s
	await get_tree().create_timer(18.0).timeout
	hp = max_hp
	if hp_bar_fill:
		hp_bar_fill.scale.x = 1.0
	global_position = home_pos
	is_dead = false
	visible = true
	$CollisionShape3D.set_deferred("disabled", false)


func _physics_process(delta: float) -> void:
	if is_dead:
		return
	anim_t += delta
	if not is_on_floor():
		velocity.y -= 20.0 * delta
	else:
		velocity.y = 0.0

	if attack_cooldown > 0.0:
		attack_cooldown -= delta

	var player := get_tree().get_first_node_in_group("player") as Node3D
	if player:
		var to_player := player.global_position - global_position
		var flat_dist := Vector2(to_player.x, to_player.z).length()
		if flat_dist < aggro_range:
			var look_ang := atan2(to_player.x, to_player.z)
			visual_root.rotation.y = lerp_angle(visual_root.rotation.y, look_ang, 8.0 * delta)
			if flat_dist <= attack_range:
				velocity.x = lerpf(velocity.x, 0.0, 10.0 * delta)
				velocity.z = lerpf(velocity.z, 0.0, 10.0 * delta)
				if attack_cooldown <= 0.0:
					attack_cooldown = 1.85
					_execute_attack(player)
			else:
				var dir := Vector2(to_player.x, to_player.z).normalized()
				velocity.x = lerpf(velocity.x, dir.x * move_speed, 6.0 * delta)
				velocity.z = lerpf(velocity.z, dir.y * move_speed, 6.0 * delta)
				visual_root.position.y = absf(sin(anim_t * 6.0)) * 0.08
		else:
			velocity.x = lerpf(velocity.x, 0.0, 5.0 * delta)
			velocity.z = lerpf(velocity.z, 0.0, 5.0 * delta)

	move_and_slide()


func _execute_attack(player: Node3D) -> void:
	eye_mat.emission_energy_multiplier = 6.0
	var tw := create_tween()
	tw.tween_property(visual_root, "scale", Vector3(1.12, 0.92, 1.12), 0.25)
	tw.tween_callback(func() -> void:
		if is_dead or not is_instance_valid(player):
			return
		eye_mat.emission_energy_multiplier = 2.5
		visual_root.scale = Vector3.ONE
		if player.global_position.distance_to(global_position) <= attack_range + 0.8 and player.has_method("receive_damage"):
			var kb := (player.global_position - global_position).normalized() * 6.0
			player.receive_damage(attack_damage, kb)
	)
