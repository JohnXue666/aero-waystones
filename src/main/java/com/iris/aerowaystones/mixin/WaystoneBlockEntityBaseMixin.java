package com.iris.aerowaystones.mixin;

import com.iris.aerowaystones.StructureSync;
import net.blay09.mods.waystones.block.entity.WaystoneBlockEntityBase;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Registers a waystone as soon as its chunk is loaded (for example after a server restart or after a
 * structure was unloaded and loaded again), so the structure list is complete without the player
 * having to touch the waystone again.
 */
@Mixin(WaystoneBlockEntityBase.class)
public abstract class WaystoneBlockEntityBaseMixin {
    @Inject(method = "onLoad", at = @At("TAIL"))
    private void aerowaystones$onLoad(CallbackInfo callbackInfo) {
        WaystoneBlockEntityBase blockEntity = (WaystoneBlockEntityBase) (Object) this;
        Level level = blockEntity.getLevel();
        if (!(level instanceof ServerLevel serverLevel)) {
            return;
        }
        StructureSync.onWaystoneBlockLoaded(serverLevel, blockEntity.getWaystone());
    }
}
