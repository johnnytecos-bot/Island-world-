void materialVertex(inout MaterialVertexInputs material) {
    float3 worldPos = getPosition().xyz;
    float3 n = normalize(material.worldNormal);
    material.rockInfo = vec4(worldPos.y, n.y, worldPos.x, worldPos.z);
}
