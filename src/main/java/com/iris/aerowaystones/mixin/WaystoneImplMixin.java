package com.iris.aerowaystones.mixin;

import com.iris.aerowaystones.StructureSync;
import net.blay09.mods.waystones.core.WaystoneImpl;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Observes waystone renames. Every vanilla Waystones rename path ends in
 * {@code WaystoneImpl#setName(Component)} (the edit screen, the settings screen, commands, ...),
 * which makes this the single reliable hook.
 */
@Mixin(WaystoneImpl.class)
public abstract class WaystoneImplMixin {
    @Inject(method = "setName(Lnet/minecraft/network/chat/Component;)V", at = @At("HEAD"))
    private void aerowaystones$beforeSetName(Component name, CallbackInfo callbackInfo) {
        StructureSync.rememberWaystoneName((WaystoneImpl) (Object) this);
    }

    @Inject(method = "setName(Lnet/minecraft/network/chat/Component;)V", at = @At("TAIL"))
    private void aerowaystones$afterSetName(Component name, CallbackInfo callbackInfo) {
        StructureSync.afterWaystoneSetName((WaystoneImpl) (Object) this);
    }
}
