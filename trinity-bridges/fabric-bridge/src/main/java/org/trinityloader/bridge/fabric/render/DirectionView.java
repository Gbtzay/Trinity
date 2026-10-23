package org.trinityloader.bridge.fabric.render;

/**
 * Face selector for model quads. A {@code null} face means "unculled/general"
 * quads, matching Fabric's model API.
 */
public enum DirectionView {
    DOWN,
    UP,
    NORTH,
    SOUTH,
    WEST,
    EAST
}
