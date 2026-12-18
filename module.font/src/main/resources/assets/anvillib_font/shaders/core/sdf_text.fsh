#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D DiffuseSampler;

layout(location = 0) in vec2 vTexCoord;
layout(location = 1) in vec4 vColor;

layout(location = 0) out vec4 fragColor;

const float MIN_HALF_WIDTH = 1.0 / 255.0;

float sampleDistance(vec2 offset) {
    return textureLod(DiffuseSampler, vTexCoord + offset, 0.0).r - 0.5;
}

float glyphCoverage() {
    vec2 dx = dFdx(vTexCoord);
    vec2 dy = dFdy(vTexCoord);
    vec2 atlasSize = vec2(textureSize(DiffuseSampler, 0));
    bool minified = max(length(dx * atlasSize), length(dy * atlasSize)) > 1.0;

    // Keep derivatives outside divergent control flow. Reuse the first tap when minifying.
    vec2 a = minified ? (3.0 * dx + dy) / 8.0 : vec2(0.0);
    float d = sampleDistance(a);
    vec2 gradient = vec2(dFdx(d), dFdy(d));

    if (!minified) {
        float halfWidth = max(length(gradient) * sqrt(0.5), MIN_HALF_WIDTH);
        return smoothstep(-halfWidth, halfWidth, d);
    }
    vec2 b = (3.0 * dy - dx) / 8.0;
    vec4 distances = vec4(d, sampleDistance(b), sampleDistance(-a), sampleDistance(-b));
    // Use local variation so opposite edges of a thin stroke do not cancel.
    // For a linear field, dot(deviations, deviations) = 5/16 of the squared
    // gradient. A half-pixel sample has squared half-diagonal 1/8.
    vec4 deviations = distances - dot(distances, vec4(0.25));
    float halfWidth = max(length(deviations) * sqrt(2.0 / 5.0), MIN_HALF_WIDTH);
    return dot(smoothstep(-halfWidth, halfWidth, distances), vec4(0.25));
}

void main() {
    fragColor = vec4(vColor.rgb, vColor.a * glyphCoverage());
}

