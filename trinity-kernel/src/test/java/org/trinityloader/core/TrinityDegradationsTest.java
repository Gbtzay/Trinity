package org.trinityloader.core;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.NoSuchElementException;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TrinityDegradationsTest {

    @BeforeEach
    void setUp() {
        TrinityDegradations.reset();
    }

    @Test
    void separatesOptionalIntegrationAbsencesFromCoreDegradations() {
        TrinityDegradations.record(
            "mixin-target squeek/appleskin/mixin/JEIRenderHelperMixin -> mezz/jei/fabric/platform/RenderHelper",
            new NoSuchElementException("mixin target class not present: mezz/jei/fabric/platform/RenderHelper")
        );
        TrinityDegradations.record(
            "entrypoint squeek.appleskin.AppleSkin.onInitializeClient",
            new ClassNotFoundException("me.shedaniel.autoconfig.ConfigData")
        );
        TrinityDegradations.record(
            "entrypoint net.fabricmc.fabric.impl.attachment.sync.AttachmentSync.onInitialize",
            new UnsupportedOperationException("Implemented via mixin")
        );

        assertEquals(1, TrinityDegradations.count());
        assertEquals(2, TrinityDegradations.optionalCount());
    }
}
