package org.trinityloader.testmod.neo.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Control experiment for the P2 probe: a javac-compiled mixin (no ASM
 * generation, no remapping) applying to the same target. If this also fails to
 * apply, the failure is in the host mixin environment, not Trinity.
 */
@Mixin(net.minecraft.world.item.ItemStack.class)
public abstract class ItemStackCountMixin {
    @Inject(method = "getCount", at = @At("HEAD"))
    private void trinity$onGetCount(CallbackInfoReturnable<Integer> cir) {
        // No body needed: successful application is observable via Mixins.getMixinsForClass.
    }
}
