shader_type spatial;
render_mode cull_back, diffuse_burley, specular_schlick_ggx;

varying vec3 world_pos;
varying vec3 world_norm;

float hash21(vec2 p) {
	p = fract(p * vec2(123.34, 456.21));
	p += dot(p, p + 45.32);
	return fract(p.x * p.y);
}

float noise2d(vec2 p) {
	vec2 i = floor(p);
	vec2 f = fract(p);
	f = f * f * (3.0 - 2.0 * f);
	float a = hash21(i);
	float b = hash21(i + vec2(1.0, 0.0));
	float c = hash21(i + vec2(0.0, 1.0));
	float d = hash21(i + vec2(1.0, 1.0));
	return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
}

void vertex() {
	world_pos = (MODEL_MATRIX * vec4(VERTEX, 1.0)).xyz;
	world_norm = normalize((MODEL_MATRIX * vec4(NORMAL, 0.0)).xyz);
}

void fragment() {
	float n1 = noise2d(world_pos.xz * 0.28);
	float n2 = noise2d(world_pos.xz * 1.45);
	float slope = clamp(1.0 - world_norm.y, 0.0, 1.0);

	// Sanctuary stone plaza near center (radius ~9m)
	float plaza_dist = length(world_pos.xz);
	float plaza_mask = 1.0 - smoothstep(7.5, 10.2, plaza_dist);

	// Winding dirt path toward eastern obelisk (x > 0)
	float path_line = abs(world_pos.z - sin(world_pos.x * 0.14) * 5.0);
	float path_mask = (1.0 - smoothstep(1.8, 3.6, path_line)) * smoothstep(7.0, 11.0, plaza_dist);

	vec3 grass_col = mix(vec3(0.14, 0.25, 0.13), vec3(0.22, 0.34, 0.16), n1 * 0.7 + n2 * 0.3);
	vec3 dirt_col = mix(vec3(0.28, 0.21, 0.15), vec3(0.36, 0.28, 0.20), n2);
	vec3 rock_col = mix(vec3(0.24, 0.26, 0.29), vec3(0.38, 0.40, 0.43), n1 * 0.6 + n2 * 0.4);
	vec3 stone_tile = mix(vec3(0.31, 0.32, 0.34), vec3(0.42, 0.42, 0.40), step(0.15, fract(world_pos.x * 0.5)) * step(0.15, fract(world_pos.z * 0.5)));

	vec3 col = mix(grass_col, dirt_col, path_mask * 0.85);
	col = mix(col, rock_col, smoothstep(0.18, 0.45, slope));
	col = mix(col, stone_tile, plaza_mask);

	ALBEDO = col;
	ROUGHNESS = mix(0.88, 0.68, plaza_mask + smoothstep(0.2, 0.5, slope) * 0.4);
	METALLIC = 0.02;
}
