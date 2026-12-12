package com.iris.aerowaystones.mixin;

import net.createmod.catnip.render.StitchedSprite;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Makes Catnip's global sprite registry thread safe.
 *
 * <p>Create addons are constructed in parallel by FML. Several of them create connected-texture
 * sprites during construction, which ends up in {@code StitchedSprite.ALL}, a plain {@link java.util.HashMap}.
 * Two threads doing that at the same time throws {@code ConcurrentModificationException} and the whole
 * mod loading fails ("Failed to wait for future Mod Construction"). Whether that happens depends on the
 * exact thread scheduling, so adding any mod to a pack can surface it.</p>
 *
 * <p>This patch serialises the map access and stores synchronized lists, which fixes the root cause
 * instead of relying on a lucky loading order. It is a no-op when Create/Ponder is not installed.</p>
 */
@Mixin(StitchedSprite.class)
public abstract class StitchedSpriteMixin {
    @Redirect(
            method = "<init>(Lnet/minecraft/resources/ResourceLocation;Lnet/minecraft/resources/ResourceLocation;)V",
            at = @At(
                    value = "INVOKE",
                    target = "Ljava/util/Map;computeIfAbsent(Ljava/lang/Object;Ljava/util/function/Function;)Ljava/lang/Object;"
            ),
            require = 1
    )
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object aerowaystones$threadSafeSpriteList(Map map, Object key, Function mapping) {
        synchronized (map) {
            Object existing = map.get(key);
            if (existing != null) {
                return existing;
            }
            List list = Collections.synchronizedList(new ArrayList());
            map.put(key, list);
            return list;
        }
    }
}
