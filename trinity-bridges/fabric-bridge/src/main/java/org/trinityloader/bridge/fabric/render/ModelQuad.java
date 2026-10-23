package org.trinityloader.bridge.fabric.render;

import java.util.List;
import java.util.Objects;

/**
 * A baked quad with exactly four vertices and an optional cull face.
 */
public record ModelQuad(List<ModelVertex> vertices, DirectionView face, boolean shaded) {
    public ModelQuad {
        Objects.requireNonNull(vertices, "vertices must not be null");
        if (vertices.size() != 4) {
            throw new IllegalArgumentException("A model quad requires exactly 4 vertices, got " + vertices.size());
        }
        vertices = List.copyOf(vertices);
    }

    public static ModelQuad of(ModelVertex... vertices) {
        Objects.requireNonNull(vertices, "vertices must not be null");
        return new ModelQuad(List.of(vertices), null, true);
    }

    public ModelQuad withFace(DirectionView face) {
        return new ModelQuad(vertices, face, shaded);
    }

    public ModelVertex vertex(int index) {
        return vertices.get(index);
    }
}
