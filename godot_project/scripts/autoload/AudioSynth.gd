extends Node

# Pure Procedural Sound Synthesizer for Android (zero external audio file dependencies)
const SAMPLE_RATE := 22050

var _players: Array[AudioStreamPlayer] = []
var _streams: Dictionary = {}


func _ready() -> void:
	for i in range(6):
		var p := AudioStreamPlayer.new()
		p.volume_db = -6.0
		add_child(p)
		_players.append(p)
	_streams["slash"] = _build_noise_sweep(0.18, 950.0, 240.0, 0.45)
	_streams["hit"] = _build_impact(0.16, 165.0)
	_streams["step"] = _build_impact(0.08, 95.0)
	_streams["arcane"] = _build_chord(0.45, [329.6, 493.9, 659.3])
	_streams["heal"] = _build_chord(0.35, [523.2, 659.3, 784.0])
	_streams["quest"] = _build_chord(0.55, [440.0, 554.4, 659.3, 880.0])


func _play(key: String, pitch_jitter: float = 0.06, vol_db: float = -6.0) -> void:
	if not _streams.has(key):
		return
	for p in _players:
		if not p.playing:
			p.stream = _streams[key]
			p.pitch_scale = 1.0 + randf_range(-pitch_jitter, pitch_jitter)
			p.volume_db = vol_db
			p.play()
			return


func play_slash() -> void:
	_play("slash", 0.1, -5.0)


func play_hit() -> void:
	_play("hit", 0.08, -3.0)


func play_step() -> void:
	_play("step", 0.12, -16.0)


func play_arcane() -> void:
	_play("arcane", 0.03, -4.0)


func play_heal() -> void:
	_play("heal", 0.02, -5.0)


func play_quest_chime() -> void:
	_play("quest", 0.0, -4.0)


func _to_wav(samples: PackedFloat32Array) -> AudioStreamWAV:
	var bytes := PackedByteArray()
	bytes.resize(samples.size() * 2)
	for i in range(samples.size()):
		var s := clampi(int(samples[i] * 32767.0), -32768, 32767)
		bytes[i * 2] = s & 0xFF
		bytes[i * 2 + 1] = (s >> 8) & 0xFF
	var wav := AudioStreamWAV.new()
	wav.format = AudioStreamWAV.FORMAT_16_BITS
	wav.mix_rate = SAMPLE_RATE
	wav.stereo = false
	wav.data = bytes
	return wav


func _build_noise_sweep(dur: float, f_start: float, f_end: float, amp: float) -> AudioStreamWAV:
	var count := int(dur * SAMPLE_RATE)
	var buf := PackedFloat32Array()
	buf.resize(count)
	var phase := 0.0
	var lp := 0.0
	for i in range(count):
		var t := float(i) / float(count)
		var env := sin(t * PI) * (1.0 - t * 0.4)
		var freq := lerpf(f_start, f_end, t)
		phase += TAU * freq / float(SAMPLE_RATE)
		var noise := randf_range(-1.0, 1.0)
		lp = lerpf(lp, noise, 0.25)
		buf[i] = (lp * 0.65 + sin(phase) * 0.35) * env * amp
	return _to_wav(buf)


func _build_impact(dur: float, base_freq: float) -> AudioStreamWAV:
	var count := int(dur * SAMPLE_RATE)
	var buf := PackedFloat32Array()
	buf.resize(count)
	var phase := 0.0
	for i in range(count):
		var t := float(i) / float(count)
		var env := exp(-t * 14.0)
		var freq := lerpf(base_freq * 1.8, base_freq * 0.45, t)
		phase += TAU * freq / float(SAMPLE_RATE)
		var thud := sin(phase) + randf_range(-0.3, 0.3) * exp(-t * 25.0)
		buf[i] = thud * env * 0.55
	return _to_wav(buf)


func _build_chord(dur: float, freqs: Array) -> AudioStreamWAV:
	var count := int(dur * SAMPLE_RATE)
	var buf := PackedFloat32Array()
	buf.resize(count)
	for i in range(count):
		var t := float(i) / float(count)
		var env := minf(1.0, t * 14.0) * exp(-t * 3.5)
		var sum := 0.0
		for idx in range(freqs.size()):
			var f := float(freqs[idx])
			sum += sin(TAU * f * float(i) / float(SAMPLE_RATE)) * (1.0 / float(freqs.size()))
		buf[i] = sum * env * 0.48
	return _to_wav(buf)
