#version 330
#extension GL_ARB_separate_shader_objects : require

layout(location = 0) in vec4 vertexColor;

layout (std140) uniform AnnularSectorUniform {
    vec2 Center;
    // 注意：以下为半径而非直径（历史命名遗留，调用方按半径传入）
    float InnerRadius;
    float OuterRadius;
    float AntiAliasingRadius;
    float AngleAntiAliasingRad;
    float CenterAngleRad;
    float RangeAngleRad;
};

layout(location = 0) out vec4 fragColor;

const float PI = 3.14159265358979323846;
const float TAU = 2.0 * PI;

float normalizeAngleP(float angle) {
    float normalized = mod(angle, TAU);
    return normalized < 0.0 ? normalized + TAU : normalized;
}

float normalizeAnglePN(float angle) {
    float normalized = mod(angle, TAU);
    if (normalized < -PI) {
        return normalized + TAU;
    } else if (normalized > PI) {
        return normalized - TAU;
    } else {
        return normalized;
    }
}

float calcAngleAlpha(float posAngle, float centerAngle, float rangeAngle, float aa) {
    if (rangeAngle >= PI) {
        return 1.0;
    }
    float center = normalizeAngleP(centerAngle);
    float dist = abs(normalizeAnglePN(normalizeAngleP(posAngle) - center));
    float angleAa = max(min(aa, fwidth(dist) * 1.5), 0.0001);

    return 1.0 - smoothstep(rangeAngle - angleAa, rangeAngle + angleAa, dist);
}

void main() {
    vec2 fragPos = gl_FragCoord.xy;
    vec4 color = vertexColor;
    float distance = distance(fragPos, Center);
    float angle = atan(fragPos.y - Center.y, fragPos.x - Center.x);
    float radialAa = max(min(AntiAliasingRadius, fwidth(distance) * 1.5), 0.0001);

    float rimWidth = clamp((OuterRadius - InnerRadius) * 0.012, 1.25, 3.0);
    float rim = smoothstep(OuterRadius - rimWidth - radialAa, OuterRadius - rimWidth + radialAa, distance);
    color.a = min(1.0, color.a * mix(1.0, 1.8, rim));
    color.a *= smoothstep(InnerRadius - radialAa, InnerRadius + radialAa, distance)
             * (1.0 - smoothstep(OuterRadius - radialAa, OuterRadius + radialAa, distance))
             * calcAngleAlpha(angle, CenterAngleRad, RangeAngleRad, AngleAntiAliasingRad);

    fragColor = color;
}
