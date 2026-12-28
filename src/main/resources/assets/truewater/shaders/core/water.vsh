#version 330

#moj_import <minecraft:fog.glsl>
#moj_import <minecraft:globals.glsl>
#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:projection.glsl>

in vec3 Position;
in vec4 Color;
in vec2 UV0;
in ivec2 UV1;
in ivec2 UV2;
in vec3 Normal;

uniform sampler2D Sampler2;

out float sphericalVertexDistance;
out float cylindricalVertexDistance;
out vec3 toWater;
out vec2 worldPos;
out vec3 surfaceNormal;
out vec4 tint;
out vec3 light;
out float skyLight;
out vec2 foamDepth;
out vec2 flow;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    sphericalVertexDistance = fog_spherical_distance(Position);
    cylindricalVertexDistance = fog_cylindrical_distance(Position);
    toWater = Position;
    // the camera sits at CameraBlockPos - CameraOffset; keep only the low part so that the pattern stays sharp far out
    worldPos = Position.xz + vec2(CameraBlockPos.xz & ivec2(1023)) - CameraOffset.xz;
    surfaceNormal = Normal;
    tint = Color;
    light = texture(Sampler2, clamp((vec2(UV2) / 256.0) + 0.5 / 16.0, vec2(0.5 / 16.0), vec2(15.5 / 16.0))).rgb;
    skyLight = clamp(float(UV2.y) / 240.0, 0.0, 1.0);
    foamDepth = UV0;
    flow = vec2(UV1) / 400.0;
}
