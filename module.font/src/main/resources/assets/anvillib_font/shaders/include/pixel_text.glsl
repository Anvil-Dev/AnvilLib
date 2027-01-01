struct PixelStripes {
    vec2 du;
    float width;
    vec3 coverage;
};

// R8 atlas: the contour is 128, with 16 levels per texel at the fixed 8-texel radius.
float distanceInTexels(vec2 uv) {
    return (textureLod(DiffuseSampler, uv, 0.0).r * 255.0 - 128.0) / 16.0;
}

PixelStripes samplePixelStripes(vec2 uv) {
    vec2 du = dFdx(uv) / 3.0;
    vec2 dy = dFdy(uv);
    vec2 dv = dy / 3.0;
    vec3 d = vec3(distanceInTexels(uv - du), distanceInTexels(uv), distanceInTexels(uv + du));
    vec2 gradient = vec2(d.b - d.r, distanceInTexels(uv + dv) - distanceInTexels(uv - dv));
    vec2 normal = abs(gradient) / max(length(gradient), 1e-6);

    // Project a 1/3 x 1 screen-pixel stripe onto the edge normal.
    vec2 atlasSize = vec2(textureSize(DiffuseSampler, 0));
    vec2 extent = vec2(length(du * atlasSize), length(dy * atlasSize));
    float width = max(dot(normal, extent), max(extent.x, 1e-6));
    return PixelStripes(du, width, clamp(0.5 + d / width, 0.0, 1.0));
}