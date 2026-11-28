#version 330
#extension GL_ARB_separate_shader_objects : require

layout(location = 1) in vec4 vertexColor;

layout (std140) uniform FrostedDiscUniform {
    vec2 FramebufferSize;
    vec2 Center;
    float Radius;
    float AntiAliasingRadius;
};

uniform sampler2D Sampler0;
layout(location = 0) out vec4 fragColor;

void main() {
    vec2 pixel = gl_FragCoord.xy;
    float dist = distance(pixel, vec2(Center.x, FramebufferSize.y - Center.y));
    float aa = max(min(AntiAliasingRadius, fwidth(dist) * 1.5), 0.0001);
    float mask = 1.0 - smoothstep(Radius - aa, Radius + aa, dist);
    if (mask <= 0.0) {
        discard;
    }

    vec2 uv = pixel / FramebufferSize;
    vec2 stepUV = vec2(2.5) / FramebufferSize;
    vec3 scene = texture(Sampler0, uv).rgb * 0.25;
    scene += texture(Sampler0, uv + vec2(stepUV.x, 0.0)).rgb * 0.125;
    scene += texture(Sampler0, uv - vec2(stepUV.x, 0.0)).rgb * 0.125;
    scene += texture(Sampler0, uv + vec2(0.0, stepUV.y)).rgb * 0.125;
    scene += texture(Sampler0, uv - vec2(0.0, stepUV.y)).rgb * 0.125;
    scene += texture(Sampler0, uv + stepUV).rgb * 0.0625;
    scene += texture(Sampler0, uv - stepUV).rgb * 0.0625;
    scene += texture(Sampler0, uv + vec2(stepUV.x, -stepUV.y)).rgb * 0.0625;
    scene += texture(Sampler0, uv + vec2(-stepUV.x, stepUV.y)).rgb * 0.0625;
    fragColor = vec4(scene * vertexColor.rgb, mask * vertexColor.a);
}
