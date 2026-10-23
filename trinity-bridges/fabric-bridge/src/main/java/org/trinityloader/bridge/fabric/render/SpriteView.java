package org.trinityloader.bridge.fabric.render;

import java.util.Objects;

/**
 * Atlas sprite descriptor: name plus normalized UV bounds.
 */
public record SpriteView(String name, float u0, float v0, float u1, float v1) {
    public SpriteView {
        Objects.requireNonNull(name, "name must not be null");
        if (name.isBlank()) {
            throw new IllegalArgumentException("Sprite name must not be blank");
        }
    }

    public float width() {
        return Math.abs(u1 - u0);
    }

    public float height() {
        return Math.abs(v1 - v0);
    }
}
