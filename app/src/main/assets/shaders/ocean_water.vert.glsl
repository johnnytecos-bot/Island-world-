void materialVertex(inout MaterialVertexInputs material) {
    float3 pos = getPosition().xyz;
    float t = materialParams.time;
    float4 vc = material.color;
    float waveMask = vc.g;
    float approxDepth = vc.b;

    float shoreDamp = smoothstep(0.015, 0.28, approxDepth) * waveMask;
    float amp = materialParams.waveHeightScale * shoreDamp;

    float2 xz = pos.xz;

    float p1 = dot(xz, vec2(0.16, 0.11)) - t * 1.25;
    float p2 = dot(xz, vec2(-0.12, 0.21)) - t * 1.55;
    float p3 = dot(xz, vec2(0.28, -0.17)) - t * 2.05;
    float p4 = dot(xz, vec2(-0.35, -0.26)) - t * 2.45;

    float h = (sin(p1) * 0.45 + sin(p2) * 0.30 + sin(p3) * 0.16 + sin(p4) * 0.09) * amp;

    float dHx = (
        cos(p1) * 0.16 * 0.45 +
        cos(p2) * -0.12 * 0.30 +
        cos(p3) * 0.28 * 0.16 +
        cos(p4) * -0.35 * 0.09
    ) * amp;

    float dHz = (
        cos(p1) * 0.11 * 0.45 +
        cos(p2) * 0.21 * 0.30 +
        cos(p3) * -0.17 * 0.16 +
        cos(p4) * -0.26 * 0.09
    ) * amp;

    material.worldPosition.y += h;
    material.worldNormal = normalize(vec3(-dHx, 1.0, -dHz));
    material.waterInfo = vec4(xz.x, xz.y, h, approxDepth);
}
