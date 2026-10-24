package net.fabricmc.fabric.api.object.builder.v1.block;

import java.util.function.ToIntFunction;

import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Trinity shim of Fabric API's {@code FabricBlockSettings}, extending the
 * vanilla settings class like the original. The private vanilla constructor is
 * widened through Trinity's AccessTransformer (applied at compile time by MDG
 * and at runtime by FML), mirroring Fabric API's access widener.
 */
public class FabricBlockSettings extends BlockBehaviour.Properties {
    protected FabricBlockSettings() {
        super();
    }

    public static FabricBlockSettings of() {
        return new FabricBlockSettings();
    }

    public static FabricBlockSettings create() {
        return of();
    }

    public FabricBlockSettings noCollission() {
        super.noCollission();
        return this;
    }

    public FabricBlockSettings luminance(ToIntFunction<BlockState> luminance) {
        super.lightLevel(luminance);
        return this;
    }

    public FabricBlockSettings strength(float hardness, float blastResistance) {
        super.strength(hardness, blastResistance);
        return this;
    }

    public FabricBlockSettings strength(float strength) {
        super.strength(strength);
        return this;
    }

    public FabricBlockSettings requiresTool() {
        super.requiresCorrectToolForDrops();
        return this;
    }

    public FabricBlockSettings sounds(SoundType soundType) {
        super.sound(soundType);
        return this;
    }
}
