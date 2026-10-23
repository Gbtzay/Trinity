package org.trinityloader.bridge.fabric;

import org.junit.jupiter.api.Test;
import org.trinityloader.bridge.fabric.render.DirectionView;
import org.trinityloader.bridge.fabric.render.FabricBakedModel;
import org.trinityloader.bridge.fabric.render.FabricBakedModelAdapter;
import org.trinityloader.bridge.fabric.render.ModelQuad;
import org.trinityloader.bridge.fabric.render.ModelTransform;
import org.trinityloader.bridge.fabric.render.ModelVertex;
import org.trinityloader.bridge.fabric.render.NeoForgeBakedModelAdapter;
import org.trinityloader.bridge.fabric.render.NeoForgeBakedModelView;
import org.trinityloader.bridge.fabric.render.SpriteView;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.offset;

public class FabricRenderBridgeTest {

    private static ModelQuad quadAt(float x, float y, float z) {
        return new ModelQuad(List.of(
            new ModelVertex(x, y, z, 0f, 0f, 0xFFFFFFFF, 0, 0f, 1f, 0f),
            new ModelVertex(x + 1f, y, z, 1f, 0f, 0xFFFFFFFF, 0, 0f, 1f, 0f),
            new ModelVertex(x + 1f, y, z + 1f, 1f, 1f, 0xFFFFFFFF, 0, 0f, 1f, 0f),
            new ModelVertex(x, y, z + 1f, 0f, 1f, 0xFFFFFFFF, 0, 0f, 1f, 0f)
        ), DirectionView.UP, true);
    }

    private static final class TestFabricModel implements FabricBakedModel {
        private final ModelTransform transform;
        private final SpriteView sprite;
        private final boolean ambientOcclusion;
        private final boolean gui3d;

        TestFabricModel(ModelTransform transform, SpriteView sprite, boolean ambientOcclusion, boolean gui3d) {
            this.transform = transform;
            this.sprite = sprite;
            this.ambientOcclusion = ambientOcclusion;
            this.gui3d = gui3d;
        }

        @Override
        public List<ModelQuad> getQuads(Object state, DirectionView face, long seed) {
            if (face == DirectionView.UP) {
                return List.of(quadAt(0f, 0f, 0f));
            }
            if (face == null) {
                return List.of(quadAt(0f, 1f, 0f));
            }
            return List.of();
        }

        @Override
        public boolean useAmbientOcclusion() {
            return ambientOcclusion;
        }

        @Override
        public boolean isGui3d() {
            return gui3d;
        }

        @Override
        public SpriteView particleSprite() {
            return sprite;
        }

        @Override
        public ModelTransform transform() {
            return transform;
        }
    }

    @Test
    void testQuadSelectionByFaceAndNullFace() {
        NeoForgeBakedModelAdapter adapter = new NeoForgeBakedModelAdapter(
            new TestFabricModel(ModelTransform.IDENTITY, null, true, true));

        assertThat(adapter.getQuads("state", DirectionView.UP, 0L)).hasSize(1);
        assertThat(adapter.getQuads("state", DirectionView.DOWN, 0L)).isEmpty();
        assertThat(adapter.getQuads("state", null, 0L)).hasSize(1);
        assertThat(adapter.getQuads("state", null, 0L).get(0).vertex(0).y()).isEqualTo(1f);
    }

    @Test
    void testTranslationIsApplied() {
        ModelTransform transform = ModelTransform.translation(1f, 2f, 3f);
        NeoForgeBakedModelAdapter adapter = new NeoForgeBakedModelAdapter(
            new TestFabricModel(transform, null, true, true));

        ModelVertex vertex = adapter.getQuads("state", DirectionView.UP, 0L).get(0).vertex(0);

        assertThat(vertex.x()).isCloseTo(1f, offset(0.0001f));
        assertThat(vertex.y()).isCloseTo(2f, offset(0.0001f));
        assertThat(vertex.z()).isCloseTo(3f, offset(0.0001f));
    }

    @Test
    void testRotationUpdatesPositionAndNormal() {
        ModelTransform transform = ModelTransform.rotation(0f, 90f, 0f);
        ModelQuad source = new ModelQuad(List.of(
            new ModelVertex(1f, 0f, 0f, 0f, 0f, 0xFFFFFFFF, 0, 0f, 0f, 1f),
            new ModelVertex(1f, 0f, 0f, 1f, 0f, 0xFFFFFFFF, 0, 0f, 0f, 1f),
            new ModelVertex(1f, 0f, 0f, 1f, 1f, 0xFFFFFFFF, 0, 0f, 0f, 1f),
            new ModelVertex(1f, 0f, 0f, 0f, 1f, 0xFFFFFFFF, 0, 0f, 0f, 1f)
        ), null, true);

        ModelQuad rotated = transform.apply(source);
        ModelVertex vertex = rotated.vertex(0);

        assertThat(vertex.x()).isCloseTo(0f, offset(0.0001f));
        assertThat(vertex.z()).isCloseTo(-1f, offset(0.0001f));
        assertThat(vertex.normalX()).isCloseTo(1f, offset(0.0001f));
        assertThat(vertex.normalZ()).isCloseTo(0f, offset(0.0001f));
    }

    @Test
    void testScaleAndPivotOrder() {
        ModelTransform transform = new ModelTransform(
            0f, 0f, 0f,
            10f, 0f, 0f,
            2f, 2f, 2f);

        ModelVertex vertex = transform.apply(ModelVertex.of(1f, 1f, 1f, 0f, 0f));

        assertThat(vertex.x()).isCloseTo(12f, offset(0.0001f));
        assertThat(vertex.y()).isCloseTo(2f, offset(0.0001f));
        assertThat(vertex.z()).isCloseTo(2f, offset(0.0001f));
    }

    @Test
    void testFlagsAndParticleSpritePassThrough() {
        SpriteView sprite = new SpriteView("demo:block/side", 0.1f, 0.2f, 0.3f, 0.4f);
        NeoForgeBakedModelAdapter adapter = new NeoForgeBakedModelAdapter(
            new TestFabricModel(ModelTransform.IDENTITY, sprite, false, false));

        assertThat(adapter.useAmbientOcclusion()).isFalse();
        assertThat(adapter.isGui3d()).isFalse();
        assertThat(adapter.particleSprite()).isEqualTo(sprite);
        assertThat(sprite.width()).isCloseTo(0.2f, offset(0.0001f));
        assertThat(sprite.height()).isCloseTo(0.2f, offset(0.0001f));
    }

    @Test
    void testNeoForgeModelIsUsableThroughFabricContract() {
        NeoForgeBakedModelView neoModel = new NeoForgeBakedModelView() {
            @Override
            public List<ModelQuad> getQuads(Object state, DirectionView face, long seed) {
                return face == DirectionView.UP ? List.of(quadAt(0f, 0f, 0f)) : List.of();
            }

            @Override
            public boolean useAmbientOcclusion() {
                return true;
            }

            @Override
            public boolean isGui3d() {
                return true;
            }

            @Override
            public boolean usesBlockLight() {
                return false;
            }

            @Override
            public SpriteView particleSprite() {
                return null;
            }
        };

        FabricBakedModelAdapter adapter = new FabricBakedModelAdapter(neoModel);

        assertThat(adapter.getQuads("state", DirectionView.UP, 0L)).hasSize(1);
        assertThat(adapter.getQuads("state", DirectionView.NORTH, 0L)).isEmpty();
        assertThat(adapter.usesBlockLight()).isFalse();
        assertThat(adapter.unwrap()).isSameAs(neoModel);
    }

    @Test
    void testQuadIsImmutableAndRequiresFourVertices() {
        List<ModelVertex> mutable = new ArrayList<>();
        mutable.add(ModelVertex.of(0f, 0f, 0f, 0f, 0f));
        mutable.add(ModelVertex.of(1f, 0f, 0f, 1f, 0f));
        mutable.add(ModelVertex.of(1f, 0f, 1f, 1f, 1f));
        mutable.add(ModelVertex.of(0f, 0f, 1f, 0f, 1f));

        ModelQuad quad = new ModelQuad(mutable, null, true);
        mutable.clear();

        assertThat(quad.vertices()).hasSize(4);
        assertThatThrownBy(() -> new ModelQuad(List.of(ModelVertex.of(0f, 0f, 0f, 0f, 0f)), null, true))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("4 vertices");
    }

    @Test
    void testTransformNullSafetyAndIdentity() {
        assertThat(ModelTransform.IDENTITY.isIdentity()).isTrue();
        assertThat(ModelTransform.IDENTITY.apply((ModelQuad) null)).isNull();
        assertThat(ModelTransform.IDENTITY.apply((ModelVertex) null)).isNull();
    }

    @Test
    void testNullValidation() {
        assertThatThrownBy(() -> new NeoForgeBakedModelAdapter(null))
            .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new FabricBakedModelAdapter(null))
            .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new SpriteView(" ", 0f, 0f, 1f, 1f))
            .isInstanceOf(IllegalArgumentException.class);
    }
}
