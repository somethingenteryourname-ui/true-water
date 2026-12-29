#version 330

#moj_import <minecraft:fog.glsl>
#moj_import <minecraft:globals.glsl>
#moj_import <minecraft:dynamictransforms.glsl>

uniform sampler2D Sampler0;

in float sphericalVertexDistance;
in float cylindricalVertexDistance;
in vec3 toWater;
in vec2 worldPos;
in vec3 surfaceNormal;
in vec4 tint;
in vec3 light;
in float skyLight;
in vec2 foamDepth;
in vec2 flow;

out vec4 fragColor;

// What the mod puts into the game's per-draw values
#define SKY_COLOR (ColorModulator.rgb)
#define SUN_DIRECTION (ModelOffset)
#define SPRITE (TextureMat[0])
#define FADE (TextureMat[1].xy)
#define SUN_COLOR (TextureMat[2])
#define RAIN (TextureMat[3].x)

float hash(vec2 p) {
    p = fract(p * vec2(0.1031, 0.1030));
    p += dot(p, p.yx + 33.33);
    return fract((p.x + p.y) * p.x);
}

// value noise with its slope: (d/dx, d/dy, value)
vec3 noise(vec2 p) {
    vec2 i = floor(p), f = fract(p);
    vec2 u = f * f * f * (f * (f * 6.0 - 15.0) + 10.0);
    vec2 du = 30.0 * f * f * (f * (f - 2.0) + 1.0);
    float a = hash(i), b = hash(i + vec2(1.0, 0.0)), c = hash(i + vec2(0.0, 1.0)), d = hash(i + vec2(1.0, 1.0));
    float k1 = b - a, k2 = c - a, k4 = a - b - c + d;
    return vec3(du * (vec2(k1, k2) + k4 * u.yx), a + k1 * u.x + k2 * u.y + k4 * u.x * u.y);
}

// small wind ripples that are too fine for the mesh
vec2 detail(vec2 p, float t, float distance) {
    vec2 s = noise(p * 0.9 + vec2(0.35, 0.22) * t).xy * 0.9 * 0.10;
    s += noise(p * 2.1 + vec2(-0.55, 0.40) * t + 17.0).xy * 2.1 * 0.045 * (1.0 - smoothstep(30.0, 70.0, distance));
    s += noise(p * 4.7 + vec2(0.70, -0.95) * t + 41.0).xy * 4.7 * 0.018 * (1.0 - smoothstep(12.0, 34.0, distance));
    return s;
}

void main() {
    float t = GameTime * 1200.0;
    float distance = length(toWater);
    vec3 view = -toWater / distance;

    // a current carries the pattern along; two copies take turns so that it never stretches
    float phaseA = fract(t * 0.25), phaseB = fract(t * 0.25 + 0.5);
    float turn = abs(phaseA * 2.0 - 1.0);
    vec2 placeA = worldPos - flow * phaseA * 4.0, placeB = worldPos - flow * phaseB * 4.0 + 5.3;

    float foam = clamp(foamDepth.x, 0.0, 1.0);
    float bubbles = mix(noise(placeA * 3.1 + vec2(t * 0.12, 0.0)).z * 0.6 + noise(placeA * 8.3 - vec2(0.0, t * 0.2)).z * 0.4,
                        noise(placeB * 3.1 + vec2(t * 0.12, 0.0)).z * 0.6 + noise(placeB * 8.3 - vec2(0.0, t * 0.2)).z * 0.4, turn);
    // foam breaks up into streaks and patches
    foam *= foamDepth.y < -0.5 ? 1.0 : mix(0.55, 1.25, smoothstep(0.25, 0.7, noise(worldPos * vec2(0.9, 0.55) + t * 0.15).z));
    float white = smoothstep(0.86 - foam * 0.72, 1.02 - foam * 0.62, bubbles) * smoothstep(0.0, 0.08, foam);
    vec3 foamColor = light * vec3(0.93, 0.97, 1.0);

    if (foamDepth.y < -0.5) {
        // foam and a thin film of water running up a beach
        float a = max(white * 0.85, foam * 0.28);
        if (a < 0.02) discard;
        vec3 film = mix(tint.rgb * light, foamColor, max(white, 0.35));
        fragColor = apply_fog(vec4(film, a), sphericalVertexDistance, cylindricalVertexDistance, FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);
        return;
    }

    float depth = clamp(foamDepth.y, 0.0, 1.0);
    vec2 slope = mix(detail(placeA, t, distance), detail(placeB, t, distance), turn);
    slope *= (0.55 + 0.45 * RAIN) * (1.0 - 0.6 * smoothstep(40.0, 110.0, distance));
    vec3 n = normalize(surfaceNormal);
    n = normalize(vec3(n.x - slope.x, n.y, n.z - slope.y));
    bool below = dot(normalize(surfaceNormal), view) < 0.0 && toWater.y > 0.0;
    if (below) n = -n;

    float facing = clamp(dot(n, view), 0.0, 1.0);
    vec3 bounce = reflect(-view, n);
    float mirror;
    vec3 reflection;
    if (below) {
        // from below, everything outside a round window shows the deep water again
        mirror = smoothstep(0.74, 0.58, facing);
        reflection = tint.rgb * light * 0.35;
    } else {
        mirror = 0.02 + 0.98 * pow(1.0 - facing, 5.0);
        mirror *= 0.85;
        reflection = mix(FogColor.rgb, SKY_COLOR, clamp(sqrt(abs(bounce.y)), 0.0, 1.0)) * mix(0.15, 1.0, skyLight);
    }

    // the vanilla (or resource pack) water texture: faint up close, all of it where the moving water ends
    vec2 across = fract(worldPos);
    vec2 spriteSize = SPRITE.zw - SPRITE.xy;
    vec2 uv = SPRITE.xy + clamp(across, 0.002, 0.998) * spriteSize;
    vec4 still = textureGrad(Sampler0, uv, dFdx(worldPos) * spriteSize, dFdy(worldPos) * spriteSize);
    float farAway = smoothstep(FADE.x, FADE.y, max(abs(toWater.x), abs(toWater.z)));

    float crest = tint.a;
    vec3 body = tint.rgb * light * mix(1.0, 0.74, depth);
    // the side of a wave that faces the light is brighter, which shows its shape from above too
    vec2 sunSide = normalize(SUN_DIRECTION.xz + vec2(0.35, 0.5));
    body *= 1.0 + clamp(dot(n.xz, sunSide) * 1.5, -0.38, 0.5);
    body *= mix(vec3(1.0), still.rgb * 1.35, 0.30);
    // light shining through the thin top of a wave
    body += tint.rgb * vec3(0.55, 1.0, 0.85) * light * smoothstep(0.42, 1.15, crest) * 0.34 * (1.0 - 0.75 * facing);
    float bodyAlpha = below ? 0.42 : mix(0.50, 0.88, smoothstep(0.0, 0.8, depth));

    vec3 color = mix(body, reflection, mirror);
    float alpha = mix(bodyAlpha, 1.0, below ? mirror * 0.6 : mirror);

    if (!below) {
        float shine = max(dot(bounce, SUN_DIRECTION), 0.0);
        vec3 sun = SUN_COLOR.rgb * SUN_COLOR.a * skyLight * (pow(shine, 600.0) * 1.3 + pow(shine, 48.0) * 0.14);
        color += sun;
        alpha = max(alpha, min(1.0, max(sun.r, sun.g)));
    }

    color = mix(color, foamColor, white * 0.92);
    alpha = max(alpha, white * 0.95);

    vec4 vanilla = vec4(still.rgb * tint.rgb * light, still.a);
    vec4 result = mix(vec4(color, alpha), vanilla, farAway);
    fragColor = apply_fog(result, sphericalVertexDistance, cylindricalVertexDistance, FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);
}
