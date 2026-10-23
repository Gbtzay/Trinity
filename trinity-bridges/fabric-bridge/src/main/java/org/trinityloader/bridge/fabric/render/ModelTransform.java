package org.trinityloader.bridge.fabric.render;

import java.util.ArrayList;
import java.util.List;

/**
 * Affine transform applied to baked quads. Order is: scale, rotate X, rotate Y,
 * rotate Z, then translate. Normals are rotated but never scaled or translated.
 */
public record ModelTransform(
    float rotationX,
    float rotationY,
    float rotationZ,
    float translationX,
    float translationY,
    float translationZ,
    float scaleX,
    float scaleY,
    float scaleZ
) {
    public static final ModelTransform IDENTITY =
        new ModelTransform(0f, 0f, 0f, 0f, 0f, 0f, 1f, 1f, 1f);

    public static ModelTransform translation(float x, float y, float z) {
        return new ModelTransform(0f, 0f, 0f, x, y, z, 1f, 1f, 1f);
    }

    public static ModelTransform scale(float x, float y, float z) {
        return new ModelTransform(0f, 0f, 0f, 0f, 0f, 0f, x, y, z);
    }

    public static ModelTransform rotation(float x, float y, float z) {
        return new ModelTransform(x, y, z, 0f, 0f, 0f, 1f, 1f, 1f);
    }

    public ModelQuad apply(ModelQuad quad) {
        if (quad == null) {
            return null;
        }
        List<ModelVertex> transformed = new ArrayList<>(quad.vertices().size());
        for (ModelVertex vertex : quad.vertices()) {
            transformed.add(apply(vertex));
        }
        return new ModelQuad(transformed, quad.face(), quad.shaded());
    }

    public ModelVertex apply(ModelVertex vertex) {
        if (vertex == null) {
            return null;
        }

        float x = vertex.x() * scaleX;
        float y = vertex.y() * scaleY;
        float z = vertex.z() * scaleZ;

        double rx = Math.toRadians(rotationX);
        float cosX = (float) Math.cos(rx);
        float sinX = (float) Math.sin(rx);
        float y1 = y * cosX - z * sinX;
        float z1 = y * sinX + z * cosX;
        y = y1;
        z = z1;

        double ry = Math.toRadians(rotationY);
        float cosY = (float) Math.cos(ry);
        float sinY = (float) Math.sin(ry);
        float x1 = x * cosY + z * sinY;
        float z2 = -x * sinY + z * cosY;
        x = x1;
        z = z2;

        double rz = Math.toRadians(rotationZ);
        float cosZ = (float) Math.cos(rz);
        float sinZ = (float) Math.sin(rz);
        float x2 = x * cosZ - y * sinZ;
        float y2 = x * sinZ + y * cosZ;
        x = x2;
        y = y2;

        float nx = vertex.normalX();
        float ny = vertex.normalY();
        float nz = vertex.normalZ();

        float ny1 = ny * cosX - nz * sinX;
        float nz1 = ny * sinX + nz * cosX;
        ny = ny1;
        nz = nz1;

        float nx1 = nx * cosY + nz * sinY;
        float nz2 = -nx * sinY + nz * cosY;
        nx = nx1;
        nz = nz2;

        float nx2 = nx * cosZ - ny * sinZ;
        float ny2 = nx * sinZ + ny * cosZ;
        nx = nx2;
        ny = ny2;

        float length = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (length > 1.0e-6f) {
            nx /= length;
            ny /= length;
            nz /= length;
        } else {
            nx = vertex.normalX();
            ny = vertex.normalY();
            nz = vertex.normalZ();
        }

        return new ModelVertex(
            x + translationX,
            y + translationY,
            z + translationZ,
            vertex.u(),
            vertex.v(),
            vertex.color(),
            vertex.light(),
            nx,
            ny,
            nz);
    }

    public boolean isIdentity() {
        return this.equals(IDENTITY);
    }
}
