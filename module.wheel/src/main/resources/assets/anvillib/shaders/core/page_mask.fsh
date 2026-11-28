#version 150

uniform sampler2D Sampler0;
uniform sampler2D Sampler1;
uniform vec4 Layer;
in vec2 wheelPos;
out vec4 fragColor;

void main() {
    float depth = Layer.x;
    float fromNeighbor = length(wheelPos - vec2(Layer.y, 0.0)) - Layer.z;
    float exposed = smoothstep(0.0, 0.38 * Layer.z, fromNeighbor);
    float sweep = smoothstep(-0.12, 0.12, wheelPos.x + (1.0 - 2.0 * depth) * 1.9);
    float reveal = depth == 0.0 ? 1.0 : max(exposed, depth < 1.0 ? sweep : 0.0);
    ivec2 pixel = ivec2(gl_FragCoord.xy);
    fragColor = mix(texelFetch(Sampler0, pixel, 0), texelFetch(Sampler1, pixel, 0), Layer.w * reveal);
}
