void materialVertex(inout MaterialVertexInputs material) {
    float3 worldPos = getPosition().xyz;
    float3 n = normalize(material.worldNormal);
    float slope = 1.0 - clamp(n.y, 0.0, 1.0);
    material.terrainInfo = vec4(worldPos.y, slope, worldPos.x, worldPos.z);
}
