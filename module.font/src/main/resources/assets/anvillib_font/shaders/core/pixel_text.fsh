#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D DiffuseSampler;

#include <anvillib_font:pixel_text.glsl>

layout(location = 0) in vec2 vTexCoord;
layout(location = 1) in vec4 vColor;

layout(location = 0) out vec4 fragColor;

void main() {
    float coverage = dot(samplePixelStripes(vTexCoord).coverage, vec3(1.0 / 3.0));
    fragColor = vec4(vColor.rgb, vColor.a * coverage);
}