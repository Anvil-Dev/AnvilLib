#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D DiffuseSampler;

#include <anvillib_font:pixel_text.glsl>

layout(location = 0) in vec2 vTexCoord;
layout(location = 1) in vec4 vColor;

// Requires dual-source RGB blending: ONE, ONE_MINUS_SRC1_COLOR.
layout(location = 0, index = 0) out vec4 fragColor;
layout(location = 0, index = 1) out vec4 channelAlpha;

vec3 filteredCoverage(vec2 uv) {
    PixelStripes stripes = samplePixelStripes(uv);
    vec2 du = stripes.du;
    vec3 rgb = stripes.coverage;
    vec2 left = vec2(distanceInTexels(uv - 3.0 * du), distanceInTexels(uv - 2.0 * du));
    vec2 right = vec2(distanceInTexels(uv + 2.0 * du), distanceInTexels(uv + 3.0 * du));
    left = clamp(0.5 + left / stripes.width, 0.0, 1.0);
    right = clamp(0.5 + right / stripes.width, 0.0, 1.0);
    vec3 nearest = vec3(left.y, rgb.rg) + vec3(rgb.gb, right.x);
    vec3 next = vec3(left, rgb.r) + vec3(rgb.b, right);
    return (4.0 * rgb + 3.0 * nearest + next) / 12.0;
}

void main() {
    vec3 coverage = filteredCoverage(vTexCoord) * vColor.a;
    float alpha = dot(coverage, vec3(1.0 / 3.0));
    fragColor = vec4(vColor.rgb * coverage, alpha);
    channelAlpha = vec4(coverage, alpha);
}