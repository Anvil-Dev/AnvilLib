#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D Sampler0;

layout(location = 0) in vec2 texCoord0;
layout(location = 1) in vec4 vertexColor;

layout(location = 0) out vec4 fragColor;

void main() {
    float depth = vertexColor.a;
    float neighborOffset = vertexColor.r * 4.0 - 2.0;
    float neighborRadius = vertexColor.g;
    float opacity = vertexColor.b;
    float fromNeighbor = length(texCoord0 - vec2(neighborOffset, 0.0)) - neighborRadius;
    float exposed = smoothstep(0.0, 0.38 * neighborRadius, fromNeighbor);
    // 近页向中央移动时逐渐显露前页覆盖的部分；远页仅显示其靠外的一侧。
    float sweep = smoothstep(-0.12, 0.12, texCoord0.x + (1.0 - 2.0 * depth) * 1.9);
    float reveal = depth == 0.0 ? 1.0 : max(exposed, depth < 1.0 ? sweep : 0.0);
    float visibility = opacity * reveal;
    // 透明绘制目标已经预乘 alpha，颜色和覆盖率必须按相同比例衰减。
    vec4 page = texelFetch(Sampler0, ivec2(gl_FragCoord.xy), 0);
    fragColor = page * visibility;
}
