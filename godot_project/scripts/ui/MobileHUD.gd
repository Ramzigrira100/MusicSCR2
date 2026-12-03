extends CanvasLayer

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
	layer = 10
	if not player_path.is_empty():
		player = get_node_or_null(player_path) as PlayerController
	if not player:
		player = get_tree().get_first_node_in_group("player") as PlayerController

	_build_hud_layout()
	GameState.stats_changed.connect(_refresh_stats)
	GameState.quest_updated.connect(func(_id: String) -> void: _refresh_quests())
	GameState.inventory_changed.connect(_refresh_inventory)
	GameState.toast_message.connect(_show_toast)
	GameState.dialogue_requested.connect(_open_dialogue)

	_refresh_stats()
	_refresh_quests()
	_refresh_inventory()


func _process(_delta: float) -> void:
	if player and interact_btn:
		interact_btn.visible = player.nearby_interactable != null
		interact_btn.text = GameState.tr_text("تفاعل", "Interact")


func _unhandled_input(event: InputEvent) -> void:
	var vp_size := get_viewport().get_visible_rect().size
	joy_origin = Vector2(145.0, vp_size.y - 145.0)

	if event is InputEventScreenTouch:
		var ev := event as InputEventScreenTouch
		if ev.pressed:
			if ev.position.x < vp_size.x * 0.38 and joy_touch_id == -1:
				joy_touch_id = ev.index
				_update_joystick(ev.position)
			elif ev.position.x >= vp_size.x * 0.38 and cam_touch_id == -1:
				cam_touch_id = ev.index
		else:
			if ev.index == joy_touch_id:
				joy_touch_id = -1
				_reset_joystick()
			elif ev.index == cam_touch_id:
				cam_touch_id = -1

	elif event is InputEventScreenDrag:
		var drag := event as InputEventScreenDrag
		if drag.index == joy_touch_id:
			_update_joystick(drag.position)
		elif drag.index == cam_touch_id and player:
			player.rotate_camera(drag.relative)


func _update_joystick(pos: Vector2) -> void:
	var diff := pos - joy_origin
	var clamped := diff.limit_length(joy_radius)
	joy_knob_pos = joy_origin + clamped
	if joy_knob_panel:
		joy_knob_panel.position = joy_knob_pos - Vector2(28.0, 28.0)
	if player:
		var vec := clamped / joy_radius
		player.set_move_input(Vector2(vec.x, vec.y))


func _reset_joystick() -> void:
	var vp_size := get_viewport().get_visible_rect().size
	joy_origin = Vector2(145.0, vp_size.y - 145.0)
	if joy_knob_panel:
		joy_knob_panel.position = joy_origin - Vector2(28.0, 28.0)
	if player:
		player.set_move_input(Vector2.ZERO)


func _build_hud_layout() -> void:
	var root := Control.new()
	root.set_anchors_preset(Control.PRESET_FULL_RECT)
	root.mouse_filter = Control.MOUSE_FILTER_IGNORE
	add_child(root)

	# Top-Left: Heroine Stats Panel
	var stats_panel := PanelContainer.new()
	stats_panel.position = Vector2(20.0, 18.0)
	stats_panel.custom_minimum_size = Vector2(290.0, 118.0)
	_style_panel(stats_panel, Color(0.06, 0.08, 0.13, 0.82), Color(0.85, 0.65, 0.32, 0.45))
	root.add_child(stats_panel)

	var s_vbox := VBoxContainer.new()
	s_vbox.add_theme_constant_override("separation", 5)
	stats_panel.add_child(s_vbox)

	var top_row := HBoxContainer.new()
	s_vbox.add_child(top_row)
	lvl_label = Label.new()
	lvl_label.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	lvl_label.add_theme_font_size_override("font_size", 15)
	top_row.add_child(lvl_label)
	gold_label = Label.new()
	gold_label.add_theme_color_override("font_color", Color(0.98, 0.80, 0.32))
	top_row.add_child(gold_label)

	hp_bar = _make_bar(Color(0.84, 0.22, 0.26))
	s_vbox.add_child(hp_bar)
	stamina_bar = _make_bar(Color(0.24, 0.78, 0.44))
	stamina_bar.custom_minimum_size.y = 10.0
	s_vbox.add_child(stamina_bar)
	mana_bar = _make_bar(Color(0.22, 0.56, 0.94))
	mana_bar.custom_minimum_size.y = 10.0
	s_vbox.add_child(mana_bar)
	xp_bar = _make_bar(Color(0.88, 0.66, 0.24))
	xp_bar.custom_minimum_size.y = 6.0
	s_vbox.add_child(xp_bar)

	# Top-Right: Quest Tracker & Quick Menu Buttons
	var right_box := VBoxContainer.new()
	right_box.set_anchors_preset(Control.PRESET_TOP_RIGHT)
	right_box.position = Vector2(-335.0, 18.0)
	right_box.custom_minimum_size = Vector2(315.0, 120.0)
	right_box.add_theme_constant_override("separation", 8)
	root.add_child(right_box)

	var menu_row := HBoxContainer.new()
	menu_row.alignment = BoxContainer.ALIGNMENT_END
	menu_row.add_theme_constant_override("separation", 6)
	right_box.add_child(menu_row)

	var bag_btn := _make_action_btn("الحقيبة", Vector2(78.0, 36.0), Color(0.16, 0.21, 0.30, 0.9))
	bag_btn.pressed.connect(func() -> void: inv_overlay.visible = not inv_overlay.visible)
	menu_row.add_child(bag_btn)

	lang_btn = _make_action_btn("AR/EN", Vector2(72.0, 36.0), Color(0.16, 0.21, 0.30, 0.9))
	lang_btn.pressed.connect(_toggle_language)
	menu_row.add_child(lang_btn)

	qual_btn = _make_action_btn("FPS", Vector2(68.0, 36.0), Color(0.16, 0.21, 0.30, 0.9))
	qual_btn.pressed.connect(_cycle_quality)
	menu_row.add_child(qual_btn)

	var save_btn := _make_action_btn("حفظ", Vector2(68.0, 36.0), Color(0.18, 0.34, 0.25, 0.9))
	save_btn.pressed.connect(func() -> void: GameState.save_game())
	menu_row.add_child(save_btn)

	var q_panel := PanelContainer.new()
	_style_panel(q_panel, Color(0.06, 0.08, 0.13, 0.78), Color(0.35, 0.45, 0.65, 0.35))
	right_box.add_child(q_panel)
	quest_label = Label.new()
	quest_label.autowrap_mode = TextServer.AUTOWRAP_WORD_SMART
	quest_label.add_theme_font_size_override("font_size", 13)
	q_panel.add_child(quest_label)

	# Center Toast Notification
	toast_label = Label.new()
	toast_label.set_anchors_preset(Control.PRESET_CENTER_TOP)
	toast_label.position = Vector2(-220.0, 96.0)
	toast_label.custom_minimum_size = Vector2(440.0, 36.0)
	toast_label.horizontal_alignment = HORIZONTAL_ALIGNMENT_CENTER
	toast_label.add_theme_font_size_override("font_size", 17)
	toast_label.add_theme_color_override("font_color", Color(1.0, 0.86, 0.42))
	toast_label.visible = false
	root.add_child(toast_label)

	# Bottom-Left: Virtual Analog Joystick Visuals
	joy_base_panel = Panel.new()
	joy_base_panel.set_anchors_preset(Control.PRESET_BOTTOM_LEFT)
	joy_base_panel.position = Vector2(63.0, -227.0)
	joy_base_panel.custom_minimum_size = Vector2(164.0, 164.0)
	joy_base_panel.mouse_filter = Control.MOUSE_FILTER_IGNORE
	_style_circle(joy_base_panel, Color(0.08, 0.11, 0.17, 0.48), Color(0.85, 0.88, 0.95, 0.30), 82)
	root.add_child(joy_base_panel)

	joy_knob_panel = Panel.new()
	joy_knob_panel.set_anchors_preset(Control.PRESET_BOTTOM_LEFT)
	joy_knob_panel.position = Vector2(117.0, -173.0)
	joy_knob_panel.custom_minimum_size = Vector2(56.0, 56.0)
	joy_knob_panel.mouse_filter = Control.MOUSE_FILTER_IGNORE
	_style_circle(joy_knob_panel, Color(0.92, 0.72, 0.34, 0.82), Color(1.0, 1.0, 1.0, 0.55), 28)
	root.add_child(joy_knob_panel)

	# Bottom-Right: Thumb-Arc Action Buttons
	var act_anchor := Control.new()
	act_anchor.set_anchors_preset(Control.PRESET_BOTTOM_RIGHT)
	act_anchor.position = Vector2(-285.0, -260.0)
	act_anchor.custom_minimum_size = Vector2(270.0, 245.0)
	act_anchor.mouse_filter = Control.MOUSE_FILTER_IGNORE
	root.add_child(act_anchor)

	var atk_btn := _make_round_btn("هجوم", Vector2(150.0, 125.0), 96.0, Color(0.76, 0.22, 0.24, 0.88))
	atk_btn.pressed.connect(func() -> void:
		if player: player.trigger_attack()
	)
	act_anchor.add_child(atk_btn)

	var dodge_btn := _make_round_btn("تفادي", Vector2(54.0, 152.0), 72.0, Color(0.18, 0.52, 0.36, 0.88))
	dodge_btn.pressed.connect(func() -> void:
		if player: player.trigger_dodge()
	)
	act_anchor.add_child(dodge_btn)

	var skill_btn := _make_round_btn("سحر", Vector2(78.0, 56.0), 74.0, Color(0.20, 0.44, 0.78, 0.88))
	skill_btn.pressed.connect(func() -> void:
		if player: player.trigger_skill()
	)
	act_anchor.add_child(skill_btn)

	var heal_btn := _make_round_btn("جرعة", Vector2(174.0, 32.0), 66.0, Color(0.62, 0.18, 0.42, 0.88))
	heal_btn.pressed.connect(func() -> void: GameState.use_item("crimson_potion"))
	act_anchor.add_child(heal_btn)

	interact_btn = _make_round_btn("تفاعل", Vector2(-38.0, 94.0), 74.0, Color(0.84, 0.60, 0.18, 0.92))
	interact_btn.visible = false
	interact_btn.pressed.connect(func() -> void:
		if player: player.trigger_interact()
	)
	act_anchor.add_child(interact_btn)

	# Inventory Modal
	inv_overlay = PanelContainer.new()
	inv_overlay.set_anchors_preset(Control.PRESET_CENTER)
	inv_overlay.position = Vector2(-230.0, -180.0)
	inv_overlay.custom_minimum_size = Vector2(460.0, 360.0)
	inv_overlay.visible = false
	_style_panel(inv_overlay, Color(0.06, 0.08, 0.13, 0.95), Color(0.85, 0.65, 0.32, 0.6))
	root.add_child(inv_overlay)

	var iv_box := VBoxContainer.new()
	iv_box.add_theme_constant_override("separation", 10)
	inv_overlay.add_child(iv_box)
	var iv_head := HBoxContainer.new()
	iv_box.add_child(iv_head)
	var iv_title := Label.new()
	iv_title.text = GameState.tr_text("الحقيبة والعتاد", "Inventory & Gear")
	iv_title.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	iv_title.add_theme_font_size_override("font_size", 18)
	iv_head.add_child(iv_title)
	var iv_close := _make_action_btn("X", Vector2(38.0, 34.0), Color(0.45, 0.16, 0.18, 0.9))
	iv_close.pressed.connect(func() -> void: inv_overlay.visible = false)
	iv_head.add_child(iv_close)
	inv_list = VBoxContainer.new()
	inv_list.add_theme_constant_override("separation", 8)
	iv_box.add_child(inv_list)

	# NPC Dialogue Modal
	dlg_overlay = PanelContainer.new()
	dlg_overlay.set_anchors_preset(Control.PRESET_CENTER_BOTTOM)
	dlg_overlay.position = Vector2(-310.0, -210.0)
	dlg_overlay.custom_minimum_size = Vector2(620.0, 165.0)
	dlg_overlay.visible = false
	_style_panel(dlg_overlay, Color(0.05, 0.07, 0.12, 0.95), Color(0.85, 0.65, 0.32, 0.7))
	root.add_child(dlg_overlay)

	var d_box := VBoxContainer.new()
	d_box.add_theme_constant_override("separation", 8)
	dlg_overlay.add_child(d_box)
	dlg_title = Label.new()
	dlg_title.add_theme_color_override("font_color", Color(0.95, 0.78, 0.34))
	dlg_title.add_theme_font_size_override("font_size", 17)
	d_box.add_child(dlg_title)
	dlg_body = Label.new()
	dlg_body.autowrap_mode = TextServer.AUTOWRAP_WORD_SMART
	dlg_body.size_flags_vertical = Control.SIZE_EXPAND_FILL
	d_box.add_child(dlg_body)
	var next_btn := _make_action_btn("التالي / Next", Vector2(140.0, 36.0), Color(0.75, 0.52, 0.18, 0.95))
	next_btn.pressed.connect(_advance_dialogue)
	d_box.add_child(next_btn)


func _refresh_stats() -> void:
	if not hp_bar:
		return
	hp_bar.max_value = GameState.max_hp; hp_bar.value = GameState.hp
	stamina_bar.max_value = GameState.max_stamina; stamina_bar.value = GameState.stamina
	mana_bar.max_value = GameState.max_mana; mana_bar.value = GameState.mana
	xp_bar.max_value = GameState.xp_to_next; xp_bar.value = GameState.xp
	lvl_label.text = "%s · Lv.%d" % [GameState.heroine_profile["name"], GameState.level]
	gold_label.text = "%d G" % GameState.gold


func _refresh_quests() -> void:
	if not quest_label:
		return
	var lines: PackedStringArray = []
	for qid in GameState.quests.keys():
		var q: Dictionary = GameState.quests[qid]
		var mark := "[✓]" if bool(q["completed"]) else "[%d/%d]" % [int(q["progress"]), int(q["target"])]
		var title := str(q["title_ar"] if GameState.language == "ar" else q["title_en"])
		lines.append("%s %s" % [mark, title])
	quest_label.text = "\n".join(lines)


func _refresh_inventory() -> void:
	if not inv_list:
		return
	for c in inv_list.get_children():
		c.queue_free()
	for item in GameState.inventory:
		var row := HBoxContainer.new()
		var lbl := Label.new()
		var item_name := str(item["name_ar"] if GameState.language == "ar" else item["name_en"])
		lbl.text = "%s  ×%d" % [item_name, int(item["count"])]
		lbl.size_flags_horizontal = Control.SIZE_EXPAND_FILL
		row.add_child(lbl)
		if item.get("type", "") == "consumable" and int(item.get("count", 0)) > 0:
			var use_b := _make_action_btn(GameState.tr_text("استخدام", "Use"), Vector2(88.0, 32.0), Color(0.22, 0.45, 0.30, 0.9))
			var item_id := str(item["id"])
			use_b.pressed.connect(func() -> void: GameState.use_item(item_id))
			row.add_child(use_b)
		inv_list.add_child(row)


func _show_toast(msg: String) -> void:
	if not toast_label:
		return
	toast_label.text = msg
	toast_label.visible = true
	await get_tree().create_timer(2.6).timeout
	if is_instance_valid(toast_label):
		toast_label.visible = false


func _open_dialogue(npc_name: String, lines: Array) -> void:
	dlg_lines = lines
	dlg_idx = 0
	dlg_title.text = npc_name
	dlg_body.text = str(dlg_lines[0]) if dlg_lines.size() > 0 else ""
	dlg_overlay.visible = true


func _advance_dialogue() -> void:
	dlg_idx += 1
	if dlg_idx >= dlg_lines.size():
		dlg_overlay.visible = false
	else:
		dlg_body.text = str(dlg_lines[dlg_idx])


func _toggle_language() -> void:
	GameState.language = "en" if GameState.language == "ar" else "ar"
	_refresh_stats()
	_refresh_quests()
	_refresh_inventory()


func _cycle_quality() -> void:
	var vp := get_viewport()
	if GameState.quality_preset == "mobile_high":
		GameState.quality_preset = "battery_saver"
		vp.scaling_3d_scale = 0.72
		qual_btn.text = "Low"
	elif GameState.quality_preset == "battery_saver":
		GameState.quality_preset = "mobile_balanced"
		vp.scaling_3d_scale = 0.88
		qual_btn.text = "Med"
	else:
		GameState.quality_preset = "mobile_high"
		vp.scaling_3d_scale = 1.0
		qual_btn.text = "High"


func _make_bar(col: Color) -> ProgressBar:
	var bar := ProgressBar.new()
	bar.show_percentage = false
	bar.custom_minimum_size = Vector2(250.0, 14.0)
	var bg := StyleBoxFlat.new(); bg.bg_color = Color(0.12, 0.14, 0.20, 0.9); bg.set_corner_radius_all(4)
	var fg := StyleBoxFlat.new(); fg.bg_color = col; fg.set_corner_radius_all(4)
	bar.add_theme_stylebox_override("background", bg)
	bar.add_theme_stylebox_override("fill", fg)
	return bar


func _make_action_btn(txt: String, sz: Vector2, col: Color) -> Button:
	var b := Button.new()
	b.text = txt
	b.custom_minimum_size = sz
	var sb := StyleBoxFlat.new(); sb.bg_color = col; sb.set_corner_radius_all(8)
	b.add_theme_stylebox_override("normal", sb)
	return b


func _make_round_btn(txt: String, pos: Vector2, diameter: float, col: Color) -> Button:
	var b := Button.new()
	b.text = txt
	b.position = pos
	b.custom_minimum_size = Vector2(diameter, diameter)
	var sb := StyleBoxFlat.new()
	sb.bg_color = col
	sb.border_color = Color(1.0, 1.0, 1.0, 0.35)
	sb.set_border_width_all(2)
	sb.set_corner_radius_all(int(diameter * 0.5))
	b.add_theme_stylebox_override("normal", sb)
	return b


func _style_panel(p: PanelContainer, bg_col: Color, border_col: Color) -> void:
	var sb := StyleBoxFlat.new()
	sb.bg_color = bg_col
	sb.border_color = border_col
	sb.set_border_width_all(1)
	sb.set_corner_radius_all(10)
	sb.set_content_margin_all(10)
	p.add_theme_stylebox_override("panel", sb)


func _style_circle(p: Panel, bg_col: Color, border_col: Color, radius: int) -> void:
	var sb := StyleBoxFlat.new()
	sb.bg_color = bg_col
	sb.border_color = border_col
	sb.set_border_width_all(2)
	sb.set_corner_radius_all(radius)
	p.add_theme_stylebox_override("panel", sb)
