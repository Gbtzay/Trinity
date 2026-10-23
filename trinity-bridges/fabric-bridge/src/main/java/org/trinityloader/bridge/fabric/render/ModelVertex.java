package org.trinityloader.bridge.fabric.render;

/**
 * One vertex of a baked model quad. Colors are packed ARGB; {@code light} packs
 * block and sky light; the normal is expected to be normalized.
 */
public record ModelVertex(
    float x,
    float y,
    float z,
    float u,
    float v,
    int color,
    int light,
    float normalX,
    float normalY,
    float normalZ
) {
    public static ModelVertex of(float x, float y, float z, float u, float v) {
        return new ModelVertex(x, y, z, u, v, 0xFFFFFFFF, 0, 0f, 0f, 1f);
    }

    public ModelVertex withNormal(float normalX, float normalY, float normalZ) {
        return new ModelVertex(x, y, z, u, v, color, light, normalX, normalY, normalZ);
    }
}
