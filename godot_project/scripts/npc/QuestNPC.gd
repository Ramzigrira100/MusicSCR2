extends Node3D
class_name QuestNPC

@export var npc_name_ar: String = "الحكيمة ليرا"
@export var npc_name_en: String = "Elder Lyra"

var marker: MeshInstance3D
var t_acc: float = 0.0


func _ready() -> void:
	add_to_group("interactables")
	_build_npc_visual()


func _build_npc_visual() -> void:
	var robe_mat := StandardMaterial3D.new()
	robe_mat.albedo_color = Color(0.18, 0.28, 0.42)
	robe_mat.roughness = 0.78

	var skin_mat := StandardMaterial3D.new()
	skin_mat.albedo_color = Color(0.88, 0.70, 0.58)
	skin_mat.subsurf_scatter_enabled = true
	skin_mat.subsurf_scatter_strength = 0.4

	var gold_mat := StandardMaterial3D.new()
	gold_mat.albedo_color = Color(0.95, 0.75, 0.28)
	gold_mat.emission_enabled = true
	gold_mat.emission = Color(0.95, 0.75, 0.28)
	gold_mat.emission_energy_multiplier = 1.6

	var robe := MeshInstance3D.new()
	var cyl := CylinderMesh.new(); cyl.top_radius = 0.20; cyl.bottom_radius = 0.36; cyl.height = 1.35
	robe.mesh = cyl; robe.material_override = robe_mat
	robe.position.y = 0.68
	add_child(robe)

	var head := MeshInstance3D.new()
	var sp := SphereMesh.new(); sp.radius = 0.14; sp.height = 0.28
	head.mesh = sp; head.material_override = skin_mat
	head.position.y = 1.52
	add_child(head)

	marker = MeshInstance3D.new()
	var diamond := PrismMesh.new(); diamond.size = Vector3(0.22, 0.32, 0.22)
	marker.mesh = diamond; marker.material_override = gold_mat
	marker.position.y = 2.08
	add_child(marker)


func _process(delta: float) -> void:
	t_acc += delta
	if marker:
		marker.rotation.y += delta * 2.0
		marker.position.y = 2.08 + sin(t_acc * 3.0) * 0.09


func interact(_player: Node) -> void:
	GameState.advance_quest("elder_greeting", 1)
	var lines := [
		GameState.tr_text(
			"مرحباً بكِ يا %s في وادي الرماد. لقد استيقظ حراس الظلال حول الأنقاض." % GameState.heroine_profile["name"],
			"Welcome, %s, to the Ashen Valley. Shadow Sentinels have awakened around the ruins." % GameState.heroine_profile["name"]
		),
		GameState.tr_text(
			"اهزمي 3 من حراس الظلال ثم فعّلي مسلّة النور شرق الوادي لتستعيدي توازن الأرض.",
			"Purge 3 Shadow Sentinels and awaken the eastern Mana Obelisk to restore balance."
		)
	]
	GameState.dialogue_requested.emit(GameState.tr_text(npc_name_ar, npc_name_en), lines)
