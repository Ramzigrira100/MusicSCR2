shader_type spatial;
render_mode unshaded, cull_disabled, blend_add;

uniform vec4 trail_color : source_color = vec4(0.95, 0.72, 0.32, 1.0);

void fragment() {
	float arc_fade = sin(UV.x * 3.14159);
	float edge = smoothstep(0.0, 0.55, UV.y) * (1.0 - smoothstep(0.82, 1.0, UV.y));
	float alpha = arc_fade * edge * 0.88;
	ALBEDO = trail_color.rgb * 1.8;
	ALPHA = alpha;
}
