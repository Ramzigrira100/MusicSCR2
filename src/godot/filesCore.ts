import { ARMOR_PALETTES, GodotFileEntry, GodotProjectConfig } from './types';

function hexToGdColor(hex: string): string {
  const clean = hex.replace('#', '');
  const r = parseInt(clean.slice(0, 2), 16) / 255;
  const g = parseInt(clean.slice(2, 4), 16) / 255;
  const b = parseInt(clean.slice(4, 6), 16) / 255;
  return `Color(${r.toFixed(3)}, ${g.toFixed(3)}, ${b.toFixed(3)}, 1.0)`;
}

export function buildCoreFiles(cfg: GodotProjectConfig): GodotFileEntry[] {
  const palette = ARMOR_PALETTES[cfg.armorTheme];
  const msaa = cfg.androidQuality === 'mobile_high' ? 2 : cfg.androidQuality === 'mobile_balanced' ? 1 : 0;
  const shadowQuality = cfg.androidQuality === 'mobile_high' ? 2 : 1;

  const classStats =
    cfg.heroineClass === 'blade_dancer'
      ? { maxHp: 130, maxMana: 80, maxStamina: 120, atk: 24, def: 10, crit: 0.22 }
      : cfg.heroineClass === 'arcane_warden'
        ? { maxHp: 115, maxMana: 140, maxStamina: 100, atk: 19, def: 9, crit: 0.16 }
        : { maxHp: 120, maxMana: 95, maxStamina: 135, atk: 22, def: 8, crit: 0.28 };

  const projectGodot = `; Engine configuration file.
; Generated for Godot 4.7.2 Android Mobile Renderer
; Best edited using the Godot Editor on Android or Desktop.

config_version=5

[application]

config/name="${cfg.projectName}"
config/description="3D Action RPG with Realistic Female Protagonist for Android (Godot 4.7)"
run/main_scene="res://scenes/Main.tscn"
config/features=PackedStringArray("4.7", "Mobile")
config/icon="res://icon.svg"

[autoload]

GameState="*res://scripts/autoload/GameState.gd"
AudioSynth="*res://scripts/autoload/AudioSynth.gd"

[display]

window/size/viewport_width=1280
window/size/viewport_height=720
window/size/mode=3
window/stretch/mode="canvas_items"
window/stretch/aspect="expand"
window/handheld/orientation=0

[input_devices]

pointing/emulate_touch_from_mouse=true
pointing/emulate_mouse_from_touch=false

[rendering]

renderer/rendering_method="mobile"
renderer/rendering_method.mobile="mobile"
textures/vram_compression/import_etc2_astc=true
anti_aliasing/quality/msaa_3d=${msaa}
lights_and_shadows/positional_shadow/soft_shadow_filter_quality=${shadowQuality}
environment/defaults/default_clear_color=Color(0.08, 0.11, 0.16, 1)
`;

  const exportPresets = `[preset.0]

name="Android"
platform="Android"
runnable=true
advanced_options=false
dedicated_server=false
custom_features=""
export_filter="all_resources"
include_filter=""
exclude_filter=""
export_path="build/${cfg.projectName.replace(/\s+/g, '')}.apk"
encryption_include_filters=""
encryption_exclude_filters=""
encrypt_pck=false
encrypt_directory=false

[preset.0.options]

custom_template/debug=""
custom_template/release=""
gradle_build/use_gradle_build=false
gradle_build/export_format=0
gradle_build/min_sdk=""
gradle_build/target_sdk=""
architectures/armeabi-v7a=true
architectures/arm64-v8a=true
architectures/x86=false
architectures/x86_64=false
version/code=1
version/name="1.0.0"
package/unique_name="${cfg.packageId}"
package/name="${cfg.projectName}"
package/signed=true
screen/immersive_mode=true
screen/support_small=true
screen/support_normal=true
screen/support_large=true
screen/support_xlarge=true
graphics/opengl_debug=false
xr_features/xr_mode=0
permissions/vibrate=true
permissions/internet=false
`;

  const iconSvg = `<svg xmlns="http://www.w3.org/2000/svg" width="128" height="128" viewBox="0 0 128 128">
  <defs>
    <linearGradient id="bg" x1="0" y1="0" x2="1" y2="1">
      <stop offset="0%" stop-color="#141a26"/>
      <stop offset="100%" stop-color="#090c12"/>
    </linearGradient>
    <linearGradient id="blade" x1="0" y1="0" x2="0" y2="1">
      <stop offset="0%" stop-color="#f3f6fc"/>
      <stop offset="100%" stop-color="#8b9bb4"/>
    </linearGradient>
  </defs>
  <rect width="128" height="128" rx="26" fill="url(#bg)"/>
  <circle cx="64" cy="64" r="44" fill="none" stroke="${palette.accent}" stroke-width="3" opacity="0.85"/>
  <path d="M64 20 L71 78 L64 84 L57 78 Z" fill="url(#blade)"/>
  <rect x="46" y="76" width="36" height="6" rx="3" fill="${palette.accent}"/>
  <rect x="61" y="82" width="6" height="18" rx="2" fill="${palette.primary}"/>
  <circle cx="64" cy="103" r="5" fill="${palette.accent}"/>
</svg>
`;

  const gameStateGd = `extends Node

signal stats_changed
signal inventory_changed
signal quest_updated(quest_id: String)
signal toast_message(text: String)
signal dialogue_requested(npc_name: String, lines: Array)

const SAVE_PATH := "user://ashen_valence_save.json"

var language: String = "${cfg.defaultLanguage}"
var quality_preset: String = "${cfg.androidQuality}"

# Heroine Visual Profile (Realistic Female Rig Parameters)
var heroine_profile := {
\t"name": "${cfg.heroineName}",
\t"class_id": "${cfg.heroineClass}",
\t"skin_color": ${hexToGdColor(cfg.skinTone)},
\t"hair_color": ${hexToGdColor(cfg.hairColor)},
\t"eye_color": ${hexToGdColor(cfg.eyeColor)},
\t"hair_style": "${cfg.hairStyle}",
\t"armor_primary": ${hexToGdColor(palette.primary)},
\t"armor_secondary": ${hexToGdColor(palette.secondary)},
\t"armor_metal": ${hexToGdColor(palette.metal)},
\t"armor_accent": ${hexToGdColor(palette.accent)},
\t"cloak_color": ${hexToGdColor(palette.cloak)}
}

# RPG Core Attributes
var level: int = ${cfg.startingLevel}
var xp: int = 0
var xp_to_next: int = 100 * ${cfg.startingLevel}
var gold: int = 120

var max_hp: float = ${classStats.maxHp}.0
var hp: float = ${classStats.maxHp}.0
var max_mana: float = ${classStats.maxMana}.0
var mana: float = ${classStats.maxMana}.0
var max_stamina: float = ${classStats.maxStamina}.0
var stamina: float = ${classStats.maxStamina}.0

var base_attack: float = ${classStats.atk}.0
var base_defense: float = ${classStats.def}.0
var crit_chance: float = ${classStats.crit}
var equipped_weapon_bonus: float = 6.0

# Inventory
var inventory: Array[Dictionary] = [
\t{
\t\t"id": "crimson_potion",
\t\t"name_ar": "جرعة شفاء قرمزية",
\t\t"name_en": "Crimson Healing Vial",
\t\t"type": "consumable",
\t\t"count": 4,
\t\t"heal_hp": 55.0
\t},
\t{
\t\t"id": "ether_crystal",
\t\t"name_ar": "بلورة مانا نقية",
\t\t"name_en": "Pure Ether Crystal",
\t\t"type": "consumable",
\t\t"count": 2,
\t\t"restore_mana": 45.0
\t},
\t{
\t\t"id": "valkyrie_blade",
\t\t"name_ar": "نصل الفالكيري الفولاذي",
\t\t"name_en": "Valkyrie Steel Longsword",
\t\t"type": "weapon",
\t\t"count": 1,
\t\t"atk_bonus": 6.0,
\t\t"equipped": true
\t}
]

# Quests
var quests: Dictionary = {
\t"elder_greeting": {
\t\t"title_ar": "لقاء الحكيمة ليرا",
\t\t"title_en": "Speak with Elder Lyra",
\t\t"desc_ar": "تحدث مع الحكيمة ليرا عند معبد الوادي الحجري.",
\t\t"desc_en": "Talk to Elder Lyra near the Stone Sanctuary.",
\t\t"progress": 0,
\t\t"target": 1,
\t\t"completed": false,
\t\t"reward_xp": 50,
\t\t"reward_gold": 40
\t},
\t"shadow_hunt": {
\t\t"title_ar": "تطهير حراس الظلال",
\t\t"title_en": "Purge the Shadow Sentinels",
\t\t"desc_ar": "اهزم 3 من حراس الظلال المتجولين حول الأنقاض.",
\t\t"desc_en": "Defeat 3 Shadow Sentinels patrolling the outer ruins.",
\t\t"progress": 0,
\t\t"target": 3,
\t\t"completed": false,
\t\t"reward_xp": 140,
\t\t"reward_gold": 90
\t},
\t"obelisk_seal": {
\t\t"title_ar": "تفعيل مسلّة النور",
\t\t"title_en": "Awaken the Mana Obelisk",
\t\t"desc_ar": "اقترب من المسلة الزرقاء في شرق الوادي وفعّل الختم.",
\t\t"desc_en": "Reach the eastern Mana Obelisk and activate its seal.",
\t\t"progress": 0,
\t\t"target": 1,
\t\t"completed": false,
\t\t"reward_xp": 180,
\t\t"reward_gold": 150
\t}
}


func _ready() -> void:
\tload_game()


func tr_text(ar: String, en: String) -> String:
\treturn ar if language == "ar" else en


func get_total_attack() -> float:
\treturn base_attack + equipped_weapon_bonus + float(level - 1) * 3.5


func take_damage(amount: float) -> float:
\tvar mitigated := maxf(2.0, amount - base_defense * 0.45)
\thp = maxf(0.0, hp - mitigated)
\tstats_changed.emit()
\treturn mitigated


func heal(amount: float) -> void:
\thp = minf(max_hp, hp + amount)
\tstats_changed.emit()


func restore_mana(amount: float) -> void:
\tmana = minf(max_mana, mana + amount)
\tstats_changed.emit()


func consume_stamina(amount: float) -> bool:
\tif stamina < amount:
\t\treturn false
\tstamina -= amount
\tstats_changed.emit()
\treturn true


func regenerate_resources(delta: float, is_sprinting: bool) -> void:
\tvar changed := false
\tif not is_sprinting and stamina < max_stamina:
\t\tstamina = minf(max_stamina, stamina + 18.0 * delta)
\t\tchanged = true
\tif mana < max_mana:
\t\tmana = minf(max_mana, mana + 4.5 * delta)
\t\tchanged = true
\tif changed:
\t\tstats_changed.emit()


func add_xp(amount: int) -> void:
\txp += amount
\twhile xp >= xp_to_next:
\t\txp -= xp_to_next
\t\tlevel += 1
\t\txp_to_next = int(float(xp_to_next) * 1.35)
\t\tmax_hp += 18.0
\t\tmax_mana += 10.0
\t\tmax_stamina += 8.0
\t\tbase_attack += 4.0
\t\tbase_defense += 2.0
\t\thp = max_hp
\t\tmana = max_mana
\t\tstamina = max_stamina
\t\tAudioSynth.play_quest_chime()
\t\ttoast_message.emit(tr_text("ترتقي للمستوى %d!" % level, "Level Up! Reached Level %d" % level))
\tstats_changed.emit()


func add_gold(amount: int) -> void:
\tgold += amount
\tstats_changed.emit()


func use_item(item_id: String) -> bool:
\tfor i in range(inventory.size()):
\t\tvar item := inventory[i]
\t\tif item.get("id", "") == item_id and int(item.get("count", 0)) > 0:
\t\t\tif item.get("type", "") == "consumable":
\t\t\t\tif item.has("heal_hp"):
\t\t\t\t\tif hp >= max_hp:
\t\t\t\t\t\ttoast_message.emit(tr_text("الصحة ممتلئة بالفعل", "Health is already full"))
\t\t\t\t\t\treturn false
\t\t\t\t\theal(float(item["heal_hp"]))
\t\t\t\t\tAudioSynth.play_heal()
\t\t\t\tif item.has("restore_mana"):
\t\t\t\t\trestore_mana(float(item["restore_mana"]))
\t\t\t\t\tAudioSynth.play_heal()
\t\t\t\titem["count"] = int(item["count"]) - 1
\t\t\t\tinventory_changed.emit()
\t\t\t\treturn true
\treturn false


func add_item_count(item_id: String, delta_count: int) -> void:
\tfor item in inventory:
\t\tif item.get("id", "") == item_id:
\t\t\titem["count"] = int(item.get("count", 0)) + delta_count
\t\t\tinventory_changed.emit()
\t\t\treturn


func advance_quest(quest_id: String, step: int = 1) -> void:
\tif not quests.has(quest_id):
\t\treturn
\tvar q: Dictionary = quests[quest_id]
\tif bool(q.get("completed", false)):
\t\treturn
\tq["progress"] = mini(int(q["target"]), int(q["progress"]) + step)
\tif int(q["progress"]) >= int(q["target"]):
\t\tq["completed"] = true
\t\tadd_xp(int(q["reward_xp"]))
\t\tadd_gold(int(q["reward_gold"]))
\t\tAudioSynth.play_quest_chime()
\t\ttoast_message.emit(tr_text("اكتملت المهمة: " + q["title_ar"], "Quest Completed: " + q["title_en"]))
\tquest_updated.emit(quest_id)


func save_game() -> void:
\tvar payload := {
\t\t"level": level,
\t\t"xp": xp,
\t\t"xp_to_next": xp_to_next,
\t\t"gold": gold,
\t\t"hp": hp,
\t\t"max_hp": max_hp,
\t\t"mana": mana,
\t\t"max_mana": max_mana,
\t\t"language": language,
\t\t"quality_preset": quality_preset,
\t\t"quests": quests,
\t\t"inventory": inventory
\t}
\tvar file := FileAccess.open(SAVE_PATH, FileAccess.WRITE)
\tif file:
\t\tfile.store_string(JSON.stringify(payload, "\\t"))
\t\tfile.close()
\t\ttoast_message.emit(tr_text("تم حفظ التقدم بنجاح", "Progress saved"))


func load_game() -> void:
\tif not FileAccess.file_exists(SAVE_PATH):
\t\treturn
\tvar file := FileAccess.open(SAVE_PATH, FileAccess.READ)
\tif not file:
\t\treturn
\tvar parsed: Variant = JSON.parse_string(file.get_as_text())
\tfile.close()
\tif typeof(parsed) != TYPE_DICTIONARY:
\t\treturn
\tvar data: Dictionary = parsed
\tlevel = int(data.get("level", level))
\txp = int(data.get("xp", xp))
\txp_to_next = int(data.get("xp_to_next", xp_to_next))
\tgold = int(data.get("gold", gold))
\tmax_hp = float(data.get("max_hp", max_hp))
\thp = clampf(float(data.get("hp", max_hp)), 20.0, max_hp)
\tmax_mana = float(data.get("max_mana", max_mana))
\tmana = float(data.get("mana", max_mana))
\tlanguage = str(data.get("language", language))
\tquality_preset = str(data.get("quality_preset", quality_preset))
\tif data.has("quests") and typeof(data["quests"]) == TYPE_DICTIONARY:
\t\tquests = data["quests"]
\tif data.has("inventory") and typeof(data["inventory"]) == TYPE_ARRAY:
\t\tinventory.assign(data["inventory"])
\tstats_changed.emit()
\tinventory_changed.emit()
`;

  const audioSynthGd = `extends Node

# Pure Procedural Sound Synthesizer for Android (zero external audio file dependencies)
const SAMPLE_RATE := 22050

var _players: Array[AudioStreamPlayer] = []
var _streams: Dictionary = {}


func _ready() -> void:
\tfor i in range(6):
\t\tvar p := AudioStreamPlayer.new()
\t\tp.volume_db = -6.0
\t\tadd_child(p)
\t\t_players.append(p)
\t_streams["slash"] = _build_noise_sweep(0.18, 950.0, 240.0, 0.45)
\t_streams["hit"] = _build_impact(0.16, 165.0)
\t_streams["step"] = _build_impact(0.08, 95.0)
\t_streams["arcane"] = _build_chord(0.45, [329.6, 493.9, 659.3])
\t_streams["heal"] = _build_chord(0.35, [523.2, 659.3, 784.0])
\t_streams["quest"] = _build_chord(0.55, [440.0, 554.4, 659.3, 880.0])


func _play(key: String, pitch_jitter: float = 0.06, vol_db: float = -6.0) -> void:
\tif not _streams.has(key):
\t\treturn
\tfor p in _players:
\t\tif not p.playing:
\t\t\tp.stream = _streams[key]
\t\t\tp.pitch_scale = 1.0 + randf_range(-pitch_jitter, pitch_jitter)
\t\t\tp.volume_db = vol_db
\t\t\tp.play()
\t\t\treturn


func play_slash() -> void:
\t_play("slash", 0.1, -5.0)


func play_hit() -> void:
\t_play("hit", 0.08, -3.0)


func play_step() -> void:
\t_play("step", 0.12, -16.0)


func play_arcane() -> void:
\t_play("arcane", 0.03, -4.0)


func play_heal() -> void:
\t_play("heal", 0.02, -5.0)


func play_quest_chime() -> void:
\t_play("quest", 0.0, -4.0)


func _to_wav(samples: PackedFloat32Array) -> AudioStreamWAV:
\tvar bytes := PackedByteArray()
\tbytes.resize(samples.size() * 2)
\tfor i in range(samples.size()):
\t\tvar s := clampi(int(samples[i] * 32767.0), -32768, 32767)
\t\tbytes[i * 2] = s & 0xFF
\t\tbytes[i * 2 + 1] = (s >> 8) & 0xFF
\tvar wav := AudioStreamWAV.new()
\twav.format = AudioStreamWAV.FORMAT_16_BITS
\twav.mix_rate = SAMPLE_RATE
\twav.stereo = false
\twav.data = bytes
\treturn wav


func _build_noise_sweep(dur: float, f_start: float, f_end: float, amp: float) -> AudioStreamWAV:
\tvar count := int(dur * SAMPLE_RATE)
\tvar buf := PackedFloat32Array()
\tbuf.resize(count)
\tvar phase := 0.0
\tvar lp := 0.0
\tfor i in range(count):
\t\tvar t := float(i) / float(count)
\t\tvar env := sin(t * PI) * (1.0 - t * 0.4)
\t\tvar freq := lerpf(f_start, f_end, t)
\t\tphase += TAU * freq / float(SAMPLE_RATE)
\t\tvar noise := randf_range(-1.0, 1.0)
\t\tlp = lerpf(lp, noise, 0.25)
\t\tbuf[i] = (lp * 0.65 + sin(phase) * 0.35) * env * amp
\treturn _to_wav(buf)


func _build_impact(dur: float, base_freq: float) -> AudioStreamWAV:
\tvar count := int(dur * SAMPLE_RATE)
\tvar buf := PackedFloat32Array()
\tbuf.resize(count)
\tvar phase := 0.0
\tfor i in range(count):
\t\tvar t := float(i) / float(count)
\t\tvar env := exp(-t * 14.0)
\t\tvar freq := lerpf(base_freq * 1.8, base_freq * 0.45, t)
\t\tphase += TAU * freq / float(SAMPLE_RATE)
\t\tvar thud := sin(phase) + randf_range(-0.3, 0.3) * exp(-t * 25.0)
\t\tbuf[i] = thud * env * 0.55
\treturn _to_wav(buf)


func _build_chord(dur: float, freqs: Array) -> AudioStreamWAV:
\tvar count := int(dur * SAMPLE_RATE)
\tvar buf := PackedFloat32Array()
\tbuf.resize(count)
\tfor i in range(count):
\t\tvar t := float(i) / float(count)
\t\tvar env := minf(1.0, t * 14.0) * exp(-t * 3.5)
\t\tvar sum := 0.0
\t\tfor idx in range(freqs.size()):
\t\t\tvar f := float(freqs[idx])
\t\t\tsum += sin(TAU * f * float(i) / float(SAMPLE_RATE)) * (1.0 / float(freqs.size()))
\t\tbuf[i] = sum * env * 0.48
\treturn _to_wav(buf)
`;

  return [
    {
      path: 'project.godot',
      category: 'config',
      language: 'ini',
      summaryAr: 'ملف إعدادات مشروع Godot 4.7 الرئيسي المهيأ لمعالج Mobile Vulkan واللمس على أندرويد',
      content: projectGodot,
    },
    {
      path: 'export_presets.cfg',
      category: 'config',
      language: 'ini',
      summaryAr: 'إعدادات التصدير المباشر لأندرويد (ARM64-v8a & ARMv7 APK)',
      content: exportPresets,
    },
    {
      path: 'icon.svg',
      category: 'config',
      language: 'xml',
      summaryAr: 'أيقونة اللعبة المتجهية عالية الدقة لتطبيق الأندرويد',
      content: iconSvg,
    },
    {
      path: 'scripts/autoload/GameState.gd',
      category: 'script',
      language: 'gdscript',
      summaryAr: 'نظام الـ RPG الأساسي: الخصائص، المستويات، الحقيبة، المهام، والحفظ بصيغة JSON',
      content: gameStateGd,
    },
    {
      path: 'scripts/autoload/AudioSynth.gd',
      category: 'script',
      language: 'gdscript',
      summaryAr: 'مولد المؤثرات الصوتية الإجرائي (السيوف، الضربات، السحر، الخطوات) بدون ملفات خارجية',
      content: audioSynthGd,
    },
  ];
}
