#version 150

#moj_import <fog.glsl>

uniform sampler2D Sampler0;
uniform vec4 ColorModulator;
uniform float FogStart;
uniform float FogEnd;
uniform vec4 FogColor;
uniform float GameTime;

in float vertexDistance;
in vec4 vertexColor;
in vec4 lightMapColor;
in vec2 texCoord0;
in vec3 faceNormal;

out vec4 fragColor;

void main() {
    float heat = clamp(vertexColor.a, 0.0, 1.0);
    vec3 baseCol = vertexColor.rgb;
    float t = GameTime * 1200.0;

    // Magma scrolls briskly when molten and smoothly slows/freezes as heat approaches 0.
    // Higher UV frequency ensures small mold cavities (0.375..0.625 block span) show vivid lava cells from tick 0.
    float flow = 0.08 + 0.55 * heat * heat;
    vec2 uvA = texCoord0 * 3.10 + vec2(0.0, -t * flow * 0.48);
    vec2 uvB = texCoord0 * 5.20 + vec2(t * flow * 0.16, -t * flow * 0.78);
    vec3 texA = texture(Sampler0, uvA).rgb;
    vec3 texB = texture(Sampler0, uvB).rgb;
    float lumA = dot(texA, vec3(0.299, 0.587, 0.114));
    float lumB = dot(texB, vec3(0.299, 0.587, 0.114));
    float pattern = clamp(lumA * 0.58 + lumB * 0.42, 0.0, 1.0);
    // Stretch contrast so molten pools NEVER wash out into flat solid yellow.
    float magma = smoothstep(0.18, 0.86, pattern);

    // Subtle rim glow without flattening interior magma cells.
    float rim = max(abs(fract(texCoord0.x) - 0.5), abs(fract(texCoord0.y) - 0.5)) * 2.0;
    float edgeGlow = pow(clamp(rim, 0.0, 1.0), 3.2) * smoothstep(0.10, 0.85, heat);

    // Continuous thermal ramp keeping vivid dark-orange / bright-gold veins even at heat=1.0.
    float localHeat = clamp(mix(0.04, 0.90, heat) - (1.0 - magma) * 0.54 + edgeGlow * 0.14, 0.0, 1.0);
    vec3 cooledCrust = baseCol * (0.28 + 0.22 * magma);
    vec3 emberRed = mix(vec3(0.36, 0.05, 0.015), mix(baseCol, vec3(0.96, 0.26, 0.03), 0.72), 0.78);
    vec3 hotCore = mix(baseCol, vec3(1.0, 0.68, 0.20), 0.32 + 0.36 * magma);

    vec3 rgb = mix(cooledCrust, emberRed, smoothstep(0.06, 0.46, localHeat));
    rgb = mix(rgb, hotCore, smoothstep(0.46, 0.94, localHeat));

    // Hairline glowing cracks persist briefly across the crust before extinguishing cleanly at heat=0.
    float cracks = smoothstep(0.58, 0.88, magma) * smoothstep(0.0, 0.45, heat) * (1.0 - smoothstep(0.55, 0.95, heat));
    rgb += vec3(1.0, 0.38, 0.07) * cracks * 0.52;
    rgb += vec3(1.0, 0.48, 0.12) * edgeGlow * 0.24;

    // Preserve natural light shading once solidified; keep molten/ember veins self-luminous.
    float emissive = smoothstep(0.10, 0.74, localHeat);
    vec3 worldLit = rgb * mix(lightMapColor.rgb, vec3(1.0), emissive);

    // Gentle top-vs-side highlight for sculptural depth on pools & molds.
    float topBoost = 0.92 + 0.12 * max(faceNormal.y, 0.0);
    vec4 color = vec4(clamp(worldLit * topBoost, 0.0, 1.0), 1.0) * ColorModulator;
    fragColor = linear_fog(color, vertexDistance, FogStart, FogEnd, FogColor);
}
