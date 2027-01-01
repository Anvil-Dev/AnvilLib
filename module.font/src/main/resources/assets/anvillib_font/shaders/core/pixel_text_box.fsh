#version 330
#extension GL_ARB_separate_shader_objects : require
#extension GL_ARB_texture_gather : enable

uniform sampler2D DiffuseSampler;

#include <anvillib_font:pixel_text.glsl>

layout(location = 0) in vec2 vTexCoord;
layout(location = 1) in vec4 vColor;

layout(location = 0) out vec4 fragColor;

#ifdef GL_ARB_texture_gather
// Gather order is (0,1), (1,1), (1,0), (0,0). Threshold before averaging.
float blockCoverage(vec2 uv, vec2 wx, vec2 wy) {
    vec4 mask = step(vec4(0.5), textureGather(DiffuseSampler, uv));
    return dot(mask, wx.xyyx * wy.yyxx);
}

vec4 axisWeights(float start, float span) {
    vec4 cumulative = clamp((vec4(1.0, 2.0, 3.0, 4.0) - start) / span, 0.0, 1.0);
    return cumulative - vec4(0.0, cumulative.xyz);
}

float boxCoverage(vec2 center, vec2 span, vec2 size) {
    vec2 lo = center - 0.5 * span;
    vec2 base = floor(lo);
    vec4 wx = axisWeights(fract(lo.x), span.x);
    vec4 wy = axisWeights(fract(lo.y), span.y);
    float area = blockCoverage((base + vec2(1.0, 1.0)) / size, wx.xy, wy.xy);
    if (max(span.x, span.y) <= 1.0) return area;
    return area + blockCoverage((base + vec2(3.0, 1.0)) / size, wx.zw, wy.xy)
                + blockCoverage((base + vec2(1.0, 3.0)) / size, wx.xy, wy.zw)
                + blockCoverage((base + vec2(3.0, 3.0)) / size, wx.zw, wy.zw);
}
#endif

float glyphCoverage() {
    vec2 size = vec2(textureSize(DiffuseSampler, 0));
    vec2 dx = dFdx(vTexCoord);
    vec2 dy = dFdy(vTexCoord);
    vec2 tx = dx * size;
    vec2 ty = dy * size;
#ifdef GL_ARB_texture_gather
    // A span of three texels can touch four cells at an arbitrary origin.
    vec2 span = abs(tx) + abs(ty);
    if (abs(tx.y) < 0.0005 && abs(ty.x) < 0.0005 && max(span.x, span.y) <= 3.0) {
        return boxCoverage(vTexCoord * size, max(span, vec2(1e-6)), size);
    }
#endif
    // Approximate wide or rotated footprints with four equal-area SDF samples.
    vec2 a = (dx + dy) * 0.25;
    vec2 b = (dx - dy) * 0.25;
    vec4 d = vec4(distanceInTexels(vTexCoord - a), distanceInTexels(vTexCoord + a),
                  distanceInTexels(vTexCoord - b), distanceInTexels(vTexCoord + b));
    float width = max(0.5 * max(length(tx), length(ty)), 1e-6);
    return dot(clamp(0.5 + d / width, 0.0, 1.0), vec4(0.25));
}

void main() {
    fragColor = vec4(vColor.rgb, vColor.a * clamp(glyphCoverage(), 0.0, 1.0));
}