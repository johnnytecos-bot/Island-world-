float rockHash(vec2 p) {
    return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453123);
}

float rockNoise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    vec2 u = f * f * (3.0 - 2.0 * f);
    float a = rockHash(i);
    float b = rockHash(i + vec2(1.0, 0.0));
    float c = rockHash(i + vec2(0.0, 1.0));
    float d = rockHash(i + vec2(1.0, 1.0));
    return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
}

void material(inout MaterialInputs material) {
    prepareMaterial(material);

    float worldY = variable_rockInfo.x;
    float upNormal = clamp(variable_rockInfo.y, 0.0, 1.0);
    float2 worldXZ = variable_rockInfo.zw;

    float4 vc = getColor();
    float warmth = vc.r;
    float topSun = vc.g;
    float crevice = vc.b;
    float ao = clamp(vc.a, 0.35, 1.0);

    float microGrain = rockNoise(worldXZ * 2.8 + vec2(worldY * 1.4));
    float strata = rockNoise(vec2(worldXZ.x * 0.45 + worldXZ.y * 0.35, worldY * 1.9));

    // Weathered tropical coastal basalt & warm coral-limestone tones
    vec3 coolBasalt = vec3(0.16, 0.165, 0.16);
    vec3 warmStone  = vec3(0.27, 0.245, 0.205);
    vec3 sunBleach  = vec3(0.36, 0.335, 0.285);

    vec3 stone = mix(coolBasalt, warmStone, clamp(warmth * 0.7 + strata * 0.35, 0.0, 1.0));
    stone = mix(stone, sunBleach, smoothstep(0.45, 0.92, topSun * upNormal) * 0.45);
    stone *= 0.84 + microGrain * 0.28 - crevice * 0.10;

    // Wet tidal waterline darkening & glossy sheen where waves wash the rocks
    float relY = worldY - materialParams.seaLevel;
    float wetZone = 1.0 - smoothstep(-0.15, 0.72 + (strata - 0.5) * 0.22, relY);
    stone *= mix(1.0, 0.48, wetZone);
    stone *= mix(0.75, 1.03, ao);

    material.baseColor = vec4(stone, 1.0);
    material.roughness = mix(0.86, 0.24, wetZone);
    material.metallic = 0.0;
    material.reflectance = mix(0.35, 0.56, wetZone);
    material.ambientOcclusion = ao;
}
