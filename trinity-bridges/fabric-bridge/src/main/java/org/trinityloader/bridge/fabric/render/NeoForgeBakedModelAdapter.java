package org.trinityloader.bridge.fabric.render;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Exposes a Fabric baked model to NeoForge's model pipeline, applying the
 * model's FRAPI transform to every quad exactly once.
 */
public final class NeoForgeBakedModelAdapter implements NeoForgeBakedModelView {
    private final FabricBakedModel delegate;

    public NeoForgeBakedModelAdapter(FabricBakedModel delegate) {
        this.delegate = Objects.requireNonNull(delegate, "delegate must not be null");
    }

    @Override
    public List<ModelQuad> getQuads(Object state, DirectionView face, long seed) {
        List<ModelQuad> quads = delegate.getQuads(state, face, seed);
        if (quads == null || quads.isEmpty()) {
            return List.of();
        }
        ModelTransform transform = delegate.transform();
        if (transform == null || transform.isIdentity()) {
            return List.copyOf(quads);
        }
        List<ModelQuad> transformed = new ArrayList<>(quads.size());
        for (ModelQuad quad : quads) {
            transformed.add(transform.apply(quad));
        }
        return List.copyOf(transformed);
    }

    public List<ModelQuad> getQuads(Object state, DirectionView face) {
        return getQuads(state, face, 0L);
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

    public FabricBakedModel unwrap() {
        return delegate;
    }
}
