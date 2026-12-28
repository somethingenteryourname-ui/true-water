#version 330

#moj_import <minecraft:fog.glsl>
#moj_import <minecraft:dynamictransforms.glsl>

in float sphericalVertexDistance;
in float cylindricalVertexDistance;
in vec4 tint;
in vec2 place;
flat in int mist;

out vec4 fragColor;

void main() {
    float r = length(place);
    if (r > 1.0) discard;
    vec4 color = tint;
    if (mist == 1) {
        color.a *= (1.0 - r) * (1.0 - r);
    } else {
        // a round drop: see-through in the middle, bright at the rim and at one spot
        float spot = smoothstep(0.45, 0.0, length(place - vec2(-0.3, 0.35)));
        color.rgb = mix(color.rgb * mix(vec3(0.72, 0.86, 1.0), vec3(1.0), r * r), vec3(max(max(color.r, color.g), color.b)) * 1.1, spot);
        color.a *= mix(0.55, 1.0, max(r * r, spot)) * smoothstep(1.0, 0.85, r);
    }
    fragColor = apply_fog(color, sphericalVertexDistance, cylindricalVertexDistance, FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);
}
