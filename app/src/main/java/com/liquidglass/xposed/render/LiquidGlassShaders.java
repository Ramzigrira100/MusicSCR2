package com.liquidglass.xposed.render;

import android.graphics.RuntimeShader;
import android.os.Build;

public final class LiquidGlassShaders {

    // Pure Bright Crystal AGSL Shader:
    // Zero cloudy/milky inward fog. Crisp transparent glass core + razor-sharp
    // bright specular rim + delicate inner crystal bevel highlight.
    private static final String LIQUID_GLASS_SURFACE_AGSL =
        "uniform float2 uSize;\n" +
        "uniform float uCornerRadius;\n" +
        "uniform float uGlassAlpha;\n" +
        "uniform float uSpecular;\n" +
        "uniform float uDarkMode;\n" +
        "\n" +
        "float roundedBoxSDF(float2 p, float2 b, float r) {\n" +
        "    float2 q = abs(p) - b + r;\n" +
        "    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;\n" +
        "}\n" +
        "\n" +
        "half4 main(float2 fragCoord) {\n" +
        "    float2 center = uSize * 0.5;\n" +
        "    float2 p = fragCoord - center;\n" +
        "    float r = min(uCornerRadius, min(center.x, center.y));\n" +
        "    float dist = roundedBoxSDF(p, center, r);\n" +
        "    if (dist > 0.5) return half4(0.0);\n" +
        "\n" +
        "    float2 uv = fragCoord / max(uSize, float2(1.0));\n" +
        "\n" +
        "    // Opposing crystal corner arcs (top-left bright diamond gleam + bottom-right crisp bounce)\n" +
        "    float tlArc = pow(clamp(1.0 - (uv.x * 0.62 + uv.y * 0.88), 0.0, 1.0), 1.85);\n" +
        "    float brArc = pow(clamp((uv.x * 0.68 + uv.y * 0.78) - 0.62, 0.0, 1.0), 1.65);\n" +
        "    float rimEnergy = clamp(tlArc * 1.0 + brArc * 0.82 + 0.16, 0.0, 1.0);\n" +
        "\n" +
        "    // Razor-sharp 1.4px crystal rim + 1.0px inner optical bevel (NO wide fog!)\n" +
        "    float outerRim = smoothstep(1.9, 0.0, abs(dist + 0.85));\n" +
        "    float innerBevel = smoothstep(1.4, 0.0, abs(dist + 3.0)) * (tlArc * 0.35 + brArc * 0.15);\n" +
        "\n" +
        "    // Ultra-clean crystal body: pure icy tint, subtle top gloss band only (top 14%)\n" +
        "    float topGloss = smoothstep(0.16, 0.0, uv.y) * 0.055 * uSpecular;\n" +
        "    float bodyAlpha = clamp(uGlassAlpha * 0.65 + topGloss, 0.015, 0.32);\n" +
        "\n" +
        "    float3 crystalTint = mix(float3(0.98, 0.99, 1.0), float3(0.92, 0.96, 1.0), uDarkMode);\n" +
        "    float rimAlpha = clamp((outerRim * rimEnergy + innerBevel) * uSpecular, 0.0, 0.98);\n" +
        "    float finalAlpha = clamp(max(bodyAlpha, rimAlpha), 0.0, 0.98);\n" +
        "\n" +
        "    float3 rgb = mix(crystalTint, float3(1.0), clamp(rimAlpha * 1.15, 0.0, 1.0));\n" +
        "    float aa = clamp(0.5 - dist, 0.0, 1.0);\n" +
        "    return half4(rgb * finalAlpha * aa, finalAlpha * aa);\n" +
        "}\n";

    private LiquidGlassShaders() {}

    public static RuntimeShader createSurfaceShader(
            float width,
            float height,
            float cornerRadiusPx,
            float glassAlpha,
            float specularStrength,
            boolean isDarkMode
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return null;
        }
        try {
            RuntimeShader shader = new RuntimeShader(LIQUID_GLASS_SURFACE_AGSL);
            updateSurfaceShader(shader, width, height, cornerRadiusPx, glassAlpha, specularStrength, isDarkMode);
            return shader;
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static void updateSurfaceShader(
            RuntimeShader shader,
            float width,
            float height,
            float cornerRadiusPx,
            float glassAlpha,
            float specularStrength,
            boolean isDarkMode
    ) {
        if (shader == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return;
        }
        shader.setFloatUniform("uSize", Math.max(width, 1f), Math.max(height, 1f));
        shader.setFloatUniform("uCornerRadius", Math.max(cornerRadiusPx, 1f));
        shader.setFloatUniform("uGlassAlpha", glassAlpha);
        shader.setFloatUniform("uSpecular", specularStrength);
        shader.setFloatUniform("uDarkMode", isDarkMode ? 1.0f : 0.0f);
    }
}
