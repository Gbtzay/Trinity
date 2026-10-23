package org.trinityloader.bridge.fabric.render;

import java.util.List;

/**
 * NeoForge-facing baked model view. Mirrors the queries NeoForge's model
 * pipeline performs against a baked model.
 */
public interface NeoForgeBakedModelView {
    List<ModelQuad> getQuads(Object state, DirectionView face, long seed);

    boolean useAmbientOcclusion();

    boolean isGui3d();

    boolean usesBlockLight();

    SpriteView particleSprite();
}
