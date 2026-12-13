void material(inout MaterialInputs material) {
    float2 worldXZ = variable_waterInfo.xy;
    float waveCrest = variable_waterInfo.z;
    float t = materialParams.time;

    vec4 depthSample = texture(materialParams_depthMap, getUV0());
    float insideDomain = depthSample.a;
    float depth01 = mix(1.0, depthSample.r, insideDomain);
    float depthMeters = depth01 * 12.0;

    float2 ripUV1 = worldXZ * 0.055 + vec2(t * 0.028, t * 0.019);
    float2 ripUV2 = worldXZ * 0.115 + vec2(-t * 0.022, t * 0.031);
    vec4 nSample1 = texture(materialParams_normalDetailMap, ripUV1);
    vec4 nSample2 = texture(materialParams_normalDetailMap, ripUV2);

    vec2 rippleXY = ((nSample1.rg - 0.5) * 0.55 + (nSample2.rg - 0.5) * 0.45) * 0.42;
    material.normal = normalize(vec3(rippleXY.x, rippleXY.y, 1.0));

    prepareMaterial(material);

    vec3 shallowTurquoise = vec3(0.095, 0.59, 0.57);
    vec3 midLagoonTeal    = vec3(0.022, 0.28, 0.40);
    vec3 deepOceanBlue    = vec3(0.008, 0.075, 0.19);

    float midMix = smoothstep(0.30, 3.6, depthMeters);
    float deepMix = smoothstep(3.0, 9.6, depthMeters);

    vec3 waterColor = mix(shallowTurquoise, midLagoonTeal, midMix);
    waterColor = mix(waterColor, deepOceanBlue, deepMix);

    float crestGlow = clamp(waveCrest * 3.2 + 0.28, 0.0, 1.0) * (1.0 - deepMix * 0.65);
    waterColor += vec3(0.010, 0.048, 0.058) * crestGlow;

    float foamNoise = nSample1.b * 0.6 + nSample2.b * 0.4;
    float washPhase = sin(depthMeters * 9.0 - t * 1.65 + foamNoise * 3.5);
    float primarySurf = smoothstep(0.45, 0.03, depthMeters) * smoothstep(0.32, 0.72, foamNoise + 0.16);
    float secondaryRipple = smoothstep(1.15, 0.22, depthMeters) * smoothstep(0.58, 0.94, washPhase * 0.5 + 0.5) * smoothstep(0.44, 0.84, foamNoise);
    float foamMask = clamp(primarySurf * 0.78 + secondaryRipple * 0.38, 0.0, 1.0) * insideDomain;

    float waterAlpha = mix(0.15, 0.80, smoothstep(0.02, 2.7, depthMeters));
    waterAlpha = mix(waterAlpha, 0.97, smoothstep(2.7, 8.5, depthMeters));
    waterAlpha = clamp(max(waterAlpha, foamMask * 0.88), 0.0, 0.99);

    vec3 foamColor = vec3(0.88, 0.92, 0.93);
    vec3 finalRgb = mix(waterColor, foamColor, foamMask * 0.78);

    material.baseColor = vec4(finalRgb * waterAlpha, waterAlpha);
    material.roughness = mix(0.055, 0.44, foamMask);
    material.metallic = 0.0;
    material.reflectance = mix(0.65, 0.30, foamMask);
}
