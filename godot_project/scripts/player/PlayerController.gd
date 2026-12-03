extends CharacterBody3D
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
	add_to_group("player")
	builder = RealisticFemaleBuilder.new()
	builder.name = "HeroineRig"
	model_root.add_child(builder)
	rig = builder.build_heroine(GameState.heroine_profile)


func set_move_input(vec: Vector2) -> void:
	move_vector = vec.limit_length(1.0)
	is_sprinting = move_vector.length() > 0.88 and GameState.stamina > 6.0


func rotate_camera(delta_xy: Vector2) -> void:
	target_yaw -= delta_xy.x * 0.0055
	target_pitch = clampf(target_pitch - delta_xy.y * 0.0045, -1.05, 0.35)


func trigger_attack() -> void:
	if state == State.DODGE or state == State.SKILL or GameState.hp <= 0.0:
		return
	state = State.ATTACK
	combo_step = (combo_step % 3) + 1
	combo_reset_timer = 1.15
	state_timer = 0.34 if combo_step < 3 else 0.44
	AudioSynth.play_slash()

	# Forward lunge
	var fwd := -model_root.global_transform.basis.z.normalized()
	velocity.x = fwd.x * 4.2
	velocity.z = fwd.z * 4.2

	if rig.has("slash_arc") and rig["slash_arc"] != null:
		var arc: MeshInstance3D = rig["slash_arc"]
		arc.visible = true
		arc.rotation.z = deg_to_rad(-18.0 if combo_step == 1 else (22.0 if combo_step == 2 else 0.0))

	_perform_melee_hit(1.0 if combo_step < 3 else 1.45)


func trigger_dodge() -> void:
	if state == State.DODGE or GameState.hp <= 0.0:
		return
	if not GameState.consume_stamina(24.0):
		return
	state = State.DODGE
	state_timer = 0.36
	invuln_timer = 0.38
	var move_dir := _get_camera_relative_move()
	dodge_dir = move_dir if move_dir.length() > 0.1 else -model_root.global_transform.basis.z.normalized()
	model_root.rotation.y = atan2(-dodge_dir.x, -dodge_dir.z)
	AudioSynth.play_slash()


func trigger_skill() -> void:
	if skill_cooldown > 0.0 or state == State.DODGE or GameState.hp <= 0.0:
		return
	if GameState.mana < 25.0:
		GameState.toast_message.emit(GameState.tr_text("المانا غير كافية", "Not enough Mana"))
		return
	GameState.mana -= 25.0
	GameState.stats_changed.emit()
	skill_cooldown = 4.5
	state = State.SKILL
	state_timer = 0.48
	AudioSynth.play_arcane()
	_spawn_arcane_nova()

	for enemy in get_tree().get_nodes_in_group("enemies"):
		if enemy.global_position.distance_to(global_position) <= 5.0 and enemy.has_method("apply_hit"):
			var push: Vector3 = (enemy.global_position - global_position).normalized()
			enemy.apply_hit(GameState.get_total_attack() * 1.9, push * 7.5, true)


func trigger_interact() -> void:
	if nearby_interactable and nearby_interactable.has_method("interact"):
		nearby_interactable.interact(self)


func receive_damage(raw_dmg: float, knockback: Vector3) -> void:
	if invuln_timer > 0.0 or GameState.hp <= 0.0:
		return
	GameState.take_damage(raw_dmg)
	invuln_timer = 0.45
	AudioSynth.play_hit()
	velocity += knockback
	if GameState.hp <= 0.0:
		GameState.toast_message.emit(GameState.tr_text("سقطت المحاربة! تمت إعادة الإحياء في المعبد", "Fallen! Respawned at Sanctuary"))
		global_position = Vector3(0.0, 2.0, 0.0)
		GameState.hp = GameState.max_hp
		GameState.mana = GameState.max_mana
		GameState.stats_changed.emit()


func _physics_process(delta: float) -> void:
	anim_time += delta
	if invuln_timer > 0.0:
		invuln_timer -= delta
	if skill_cooldown > 0.0:
		skill_cooldown = maxf(0.0, skill_cooldown - delta)
	if combo_reset_timer > 0.0:
		combo_reset_timer -= delta
		if combo_reset_timer <= 0.0:
			combo_step = 0

	# Keyboard fallback for Desktop Godot testing
	var kb := Vector2(
		Input.get_action_strength("ui_right") - Input.get_action_strength("ui_left"),
		Input.get_action_strength("ui_down") - Input.get_action_strength("ui_up")
	)
	var active_input := kb.normalized() if kb.length() > 0.1 else move_vector

	# Smooth camera damping
	cam_yaw = lerp_angle(cam_yaw, target_yaw, 14.0 * delta)
	cam_pitch = lerpf(cam_pitch, target_pitch, 14.0 * delta)
	camera_pivot.rotation = Vector3(cam_pitch, cam_yaw, 0.0)

	# Gravity
	if not is_on_floor():
		velocity.y -= GRAVITY * delta
	else:
		velocity.y = 0.0

	# State machine
	if state_timer > 0.0:
		state_timer -= delta
		if state == State.DODGE:
			velocity.x = dodge_dir.x * DODGE_SPEED
			velocity.z = dodge_dir.z * DODGE_SPEED
		if state_timer <= 0.0:
			state = State.IDLE
			if rig.has("slash_arc") and rig["slash_arc"] != null:
				rig["slash_arc"].visible = false
	else:
		var move_dir := _dir_from_input(active_input)
		if move_dir.length() > 0.05:
			state = State.RUN
			var spd := SPRINT_SPEED if is_sprinting else WALK_SPEED
			if is_sprinting:
				GameState.consume_stamina(14.0 * delta)
			velocity.x = lerpf(velocity.x, move_dir.x * spd, 11.0 * delta)
			velocity.z = lerpf(velocity.z, move_dir.z * spd, 11.0 * delta)
			var target_angle := atan2(-move_dir.x, -move_dir.z)
			model_root.rotation.y = lerp_angle(model_root.rotation.y, target_angle, 12.0 * delta)
			step_accum += delta * (1.8 if is_sprinting else 1.2)
			if step_accum >= 0.48 and is_on_floor():
				step_accum = 0.0
				AudioSynth.play_step()
		else:
			state = State.IDLE
			velocity.x = lerpf(velocity.x, 0.0, 12.0 * delta)
			velocity.z = lerpf(velocity.z, 0.0, 12.0 * delta)

	GameState.regenerate_resources(delta, is_sprinting and state == State.RUN)
	move_and_slide()
	_animate_procedural_rig(delta)
	_check_nearby_interactables()


func _dir_from_input(inp: Vector2) -> Vector3:
	if inp.length() < 0.05:
		return Vector3.ZERO
	var cam_basis := Basis(Vector3.UP, cam_yaw)
	var fwd := -cam_basis.z
	var right := cam_basis.x
	return (right * inp.x - fwd * inp.y).normalized()


func _get_camera_relative_move() -> Vector3:
	return _dir_from_input(move_vector)


func _perform_melee_hit(mult: float) -> void:
	var bodies := attack_area.get_overlapping_bodies()
	var dmg := GameState.get_total_attack() * mult
	var is_crit := randf() < GameState.crit_chance
	if is_crit:
		dmg *= 1.65
	for body in bodies:
		if body.is_in_group("enemies") and body.has_method("apply_hit"):
			var push: Vector3 = (body.global_position - global_position).normalized() * 5.0
			body.apply_hit(dmg, push, is_crit)


func _spawn_arcane_nova() -> void:
	var ring := MeshInstance3D.new()
	var torus := TorusMesh.new()
	torus.inner_radius = 0.6
	torus.outer_radius = 0.85
	ring.mesh = torus
	var mat := StandardMaterial3D.new()
	mat.albedo_color = Color(0.35, 0.78, 1.0, 0.85)
	mat.emission_enabled = true
	mat.emission = Color(0.25, 0.72, 1.0)
	mat.emission_energy_multiplier = 3.0
	mat.transparency = BaseMaterial3D.TRANSPARENCY_ALPHA
	ring.material_override = mat
	get_parent().add_child(ring)
	ring.global_position = global_position + Vector3(0.0, 0.4, 0.0)
	var tw := create_tween()
	tw.set_parallel(true)
	tw.tween_property(ring, "scale", Vector3(5.5, 0.4, 5.5), 0.42)
	tw.tween_property(mat, "albedo_color:a", 0.0, 0.42)
	tw.chain().tween_callback(ring.queue_free)


func _check_nearby_interactables() -> void:
	var nearest: Node = null
	var best_d := 3.4
	for node in get_tree().get_nodes_in_group("interactables"):
		var d: float = node.global_position.distance_to(global_position)
		if d < best_d:
			best_d = d
			nearest = node
	nearby_interactable = nearest


func _animate_procedural_rig(delta: float) -> void:
	if rig.get("custom_glb", false) or not rig.has("joints"):
		return
	var j: Dictionary = rig["joints"]
	var speed := Vector2(velocity.x, velocity.z).length()
	var run_blend := clampf(speed / WALK_SPEED, 0.0, 1.35)
	var stride := sin(anim_time * (9.5 if is_sprinting else 7.2))

	# Hips & Spine
	var hips: Node3D = j["Hips"]
	var spine: Node3D = j["Spine"]
	var chest: Node3D = j["Chest"]
	var head: Node3D = j["Head"]

	if state == State.DODGE:
		hips.position.y = lerpf(hips.position.y, 0.68, 14.0 * delta)
		spine.rotation.x = lerpf(spine.rotation.x, 0.75, 14.0 * delta)
	elif state == State.ATTACK:
		hips.position.y = lerpf(hips.position.y, 0.90, 14.0 * delta)
		var swing_dir := -1.0 if combo_step % 2 == 1 else 1.0
		spine.rotation.y = lerpf(spine.rotation.y, swing_dir * 0.52, 16.0 * delta)
		chest.rotation.x = lerpf(chest.rotation.x, 0.18, 14.0 * delta)
	else:
		hips.position.y = lerpf(hips.position.y, 0.95 + absf(stride) * 0.035 * run_blend + sin(anim_time * 2.2) * 0.01, 12.0 * delta)
		hips.rotation.z = lerpf(hips.rotation.z, stride * 0.055 * run_blend, 10.0 * delta)
		spine.rotation.x = lerpf(spine.rotation.x, 0.14 * run_blend, 10.0 * delta)
		spine.rotation.y = lerpf(spine.rotation.y, -stride * 0.08 * run_blend, 10.0 * delta)
		chest.rotation.x = lerpf(chest.rotation.x, sin(anim_time * 2.2) * 0.025, 10.0 * delta)

	head.rotation.x = lerpf(head.rotation.x, -0.05 * run_blend, 8.0 * delta)

	# Legs
	var thigh_l: Node3D = j["ThighL"]
	var thigh_r: Node3D = j["ThighR"]
	var shin_l: Node3D = j["ShinL"]
	var shin_r: Node3D = j["ShinR"]

	thigh_l.rotation.x = lerpf(thigh_l.rotation.x, stride * 0.62 * run_blend, 14.0 * delta)
	thigh_r.rotation.x = lerpf(thigh_r.rotation.x, -stride * 0.62 * run_blend, 14.0 * delta)
	shin_l.rotation.x = lerpf(shin_l.rotation.x, maxf(0.0, -stride) * 0.65 * run_blend, 14.0 * delta)
	shin_r.rotation.x = lerpf(shin_r.rotation.x, maxf(0.0, stride) * 0.65 * run_blend, 14.0 * delta)

	# Arms & Sword Swing
	var arm_l: Node3D = j["UpperArmL"]
	var arm_r: Node3D = j["UpperArmR"]
	var fore_l: Node3D = j["ForearmL"]
	var fore_r: Node3D = j["ForearmR"]

	if state == State.ATTACK:
		var t_swing := 1.0 - (state_timer / 0.36)
		arm_r.rotation.x = lerpf(-1.6, 0.45, t_swing)
		arm_r.rotation.z = lerpf(0.75, -0.85, t_swing) if combo_step % 2 == 1 else lerpf(-0.85, 0.75, t_swing)
		fore_r.rotation.x = -0.35
		arm_l.rotation.x = 0.35
	elif state == State.SKILL:
		arm_l.rotation.x = lerpf(arm_l.rotation.x, -1.75, 14.0 * delta)
		arm_r.rotation.x = lerpf(arm_r.rotation.x, -1.75, 14.0 * delta)
	else:
		arm_l.rotation.x = lerpf(arm_l.rotation.x, -stride * 0.45 * run_blend, 12.0 * delta)
		arm_r.rotation.x = lerpf(arm_r.rotation.x, stride * 0.35 * run_blend - 0.15, 12.0 * delta)
		arm_l.rotation.z = lerpf(arm_l.rotation.z, -0.14, 10.0 * delta)
		arm_r.rotation.z = lerpf(arm_r.rotation.z, 0.18, 10.0 * delta)
		fore_l.rotation.x = lerpf(fore_l.rotation.x, -0.35 * run_blend - 0.12, 10.0 * delta)
		fore_r.rotation.x = lerpf(fore_r.rotation.x, -0.45 * run_blend - 0.18, 10.0 * delta)

	# Flowing Hair & Cloak Wind Sway
	var wind := sin(anim_time * 3.8) * 0.08 + run_blend * 0.32
	for s in rig.get("hair_strands", []):
		var strand: Node3D = s
		strand.rotation.x = lerpf(strand.rotation.x, wind * 0.65, 8.0 * delta)
	for c in rig.get("cloak_panels", []):
		var panel: Node3D = c
		panel.rotation.x = lerpf(panel.rotation.x, wind * 0.85, 8.0 * delta)
