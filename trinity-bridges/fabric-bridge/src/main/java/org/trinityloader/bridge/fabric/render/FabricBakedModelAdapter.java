package org.trinityloader.bridge.fabric.render;

import java.util.List;
import java.util.Objects;

/**
 * Exposes a NeoForge baked model to Fabric's FRAPI consumers without altering
 * its quads or transform.
 */
public final class FabricBakedModelAdapter implements FabricBakedModel {
    private final NeoForgeBakedModelView delegate;

    public FabricBakedModelAdapter(NeoForgeBakedModelView delegate) {
        this.delegate = Objects.requireNonNull(delegate, "delegate must not be null");
    }

    @Override
    public List<ModelQuad> getQuads(Object state, DirectionView face, long seed) {
        List<ModelQuad> quads = delegate.getQuads(state, face, seed);
        return quads == null ? List.of() : List.copyOf(quads);
    }

    @Override
    public boolean useAmbientOcclusion() {
        return delegate.useAmbientOcclusion();
    }

    @Override
    public boolean isGui3d() {
        return delegate.isGui3d();
    }

    @Override
    public boolean usesBlockLight() {
        return delegate.usesBlockLight();
    }

    @Override
    public SpriteView particleSprite() {
        return delegate.particleSprite();
    }

    public NeoForgeBakedModelView unwrap() {
        return delegate;
    }
}
