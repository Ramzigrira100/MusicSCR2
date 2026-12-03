import { GodotFileEntry, GodotProjectConfig } from './types';

export function buildHUDAndSceneFiles(cfg: GodotProjectConfig): GodotFileEntry[] {
  const mobileHudGd = `extends CanvasLayer

@export var player_path: NodePath

var player: PlayerController

# Multi-Touch Tracking for Android
var joy_touch_id: int = -1
var cam_touch_id: int = -1
var joy_origin: Vector2 = Vector2(150.0, 560.0)
var joy_radius: float = 82.0
var joy_knob_pos: Vector2 = Vector2(150.0, 560.0)

# UI References
var joy_base_panel: Panel
var joy_knob_panel: Panel
var hp_bar: ProgressBar
var stamina_bar: ProgressBar
var mana_bar: ProgressBar
var xp_bar: ProgressBar
var lvl_label: Label
var gold_label: Label
var quest_label: Label
var toast_label: Label
var interact_btn: Button
var inv_overlay: PanelContainer
var inv_list: VBoxContainer
var dlg_overlay: PanelContainer
var dlg_title: Label
var dlg_body: Label
var dlg_lines: Array = []
var dlg_idx: int = 0
var lang_btn: Button
var qual_btn: Button


func _ready() -> void:
\tlayer = 10
\tif not player_path.is_empty():
\t\tplayer = get_node_or_null(player_path) as PlayerController
\tif not player:
\t\tplayer = get_tree().get_first_node_in_group("player") as PlayerController

\t_build_hud_layout()
\tGameState.stats_changed.connect(_refresh_stats)
\tGameState.quest_updated.connect(func(_id: String) -> void: _refresh_quests())
\tGameState.inventory_changed.connect(_refresh_inventory)
\tGameState.toast_message.connect(_show_toast)
\tGameState.dialogue_requested.connect(_open_dialogue)

\t_refresh_stats()
\t_refresh_quests()
\t_refresh_inventory()


func _process(_delta: float) -> void:
\tif player and interact_btn:
\t\tinteract_btn.visible = player.nearby_interactable != null
\t\tinteract_btn.text = GameState.tr_text("تفاعل", "Interact")


func _unhandled_input(event: InputEvent) -> void:
\tvar vp_size := get_viewport().get_visible_rect().size
\tjoy_origin = Vector2(145.0, vp_size.y - 145.0)

\tif event is InputEventScreenTouch:
\t\tvar ev := event as InputEventScreenTouch
\t\tif ev.pressed:
\t\t\tif ev.position.x < vp_size.x * 0.38 and joy_touch_id == -1:
\t\t\t\tjoy_touch_id = ev.index
\t\t\t\t_update_joystick(ev.position)
\t\t\telif ev.position.x >= vp_size.x * 0.38 and cam_touch_id == -1:
\t\t\t\tcam_touch_id = ev.index
\t\telse:
\t\t\tif ev.index == joy_touch_id:
\t\t\t\tjoy_touch_id = -1
\t\t\t\t_reset_joystick()
\t\t\telif ev.index == cam_touch_id:
\t\t\t\tcam_touch_id = -1

\telif event is InputEventScreenDrag:
\t\tvar drag := event as InputEventScreenDrag
\t\tif drag.index == joy_touch_id:
\t\t\t_update_joystick(drag.position)
\t\telif drag.index == cam_touch_id and player:
\t\t\tplayer.rotate_camera(drag.relative)


func _update_joystick(pos: Vector2) -> void:
\tvar diff := pos - joy_origin
\tvar clamped := diff.limit_length(joy_radius)
\tjoy_knob_pos = joy_origin + clamped
\tif joy_knob_panel:
\t\tjoy_knob_panel.position = joy_knob_pos - Vector2(28.0, 28.0)
\tif player:
\t\tvar vec := clamped / joy_radius
\t\tplayer.set_move_input(Vector2(vec.x, vec.y))


func _reset_joystick() -> void:
\tvar vp_size := get_viewport().get_visible_rect().size
\tjoy_origin = Vector2(145.0, vp_size.y - 145.0)
\tif joy_knob_panel:
\t\tjoy_knob_panel.position = joy_origin - Vector2(28.0, 28.0)
\tif player:
\t\tplayer.set_move_input(Vector2.ZERO)


func _build_hud_layout() -> void:
\tvar root := Control.new()
\troot.set_anchors_preset(Control.PRESET_FULL_RECT)
\troot.mouse_filter = Control.MOUSE_FILTER_IGNORE
\tadd_child(root)

\t# Top-Left: Heroine Stats Panel
\tvar stats_panel := PanelContainer.new()
\tstats_panel.position = Vector2(20.0, 18.0)
\tstats_panel.custom_minimum_size = Vector2(290.0, 118.0)
\t_style_panel(stats_panel, Color(0.06, 0.08, 0.13, 0.82), Color(0.85, 0.65, 0.32, 0.45))
\troot.add_child(stats_panel)

\tvar s_vbox := VBoxContainer.new()
\ts_vbox.add_theme_constant_override("separation", 5)
\tstats_panel.add_child(s_vbox)

\tvar top_row := HBoxContainer.new()
\ts_vbox.add_child(top_row)
\tlvl_label = Label.new()
\tlvl_label.size_flags_horizontal = Control.SIZE_EXPAND_FILL
\tlvl_label.add_theme_font_size_override("font_size", 15)
\ttop_row.add_child(lvl_label)
\tgold_label = Label.new()
\tgold_label.add_theme_color_override("font_color", Color(0.98, 0.80, 0.32))
\ttop_row.add_child(gold_label)

\thp_bar = _make_bar(Color(0.84, 0.22, 0.26))
\ts_vbox.add_child(hp_bar)
\tstamina_bar = _make_bar(Color(0.24, 0.78, 0.44))
\tstamina_bar.custom_minimum_size.y = 10.0
\ts_vbox.add_child(stamina_bar)
\tmana_bar = _make_bar(Color(0.22, 0.56, 0.94))
\tmana_bar.custom_minimum_size.y = 10.0
\ts_vbox.add_child(mana_bar)
\txp_bar = _make_bar(Color(0.88, 0.66, 0.24))
\txp_bar.custom_minimum_size.y = 6.0
\ts_vbox.add_child(xp_bar)

\t# Top-Right: Quest Tracker & Quick Menu Buttons
\tvar right_box := VBoxContainer.new()
\tright_box.set_anchors_preset(Control.PRESET_TOP_RIGHT)
\tright_box.position = Vector2(-335.0, 18.0)
\tright_box.custom_minimum_size = Vector2(315.0, 120.0)
\tright_box.add_theme_constant_override("separation", 8)
\troot.add_child(right_box)

\tvar menu_row := HBoxContainer.new()
\tmenu_row.alignment = BoxContainer.ALIGNMENT_END
\tmenu_row.add_theme_constant_override("separation", 6)
\tright_box.add_child(menu_row)

\tvar bag_btn := _make_action_btn("الحقيبة", Vector2(78.0, 36.0), Color(0.16, 0.21, 0.30, 0.9))
\tbag_btn.pressed.connect(func() -> void: inv_overlay.visible = not inv_overlay.visible)
\tmenu_row.add_child(bag_btn)

\tlang_btn = _make_action_btn("AR/EN", Vector2(72.0, 36.0), Color(0.16, 0.21, 0.30, 0.9))
\tlang_btn.pressed.connect(_toggle_language)
\tmenu_row.add_child(lang_btn)

\tqual_btn = _make_action_btn("FPS", Vector2(68.0, 36.0), Color(0.16, 0.21, 0.30, 0.9))
\tqual_btn.pressed.connect(_cycle_quality)
\tmenu_row.add_child(qual_btn)

\tvar save_btn := _make_action_btn("حفظ", Vector2(68.0, 36.0), Color(0.18, 0.34, 0.25, 0.9))
\tsave_btn.pressed.connect(func() -> void: GameState.save_game())
\tmenu_row.add_child(save_btn)

\tvar q_panel := PanelContainer.new()
\t_style_panel(q_panel, Color(0.06, 0.08, 0.13, 0.78), Color(0.35, 0.45, 0.65, 0.35))
\tright_box.add_child(q_panel)
\tquest_label = Label.new()
\tquest_label.autowrap_mode = TextServer.AUTOWRAP_WORD_SMART
\tquest_label.add_theme_font_size_override("font_size", 13)
\tq_panel.add_child(quest_label)

\t# Center Toast Notification
\ttoast_label = Label.new()
\ttoast_label.set_anchors_preset(Control.PRESET_CENTER_TOP)
\ttoast_label.position = Vector2(-220.0, 96.0)
\ttoast_label.custom_minimum_size = Vector2(440.0, 36.0)
\ttoast_label.horizontal_alignment = HORIZONTAL_ALIGNMENT_CENTER
\ttoast_label.add_theme_font_size_override("font_size", 17)
\ttoast_label.add_theme_color_override("font_color", Color(1.0, 0.86, 0.42))
\ttoast_label.visible = false
\troot.add_child(toast_label)

\t# Bottom-Left: Virtual Analog Joystick Visuals
\tjoy_base_panel = Panel.new()
\tjoy_base_panel.set_anchors_preset(Control.PRESET_BOTTOM_LEFT)
\tjoy_base_panel.position = Vector2(63.0, -227.0)
\tjoy_base_panel.custom_minimum_size = Vector2(164.0, 164.0)
\tjoy_base_panel.mouse_filter = Control.MOUSE_FILTER_IGNORE
\t_style_circle(joy_base_panel, Color(0.08, 0.11, 0.17, 0.48), Color(0.85, 0.88, 0.95, 0.30), 82)
\troot.add_child(joy_base_panel)

\tjoy_knob_panel = Panel.new()
\tjoy_knob_panel.set_anchors_preset(Control.PRESET_BOTTOM_LEFT)
\tjoy_knob_panel.position = Vector2(117.0, -173.0)
\tjoy_knob_panel.custom_minimum_size = Vector2(56.0, 56.0)
\tjoy_knob_panel.mouse_filter = Control.MOUSE_FILTER_IGNORE
\t_style_circle(joy_knob_panel, Color(0.92, 0.72, 0.34, 0.82), Color(1.0, 1.0, 1.0, 0.55), 28)
\troot.add_child(joy_knob_panel)

\t# Bottom-Right: Thumb-Arc Action Buttons
\tvar act_anchor := Control.new()
\tact_anchor.set_anchors_preset(Control.PRESET_BOTTOM_RIGHT)
\tact_anchor.position = Vector2(-285.0, -260.0)
\tact_anchor.custom_minimum_size = Vector2(270.0, 245.0)
\tact_anchor.mouse_filter = Control.MOUSE_FILTER_IGNORE
\troot.add_child(act_anchor)

\tvar atk_btn := _make_round_btn("هجوم", Vector2(150.0, 125.0), 96.0, Color(0.76, 0.22, 0.24, 0.88))
\tatk_btn.pressed.connect(func() -> void:
\t\tif player: player.trigger_attack()
\t)
\tact_anchor.add_child(atk_btn)

\tvar dodge_btn := _make_round_btn("تفادي", Vector2(54.0, 152.0), 72.0, Color(0.18, 0.52, 0.36, 0.88))
\tdodge_btn.pressed.connect(func() -> void:
\t\tif player: player.trigger_dodge()
\t)
\tact_anchor.add_child(dodge_btn)

\tvar skill_btn := _make_round_btn("سحر", Vector2(78.0, 56.0), 74.0, Color(0.20, 0.44, 0.78, 0.88))
\tskill_btn.pressed.connect(func() -> void:
\t\tif player: player.trigger_skill()
\t)
\tact_anchor.add_child(skill_btn)

\tvar heal_btn := _make_round_btn("جرعة", Vector2(174.0, 32.0), 66.0, Color(0.62, 0.18, 0.42, 0.88))
\theal_btn.pressed.connect(func() -> void: GameState.use_item("crimson_potion"))
\tact_anchor.add_child(heal_btn)

\tinteract_btn = _make_round_btn("تفاعل", Vector2(-38.0, 94.0), 74.0, Color(0.84, 0.60, 0.18, 0.92))
\tinteract_btn.visible = false
\tinteract_btn.pressed.connect(func() -> void:
\t\tif player: player.trigger_interact()
\t)
\tact_anchor.add_child(interact_btn)

\t# Inventory Modal
\tinv_overlay = PanelContainer.new()
\tinv_overlay.set_anchors_preset(Control.PRESET_CENTER)
\tinv_overlay.position = Vector2(-230.0, -180.0)
\tinv_overlay.custom_minimum_size = Vector2(460.0, 360.0)
\tinv_overlay.visible = false
\t_style_panel(inv_overlay, Color(0.06, 0.08, 0.13, 0.95), Color(0.85, 0.65, 0.32, 0.6))
\troot.add_child(inv_overlay)

\tvar iv_box := VBoxContainer.new()
\tiv_box.add_theme_constant_override("separation", 10)
\tinv_overlay.add_child(iv_box)
\tvar iv_head := HBoxContainer.new()
\tiv_box.add_child(iv_head)
\tvar iv_title := Label.new()
\tiv_title.text = GameState.tr_text("الحقيبة والعتاد", "Inventory & Gear")
\tiv_title.size_flags_horizontal = Control.SIZE_EXPAND_FILL
\tiv_title.add_theme_font_size_override("font_size", 18)
\tiv_head.add_child(iv_title)
\tvar iv_close := _make_action_btn("X", Vector2(38.0, 34.0), Color(0.45, 0.16, 0.18, 0.9))
\tiv_close.pressed.connect(func() -> void: inv_overlay.visible = false)
\tiv_head.add_child(iv_close)
\tinv_list = VBoxContainer.new()
\tinv_list.add_theme_constant_override("separation", 8)
\tiv_box.add_child(inv_list)

\t# NPC Dialogue Modal
\tdlg_overlay = PanelContainer.new()
\tdlg_overlay.set_anchors_preset(Control.PRESET_CENTER_BOTTOM)
\tdlg_overlay.position = Vector2(-310.0, -210.0)
\tdlg_overlay.custom_minimum_size = Vector2(620.0, 165.0)
\tdlg_overlay.visible = false
\t_style_panel(dlg_overlay, Color(0.05, 0.07, 0.12, 0.95), Color(0.85, 0.65, 0.32, 0.7))
\troot.add_child(dlg_overlay)

\tvar d_box := VBoxContainer.new()
\td_box.add_theme_constant_override("separation", 8)
\tdlg_overlay.add_child(d_box)
\tdlg_title = Label.new()
\tdlg_title.add_theme_color_override("font_color", Color(0.95, 0.78, 0.34))
\tdlg_title.add_theme_font_size_override("font_size", 17)
\td_box.add_child(dlg_title)
\tdlg_body = Label.new()
\tdlg_body.autowrap_mode = TextServer.AUTOWRAP_WORD_SMART
\tdlg_body.size_flags_vertical = Control.SIZE_EXPAND_FILL
\td_box.add_child(dlg_body)
\tvar next_btn := _make_action_btn("التالي / Next", Vector2(140.0, 36.0), Color(0.75, 0.52, 0.18, 0.95))
\tnext_btn.pressed.connect(_advance_dialogue)
\td_box.add_child(next_btn)


func _refresh_stats() -> void:
\tif not hp_bar:
\t\treturn
\thp_bar.max_value = GameState.max_hp; hp_bar.value = GameState.hp
\tstamina_bar.max_value = GameState.max_stamina; stamina_bar.value = GameState.stamina
\tmana_bar.max_value = GameState.max_mana; mana_bar.value = GameState.mana
\txp_bar.max_value = GameState.xp_to_next; xp_bar.value = GameState.xp
\tlvl_label.text = "%s · Lv.%d" % [GameState.heroine_profile["name"], GameState.level]
\tgold_label.text = "%d G" % GameState.gold


func _refresh_quests() -> void:
\tif not quest_label:
\t\treturn
\tvar lines: PackedStringArray = []
\tfor qid in GameState.quests.keys():
\t\tvar q: Dictionary = GameState.quests[qid]
\t\tvar mark := "[✓]" if bool(q["completed"]) else "[%d/%d]" % [int(q["progress"]), int(q["target"])]
\t\tvar title := str(q["title_ar"] if GameState.language == "ar" else q["title_en"])
\t\tlines.append("%s %s" % [mark, title])
\tquest_label.text = "\\n".join(lines)


func _refresh_inventory() -> void:
\tif not inv_list:
\t\treturn
\tfor c in inv_list.get_children():
\t\tc.queue_free()
\tfor item in GameState.inventory:
\t\tvar row := HBoxContainer.new()
\t\tvar lbl := Label.new()
\t\tvar item_name := str(item["name_ar"] if GameState.language == "ar" else item["name_en"])
\t\tlbl.text = "%s  ×%d" % [item_name, int(item["count"])]
\t\tlbl.size_flags_horizontal = Control.SIZE_EXPAND_FILL
\t\trow.add_child(lbl)
\t\tif item.get("type", "") == "consumable" and int(item.get("count", 0)) > 0:
\t\t\tvar use_b := _make_action_btn(GameState.tr_text("استخدام", "Use"), Vector2(88.0, 32.0), Color(0.22, 0.45, 0.30, 0.9))
\t\t\tvar item_id := str(item["id"])
\t\t\tuse_b.pressed.connect(func() -> void: GameState.use_item(item_id))
\t\t\trow.add_child(use_b)
\t\tinv_list.add_child(row)


func _show_toast(msg: String) -> void:
\tif not toast_label:
\t\treturn
\ttoast_label.text = msg
\ttoast_label.visible = true
\tawait get_tree().create_timer(2.6).timeout
\tif is_instance_valid(toast_label):
\t\ttoast_label.visible = false


func _open_dialogue(npc_name: String, lines: Array) -> void:
\tdlg_lines = lines
\tdlg_idx = 0
\tdlg_title.text = npc_name
\tdlg_body.text = str(dlg_lines[0]) if dlg_lines.size() > 0 else ""
\tdlg_overlay.visible = true


func _advance_dialogue() -> void:
\tdlg_idx += 1
\tif dlg_idx >= dlg_lines.size():
\t\tdlg_overlay.visible = false
\telse:
\t\tdlg_body.text = str(dlg_lines[dlg_idx])


func _toggle_language() -> void:
\tGameState.language = "en" if GameState.language == "ar" else "ar"
\t_refresh_stats()
\t_refresh_quests()
\t_refresh_inventory()


func _cycle_quality() -> void:
\tvar vp := get_viewport()
\tif GameState.quality_preset == "mobile_high":
\t\tGameState.quality_preset = "battery_saver"
\t\tvp.scaling_3d_scale = 0.72
\t\tqual_btn.text = "Low"
\telif GameState.quality_preset == "battery_saver":
\t\tGameState.quality_preset = "mobile_balanced"
\t\tvp.scaling_3d_scale = 0.88
\t\tqual_btn.text = "Med"
\telse:
\t\tGameState.quality_preset = "mobile_high"
\t\tvp.scaling_3d_scale = 1.0
\t\tqual_btn.text = "High"


func _make_bar(col: Color) -> ProgressBar:
\tvar bar := ProgressBar.new()
\tbar.show_percentage = false
\tbar.custom_minimum_size = Vector2(250.0, 14.0)
\tvar bg := StyleBoxFlat.new(); bg.bg_color = Color(0.12, 0.14, 0.20, 0.9); bg.set_corner_radius_all(4)
\tvar fg := StyleBoxFlat.new(); fg.bg_color = col; fg.set_corner_radius_all(4)
\tbar.add_theme_stylebox_override("background", bg)
\tbar.add_theme_stylebox_override("fill", fg)
\treturn bar


func _make_action_btn(txt: String, sz: Vector2, col: Color) -> Button:
\tvar b := Button.new()
\tb.text = txt
\tb.custom_minimum_size = sz
\tvar sb := StyleBoxFlat.new(); sb.bg_color = col; sb.set_corner_radius_all(8)
\tb.add_theme_stylebox_override("normal", sb)
\treturn b


func _make_round_btn(txt: String, pos: Vector2, diameter: float, col: Color) -> Button:
\tvar b := Button.new()
\tb.text = txt
\tb.position = pos
\tb.custom_minimum_size = Vector2(diameter, diameter)
\tvar sb := StyleBoxFlat.new()
\tsb.bg_color = col
\tsb.border_color = Color(1.0, 1.0, 1.0, 0.35)
\tsb.set_border_width_all(2)
\tsb.set_corner_radius_all(int(diameter * 0.5))
\tb.add_theme_stylebox_override("normal", sb)
\treturn b


func _style_panel(p: PanelContainer, bg_col: Color, border_col: Color) -> void:
\tvar sb := StyleBoxFlat.new()
\tsb.bg_color = bg_col
\tsb.border_color = border_col
\tsb.set_border_width_all(1)
\tsb.set_corner_radius_all(10)
\tsb.set_content_margin_all(10)
\tp.add_theme_stylebox_override("panel", sb)


func _style_circle(p: Panel, bg_col: Color, border_col: Color, radius: int) -> void:
\tvar sb := StyleBoxFlat.new()
\tsb.bg_color = bg_col
\tsb.border_color = border_col
\tsb.set_border_width_all(2)
\tsb.set_corner_radius_all(radius)
\tp.add_theme_stylebox_override("panel", sb)
`;

  const mainTscn = `[gd_scene load_steps=9 format=3]

[ext_resource type="Script" path="res://scripts/world/WorldBuilder.gd" id="1_world"]
[ext_resource type="PackedScene" path="res://scenes/player/HeroinePlayer.tscn" id="2_player"]
[ext_resource type="PackedScene" path="res://scenes/enemies/ShadowGolem.tscn" id="3_enemy"]
[ext_resource type="PackedScene" path="res://scenes/npc/ElderLyra.tscn" id="4_npc"]
[ext_resource type="PackedScene" path="res://scenes/ui/MobileHUD.tscn" id="5_hud"]

[sub_resource type="ProceduralSkyMaterial" id="ProceduralSkyMaterial_sky"]
sky_top_color = Color(0.18, 0.31, 0.52, 1)
sky_horizon_color = Color(0.68, 0.56, 0.48, 1)
ground_bottom_color = Color(0.12, 0.14, 0.12, 1)
ground_horizon_color = Color(0.54, 0.45, 0.38, 1)
sun_angle_max = 28.0

[sub_resource type="Sky" id="Sky_main"]
sky_material = SubResource("ProceduralSkyMaterial_sky")

[sub_resource type="Environment" id="Environment_main"]
background_mode = 2
sky = SubResource("Sky_main")
ambient_light_source = 3
ambient_light_energy = 0.65
tonemap_mode = 3
fog_enabled = true
fog_mode = 1
fog_light_color = Color(0.56, 0.52, 0.48, 1)
fog_density = 0.0085
glow_enabled = true
glow_intensity = 0.45

[node name="Main" type="Node3D"]

[node name="WorldEnvironment" type="WorldEnvironment" parent="."]
environment = SubResource("Environment_main")

[node name="SunLight" type="DirectionalLight3D" parent="."]
transform = Transform3D(0.848048, -0.34202, 0.40468, 0, 0.763796, 0.645458, -0.529919, -0.54738, 0.647736, 0, 18, 0)
light_color = Color(1, 0.92, 0.8, 1)
light_energy = 1.45
shadow_enabled = true
directional_shadow_max_distance = 55.0

[node name="WorldBuilder" type="Node3D" parent="."]
script = ExtResource("1_world")
enemy_scene = ExtResource("3_enemy")
npc_scene = ExtResource("4_npc")

[node name="HeroinePlayer" parent="." instance=ExtResource("2_player")]
transform = Transform3D(1, 0, 0, 0, 1, 0, 0, 0, 1, 0, 0.4, 3.2)

[node name="MobileHUD" parent="." instance=ExtResource("5_hud")]
player_path = NodePath("../HeroinePlayer")
`;

  const heroinePlayerTscn = `[gd_scene load_steps=4 format=3]

[ext_resource type="Script" path="res://scripts/player/PlayerController.gd" id="1_ctrl"]

[sub_resource type="CapsuleShape3D" id="CapsuleShape3D_body"]
radius = 0.34
height = 1.72

[sub_resource type="SphereShape3D" id="SphereShape3D_atk"]
radius = 1.55

[node name="HeroinePlayer" type="CharacterBody3D"]
script = ExtResource("1_ctrl")

[node name="CollisionShape3D" type="CollisionShape3D" parent="."]
transform = Transform3D(1, 0, 0, 0, 1, 0, 0, 0, 1, 0, 0.86, 0)
shape = SubResource("CapsuleShape3D_body")

[node name="ModelRoot" type="Node3D" parent="."]

[node name="AttackArea" type="Area3D" parent="ModelRoot"]
transform = Transform3D(1, 0, 0, 0, 1, 0, 0, 0, 1, 0, 1.0, -1.15)
monitorable = false

[node name="CollisionShape3D" type="CollisionShape3D" parent="ModelRoot/AttackArea"]
shape = SubResource("SphereShape3D_atk")

[node name="CameraPivot" type="Node3D" parent="."]
transform = Transform3D(1, 0, 0, 0, 1, 0, 0, 0, 1, 0, 1.45, 0)

[node name="SpringArm3D" type="SpringArm3D" parent="CameraPivot"]
spring_length = 4.2
margin = 0.25

[node name="Camera3D" type="Camera3D" parent="CameraPivot/SpringArm3D"]
current = true
fov = 62.0
`;

  const shadowGolemTscn = `[gd_scene load_steps=3 format=3]

[ext_resource type="Script" path="res://scripts/enemies/EnemyAI.gd" id="1_ai"]

[sub_resource type="CapsuleShape3D" id="CapsuleShape3D_en"]
radius = 0.48
height = 2.1

[node name="ShadowGolem" type="CharacterBody3D"]
script = ExtResource("1_ai")

[node name="CollisionShape3D" type="CollisionShape3D" parent="."]
transform = Transform3D(1, 0, 0, 0, 1, 0, 0, 0, 1, 0, 1.05, 0)
shape = SubResource("CapsuleShape3D_en")
`;

  const elderLyraTscn = `[gd_scene load_steps=2 format=3]

[ext_resource type="Script" path="res://scripts/npc/QuestNPC.gd" id="1_npc"]

[node name="ElderLyra" type="Node3D"]
script = ExtResource("1_npc")
`;

  const mobileHudTscn = `[gd_scene load_steps=2 format=3]

[ext_resource type="Script" path="res://scripts/ui/MobileHUD.gd" id="1_hud"]

[node name="MobileHUD" type="CanvasLayer"]
script = ExtResource("1_hud")
`;

  const readmeAr = `# ${cfg.projectName} — دليل الاستيراد والتشغيل في Godot 4.7.2 للأندرويد

هذا المشروع مهيأ بالكامل للعمل مباشرة داخل **Godot Engine v4.7.2 (إصدار الأندرويد أو الحاسوب)** بدون أي اعتماد على متصفح ويب أو خادم خارجي.

## خطوات فتح المشروع على هاتفك الأندرويد (حسب واجهة Godot الظاهرة لديك)
1. قم بفك ضغط ملف \`.zip\` في مجلد واضح داخل ذاكرة الهاتف مثل: \`Download/AshenValenceRPG\`.
2. افتح تطبيق **Godot 4.7.2** على الأندرويد.
3. اضغط على زر **Importer un projet existant** (استيراد مشروع موجود) أو **Scanner** (مسح المجلدات).
4. اختر الملف \`project.godot\` داخل المجلد الذي قمت بفك ضغطه، ثم اضغط **Importer et éditer** (استيراد وتعديل).
5. لتجربة اللعبة فوراً على الأندرويد، اضغط زر التشغيل (▶) في أعلى يمين المحرر!

## ميزات المشروع المضمنة
- **شخصية بطلة ثلاثية الأبعاد واقعية (RealisticFemaleBuilder.gd)**: نحت تشريحي متكامل بهيكل مفاصل كامل، خامات PBR مع Subsurface Scattering للجلد، عيون بقزحية مرسومة إجرائياً، شعر متدفق، درع جلدي ومعدني، وسيف فولاذي.
- **تحكم لمس أندرويد متعدد الأصابع (Multi-Touch)**: عصا تحكم تناظرية يسار الشاشة + تدوير كاميرا سلس بالسحب يمين الشاشة + أزرار الهجوم الثلاثي والتفادي والسحر والجرعات.
- **عالم RPG مفتوح ومهام وحفظ محلي**: ساحة المعبد، نار المخيم، مسلّة المانا التفاعلية، أعداء حراس الظلال، حوار الحكيمة ليرا، ونظام حفظ تلقائي على الجهاز (\`user://ashen_valence_save.json\`).
- **دعم استبدال الشخصية بملف GLB خارجي**: إذا أردت لاحقاً استيراد شخصية من Blender أو ReadyPlayerMe، ضع الملف في \`res://assets/models/heroine.glb\` وسيتم تحميله تلقائياً!
`;

  return [
    {
      path: 'scripts/ui/MobileHUD.gd',
      category: 'script',
      language: 'gdscript',
      summaryAr: 'واجهة اللمس الكاملة للأندرويد (عصا تحكم + كاميرا لمس + أزرار قتال + الحقيبة + الحوار)',
      content: mobileHudGd,
    },
    {
      path: 'scenes/Main.tscn',
      category: 'scene',
      language: 'ini',
      summaryAr: 'المشهد الرئيسي للعالم ثلاثي الأبعاد مع الإضاءة والضباب والسماء الإجرائية',
      content: mainTscn,
    },
    {
      path: 'scenes/player/HeroinePlayer.tscn',
      category: 'scene',
      language: 'ini',
      summaryAr: 'مشهد البطلة القابلة للعب مع كاميرا المنظور الثالث ومنطقة ضرب السيف',
      content: heroinePlayerTscn,
    },
    {
      path: 'scenes/enemies/ShadowGolem.tscn',
      category: 'scene',
      language: 'ini',
      summaryAr: 'مشهد العدو (حارس الظلال) مع التصادم والذكاء الاصطناعي',
      content: shadowGolemTscn,
    },
    {
      path: 'scenes/npc/ElderLyra.tscn',
      category: 'scene',
      language: 'ini',
      summaryAr: 'مشهد شخصية الحكيمة ليرا مانحة المهام',
      content: elderLyraTscn,
    },
    {
      path: 'scenes/ui/MobileHUD.tscn',
      category: 'scene',
      language: 'ini',
      summaryAr: 'مشهد طبقة واجهة المستخدم للأندرويد',
      content: mobileHudTscn,
    },
    {
      path: 'README_ANDROID_AR.md',
      category: 'docs',
      language: 'markdown',
      summaryAr: 'دليل استيراد المشروع وتشغيله وتصدير APK على Godot 4.7.2 للأندرويد',
      content: readmeAr,
    },
  ];
}
