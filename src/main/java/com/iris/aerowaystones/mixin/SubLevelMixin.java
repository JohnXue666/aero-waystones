package com.iris.aerowaystones.mixin;

import com.iris.aerowaystones.StructureSync;
import dev.ryanhcode.sable.sublevel.SubLevel;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Observes the name of an Aeronautics structure (a Sable sub-level) being changed, no matter whether
 * it was changed through a Simulated nameplate, a command, the ComputerCraft peripheral or anything
 * else, and forwards the new name to the waystones placed on that structure.
 */
@Mixin(SubLevel.class)
public abstract class SubLevelMixin {
    @Inject(method = "setName(Ljava/lang/String;)V", at = @At("TAIL"))
    private void aerowaystones$onSetName(@Nullable String name, CallbackInfo callbackInfo) {
        StructureSync.onSubLevelNameChanged((SubLevel) (Object) this, name);
    }
}
