void material(inout MaterialInputs material) {
    float worldY = variable_terrainInfo.x;
    float slope = variable_terrainInfo.y;

    float2 uvA = getUV0() * materialParams.detailScale;
    float2 uvB = getUV0() * (materialParams.detailScale * 3.17) + vec2(0.37, 0.71);

    vec4 detailA = texture(materialParams_detailMap, uvA);
    vec4 detailB = texture(materialParams_detailMap, uvB);

    float microGrain = detailB.r - 0.5;
    float macroNoise = detailA.b;
    float grassPatch = detailA.g * 0.6 + detailB.g * 0.4;

    float nx = (detailA.a - 0.5) * 0.16 + (detailB.a - 0.5) * 0.09;
    float ny = (detailB.r - 0.5) * 0.16 + (detailA.r - 0.5) * 0.09;
    float normalStrength = mix(0.35, 1.0, smoothstep(-0.3, 1.5, worldY));
    material.normal = normalize(vec3(nx * normalStrength, ny * normalStrength, 1.0));

    prepareMaterial(material);

    float4 vtxColor = getColor();
    float ao = clamp(vtxColor.a, 0.25, 1.0);
    float uplandWeight = vtxColor.g;
    float rockMaskVertex = vtxColor.b;

    vec3 deepSeabedSand = vec3(0.34, 0.36, 0.30);
    vec3 wetShoreSand   = vec3(0.46, 0.37, 0.23);
    vec3 dryCoralSand   = vec3(0.76, 0.67, 0.47);
    vec3 coastalGrass   = vec3(0.14, 0.30, 0.075);
    vec3 lushInterior   = vec3(0.085, 0.235, 0.055);
    vec3 sunlitRidge    = vec3(0.19, 0.33, 0.07);
    vec3 mineralRock    = vec3(0.20, 0.19, 0.16);

    float relY = worldY - materialParams.seaLevel;

    float wetBand = smoothstep(-0.65, 0.12, relY);
    float dryBand = smoothstep(0.10, 0.65 + (macroNoise - 0.5) * 0.28, relY);
    vec3 sandColor = mix(deepSeabedSand, wetShoreSand, wetBand);
    sandColor = mix(sandColor, dryCoralSand, dryBand);
    sandColor *= 1.0 + microGrain * (0.08 * dryBand + 0.03);

    float grassStart = 2.0 + (macroNoise - 0.5) * 1.15 + slope * 1.6;
    float grassBlend = smoothstep(grassStart - 0.75, grassStart + 1.05, relY);
    grassBlend *= smoothstep(0.15, 0.65, vtxColor.r);

    vec3 turfColor = mix(coastalGrass, lushInterior, clamp(uplandWeight + (grassPatch - 0.5) * 0.35, 0.0, 1.0));
    turfColor = mix(turfColor, sunlitRidge, smoothstep(5.5, 13.5, relY) * (0.45 + 0.55 * macroNoise));
    turfColor *= 0.88 + grassPatch * 0.26;

    float slopeRock = smoothstep(0.38, 0.72, slope + rockMaskVertex * 0.35 + (macroNoise - 0.5) * 0.15);
    vec3 landColor = mix(turfColor, mineralRock * (0.85 + 0.3 * detailB.b), slopeRock * 0.72);

    vec3 finalAlbedo = mix(sandColor, landColor, grassBlend);
    finalAlbedo *= mix(0.76, 1.04, ao);

    float sandRoughness = mix(0.28, 0.86, dryBand);
    float turfRoughness = mix(0.78, 0.90, slopeRock);
    float finalRoughness = mix(sandRoughness, turfRoughness, grassBlend);

    material.baseColor = vec4(finalAlbedo, 1.0);
    material.roughness = clamp(finalRoughness, 0.24, 0.94);
    material.metallic = 0.0;
    material.reflectance = mix(0.45, 0.28, grassBlend);
    material.ambientOcclusion = ao;
}
