package net.fabricmc.fabric.api.item.v1;

import net.minecraft.world.item.Item;

/**
 * Trinity shim of Fabric API's {@code FabricItemSettings}. Note: Fabric API
 * removed this class in the 1.21.1 line (mods now use {@code Item.Properties}
 * directly); it is provided for mods still compiled against it. Only chained
 * methods whose vanilla counterparts keep the Properties return type need
 * covariant overrides - others already return the shim type via inheritance.
 */
public class FabricItemSettings extends Item.Properties {
    @Override
    public FabricItemSettings stacksTo(int maxCount) {
        super.stacksTo(maxCount);
        return this;
    }

    @Override
    public FabricItemSettings durability(int durability) {
        super.durability(durability);
        return this;
    }

    @Override
    public FabricItemSettings fireResistant() {
        super.fireResistant();
        return this;
    }
}
