extends Node

signal stats_changed
signal inventory_changed
signal quest_updated(quest_id: String)
signal toast_message(text: String)
signal dialogue_requested(npc_name: String, lines: Array)

const SAVE_PATH := "user://ashen_valence_save.json"

var language: String = "ar"
var quality_preset: String = "mobile_balanced"

# Heroine Visual Profile (Realistic Female Rig Parameters)
var heroine_profile := {
	"name": "ليلى (Lyra)",
	"class_id": "blade_dancer",
	"skin_color": Color(0.859, 0.647, 0.510, 1.0),
	"hair_color": Color(0.239, 0.137, 0.094, 1.0),
	"eye_color": Color(0.176, 0.478, 0.431, 1.0),
	"hair_style": "long_wavy",
	"armor_primary": Color(0.431, 0.114, 0.165, 1.0),
	"armor_secondary": Color(0.149, 0.118, 0.141, 1.0),
	"armor_metal": Color(0.769, 0.804, 0.851, 1.0),
	"armor_accent": Color(0.847, 0.635, 0.290, 1.0),
	"cloak_color": Color(0.325, 0.075, 0.118, 1.0)
}

# RPG Core Attributes
var level: int = 1
var xp: int = 0
var xp_to_next: int = 100 * 1
var gold: int = 120

var max_hp: float = 130.0
var hp: float = 130.0
var max_mana: float = 80.0
var mana: float = 80.0
var max_stamina: float = 120.0
var stamina: float = 120.0

var base_attack: float = 24.0
var base_defense: float = 10.0
var crit_chance: float = 0.22
var equipped_weapon_bonus: float = 6.0

# Inventory
var inventory: Array[Dictionary] = [
	{
		"id": "crimson_potion",
		"name_ar": "جرعة شفاء قرمزية",
		"name_en": "Crimson Healing Vial",
		"type": "consumable",
		"count": 4,
		"heal_hp": 55.0
	},
	{
		"id": "ether_crystal",
		"name_ar": "بلورة مانا نقية",
		"name_en": "Pure Ether Crystal",
		"type": "consumable",
		"count": 2,
		"restore_mana": 45.0
	},
	{
		"id": "valkyrie_blade",
		"name_ar": "نصل الفالكيري الفولاذي",
		"name_en": "Valkyrie Steel Longsword",
		"type": "weapon",
		"count": 1,
		"atk_bonus": 6.0,
		"equipped": true
	}
]

# Quests
var quests: Dictionary = {
	"elder_greeting": {
		"title_ar": "لقاء الحكيمة ليرا",
		"title_en": "Speak with Elder Lyra",
		"desc_ar": "تحدث مع الحكيمة ليرا عند معبد الوادي الحجري.",
		"desc_en": "Talk to Elder Lyra near the Stone Sanctuary.",
		"progress": 0,
		"target": 1,
		"completed": false,
		"reward_xp": 50,
		"reward_gold": 40
	},
	"shadow_hunt": {
		"title_ar": "تطهير حراس الظلال",
		"title_en": "Purge the Shadow Sentinels",
		"desc_ar": "اهزم 3 من حراس الظلال المتجولين حول الأنقاض.",
		"desc_en": "Defeat 3 Shadow Sentinels patrolling the outer ruins.",
		"progress": 0,
		"target": 3,
		"completed": false,
		"reward_xp": 140,
		"reward_gold": 90
	},
	"obelisk_seal": {
		"title_ar": "تفعيل مسلّة النور",
		"title_en": "Awaken the Mana Obelisk",
		"desc_ar": "اقترب من المسلة الزرقاء في شرق الوادي وفعّل الختم.",
		"desc_en": "Reach the eastern Mana Obelisk and activate its seal.",
		"progress": 0,
		"target": 1,
		"completed": false,
		"reward_xp": 180,
		"reward_gold": 150
	}
}


func _ready() -> void:
	load_game()


func tr_text(ar: String, en: String) -> String:
	return ar if language == "ar" else en


func get_total_attack() -> float:
	return base_attack + equipped_weapon_bonus + float(level - 1) * 3.5


func take_damage(amount: float) -> float:
	var mitigated := maxf(2.0, amount - base_defense * 0.45)
	hp = maxf(0.0, hp - mitigated)
	stats_changed.emit()
	return mitigated


func heal(amount: float) -> void:
	hp = minf(max_hp, hp + amount)
	stats_changed.emit()


func restore_mana(amount: float) -> void:
	mana = minf(max_mana, mana + amount)
	stats_changed.emit()


func consume_stamina(amount: float) -> bool:
	if stamina < amount:
		return false
	stamina -= amount
	stats_changed.emit()
	return true


func regenerate_resources(delta: float, is_sprinting: bool) -> void:
	var changed := false
	if not is_sprinting and stamina < max_stamina:
		stamina = minf(max_stamina, stamina + 18.0 * delta)
		changed = true
	if mana < max_mana:
		mana = minf(max_mana, mana + 4.5 * delta)
		changed = true
	if changed:
		stats_changed.emit()


func add_xp(amount: int) -> void:
	xp += amount
	while xp >= xp_to_next:
		xp -= xp_to_next
		level += 1
		xp_to_next = int(float(xp_to_next) * 1.35)
		max_hp += 18.0
		max_mana += 10.0
		max_stamina += 8.0
		base_attack += 4.0
		base_defense += 2.0
		hp = max_hp
		mana = max_mana
		stamina = max_stamina
		AudioSynth.play_quest_chime()
		toast_message.emit(tr_text("ترتقي للمستوى %d!" % level, "Level Up! Reached Level %d" % level))
	stats_changed.emit()


func add_gold(amount: int) -> void:
	gold += amount
	stats_changed.emit()


func use_item(item_id: String) -> bool:
	for i in range(inventory.size()):
		var item := inventory[i]
		if item.get("id", "") == item_id and int(item.get("count", 0)) > 0:
			if item.get("type", "") == "consumable":
				if item.has("heal_hp"):
					if hp >= max_hp:
						toast_message.emit(tr_text("الصحة ممتلئة بالفعل", "Health is already full"))
						return false
					heal(float(item["heal_hp"]))
					AudioSynth.play_heal()
				if item.has("restore_mana"):
					restore_mana(float(item["restore_mana"]))
					AudioSynth.play_heal()
				item["count"] = int(item["count"]) - 1
				inventory_changed.emit()
				return true
	return false


func add_item_count(item_id: String, delta_count: int) -> void:
	for item in inventory:
		if item.get("id", "") == item_id:
			item["count"] = int(item.get("count", 0)) + delta_count
			inventory_changed.emit()
			return


func advance_quest(quest_id: String, step: int = 1) -> void:
	if not quests.has(quest_id):
		return
	var q: Dictionary = quests[quest_id]
	if bool(q.get("completed", false)):
		return
	q["progress"] = mini(int(q["target"]), int(q["progress"]) + step)
	if int(q["progress"]) >= int(q["target"]):
		q["completed"] = true
		add_xp(int(q["reward_xp"]))
		add_gold(int(q["reward_gold"]))
		AudioSynth.play_quest_chime()
		toast_message.emit(tr_text("اكتملت المهمة: " + q["title_ar"], "Quest Completed: " + q["title_en"]))
	quest_updated.emit(quest_id)


func save_game() -> void:
	var payload := {
		"level": level,
		"xp": xp,
		"xp_to_next": xp_to_next,
		"gold": gold,
		"hp": hp,
		"max_hp": max_hp,
		"mana": mana,
		"max_mana": max_mana,
		"language": language,
		"quality_preset": quality_preset,
		"quests": quests,
		"inventory": inventory
	}
	var file := FileAccess.open(SAVE_PATH, FileAccess.WRITE)
	if file:
		file.store_string(JSON.stringify(payload, "\t"))
		file.close()
		toast_message.emit(tr_text("تم حفظ التقدم بنجاح", "Progress saved"))


func load_game() -> void:
	if not FileAccess.file_exists(SAVE_PATH):
		return
	var file := FileAccess.open(SAVE_PATH, FileAccess.READ)
	if not file:
		return
	var parsed: Variant = JSON.parse_string(file.get_as_text())
	file.close()
	if typeof(parsed) != TYPE_DICTIONARY:
		return
	var data: Dictionary = parsed
	level = int(data.get("level", level))
	xp = int(data.get("xp", xp))
	xp_to_next = int(data.get("xp_to_next", xp_to_next))
	gold = int(data.get("gold", gold))
	max_hp = float(data.get("max_hp", max_hp))
	hp = clampf(float(data.get("hp", max_hp)), 20.0, max_hp)
	max_mana = float(data.get("max_mana", max_mana))
	mana = float(data.get("mana", max_mana))
	language = str(data.get("language", language))
	quality_preset = str(data.get("quality_preset", quality_preset))
	if data.has("quests") and typeof(data["quests"]) == TYPE_DICTIONARY:
		quests = data["quests"]
	if data.has("inventory") and typeof(data["inventory"]) == TYPE_ARRAY:
		inventory.assign(data["inventory"])
	stats_changed.emit()
	inventory_changed.emit()
