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

    vec3 shallowTurquoise = vec3(0.11, 0.62, 0.60);
    vec3 midLagoonTeal    = vec3(0.025, 0.30, 0.42);
    vec3 deepOceanBlue    = vec3(0.010, 0.085, 0.21);

    float midMix = smoothstep(0.35, 3.8, depthMeters);
    float deepMix = smoothstep(3.2, 9.8, depthMeters);

    vec3 waterColor = mix(shallowTurquoise, midLagoonTeal, midMix);
    waterColor = mix(waterColor, deepOceanBlue, deepMix);

    float crestGlow = clamp(waveCrest * 3.5 + 0.3, 0.0, 1.0) * (1.0 - deepMix * 0.6);
    waterColor += vec3(0.012, 0.055, 0.065) * crestGlow;

    float foamNoise = nSample1.b * 0.6 + nSample2.b * 0.4;
    float washPhase = sin(depthMeters * 11.5 - t * 2.2 + foamNoise * 3.2);
    float primarySurf = smoothstep(0.55, 0.04, depthMeters) * smoothstep(0.28, 0.72, foamNoise + 0.15);
    float secondaryRipple = smoothstep(1.35, 0.25, depthMeters) * smoothstep(0.55, 0.92, washPhase * 0.5 + 0.5) * smoothstep(0.42, 0.85, foamNoise);
    float foamMask = clamp(primarySurf * 0.85 + secondaryRipple * 0.45, 0.0, 1.0) * insideDomain;

    float waterAlpha = mix(0.16, 0.82, smoothstep(0.02, 2.8, depthMeters));
    waterAlpha = mix(waterAlpha, 0.97, smoothstep(2.8, 8.5, depthMeters));
    waterAlpha = clamp(max(waterAlpha, foamMask * 0.92), 0.0, 0.99);

    vec3 foamColor = vec3(0.86, 0.91, 0.92);
    vec3 finalRgb = mix(waterColor, foamColor, foamMask * 0.82);

    material.baseColor = vec4(finalRgb * waterAlpha, waterAlpha);
    material.roughness = mix(0.065, 0.45, foamMask);
    material.metallic = 0.0;
    material.reflectance = mix(0.62, 0.30, foamMask);
}
