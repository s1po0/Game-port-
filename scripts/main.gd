extends Node2D
## Game Port — simple touch-friendly collector game.
## Works on Android (touch) and PC (mouse + keyboard).
## The whole scene is built in code so it exports cleanly to APK
## without any external textures or assets.

var score: int = 0
var player_pos: Vector2 = Vector2(360, 900)
var coin_pos: Vector2 = Vector2(360, 300)
var target_pos: Vector2 = Vector2.ZERO
var has_target: bool = false
var player_speed: float = 520.0
var player_radius: float = 34.0
var coin_radius: float = 26.0

var score_label: Label
var hint_label: Label
var rng := RandomNumberGenerator.new()


func _ready() -> void:
	rng.randomize()
	_spawn_coin()
	_build_ui()
	set_process(true)


func _build_ui() -> void:
	var layer := CanvasLayer.new()
	add_child(layer)

	score_label = Label.new()
	score_label.text = "Score: 0"
	score_label.position = Vector2(24, 20)
	score_label.add_theme_font_size_override("font_size", 36)
	score_label.add_theme_color_override("font_color", Color(1, 1, 1))
	layer.add_child(score_label)

	hint_label = Label.new()
	hint_label.text = "Tap / Click to move — collect the coins!"
	hint_label.position = Vector2(24, 70)
	hint_label.add_theme_font_size_override("font_size", 20)
	hint_label.add_theme_color_override("font_color", Color(0.75, 0.78, 0.9))
	layer.add_child(hint_label)


func _spawn_coin() -> void:
	var size: Vector2 = get_viewport_rect().size
	if size.x <= 0.0:
		size = Vector2(720, 1280)
	coin_pos = Vector2(
		rng.randf_range(60.0, maxf(60.0, size.x - 60.0)),
		rng.randf_range(140.0, maxf(140.0, size.y - 60.0))
	)


func _input(event: InputEvent) -> void:
	if event is InputEventScreenTouch:
		var touch := event as InputEventScreenTouch
		if touch.pressed:
			target_pos = touch.position
			has_target = true
	elif event is InputEventScreenDrag:
		var drag := event as InputEventScreenDrag
		target_pos = drag.position
		has_target = true
	elif event is InputEventMouseButton:
		var mb := event as InputEventMouseButton
		if mb.pressed and mb.button_index == MOUSE_BUTTON_LEFT:
			target_pos = mb.position
			has_target = true
	elif event is InputEventMouseMotion:
		var mm := event as InputEventMouseMotion
		if Input.is_mouse_button_pressed(MOUSE_BUTTON_LEFT):
			target_pos = mm.position
			has_target = true


func _process(delta: float) -> void:
	# Keyboard movement (PC testing)
	var dir := Vector2.ZERO
	if Input.is_key_pressed(KEY_LEFT) or Input.is_key_pressed(KEY_A):
		dir.x -= 1.0
	if Input.is_key_pressed(KEY_RIGHT) or Input.is_key_pressed(KEY_D):
		dir.x += 1.0
	if Input.is_key_pressed(KEY_UP) or Input.is_key_pressed(KEY_W):
		dir.y -= 1.0
	if Input.is_key_pressed(KEY_DOWN) or Input.is_key_pressed(KEY_S):
		dir.y += 1.0
	if dir != Vector2.ZERO:
		player_pos += dir.normalized() * player_speed * delta
		has_target = false
	elif has_target:
		var to_target: Vector2 = target_pos - player_pos
		if to_target.length() > 8.0:
			player_pos += to_target.normalized() * player_speed * delta
		else:
			has_target = false

	# Keep player on screen
	var size: Vector2 = get_viewport_rect().size
	player_pos.x = clampf(player_pos.x, player_radius, maxf(player_radius, size.x - player_radius))
	player_pos.y = clampf(player_pos.y, player_radius, maxf(player_radius, size.y - player_radius))

	# Collect coin?
	if player_pos.distance_to(coin_pos) < player_radius + coin_radius:
		score += 1
		score_label.text = "Score: %d" % score
		_spawn_coin()

	queue_redraw()


func _draw() -> void:
	var size: Vector2 = get_viewport_rect().size
	# Background
	draw_rect(Rect2(Vector2.ZERO, size), Color(0.08, 0.09, 0.14))

	# Coin (gold circle with inner highlight)
	draw_circle(coin_pos, coin_radius, Color(0.96, 0.77, 0.26))
	draw_circle(coin_pos, coin_radius * 0.62, Color(1.0, 0.88, 0.54))

	# Player (blue circle with face)
	draw_circle(player_pos, player_radius, Color(0.25, 0.55, 1.0))
	draw_circle(player_pos, player_radius * 0.7, Color(0.45, 0.7, 1.0))
	draw_circle(player_pos + Vector2(-10, -6), 5.0, Color(0.08, 0.09, 0.14))
	draw_circle(player_pos + Vector2(10, -6), 5.0, Color(0.08, 0.09, 0.14))
	draw_arc(player_pos + Vector2(0, 6), 12.0, 0.3, PI - 0.3, 16, Color(0.08, 0.09, 0.14), 3.0)

	# Target marker
	if has_target:
		draw_arc(target_pos, 14.0, 0.0, TAU, 24, Color(1, 1, 1, 0.6), 2.0)
