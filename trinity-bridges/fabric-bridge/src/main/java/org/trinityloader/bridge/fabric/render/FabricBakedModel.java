package org.trinityloader.bridge.fabric.render;

import java.util.List;

/**
 * Fabric-facing baked model contract (FRAPI). Implementations supply quads per
 * face; a {@code null} face requests unculled/general quads.
 */
public interface FabricBakedModel {
    List<ModelQuad> getQuads(Object state, DirectionView face, long seed);

    default boolean useAmbientOcclusion() {
        return true;
    }

    default boolean isGui3d() {
        return true;
    }

    default boolean usesBlockLight() {
        return true;
    }

    default SpriteView particleSprite() {
        return null;
    }

    default ModelTransform transform() {
        return ModelTransform.IDENTITY;
    }
}
