package com.iris.aerowaystones;

import com.mojang.logging.LogUtils;
import net.blay09.mods.balm.api.Balm;
import net.blay09.mods.waystones.api.event.WaystoneInitializedEvent;
import net.blay09.mods.waystones.api.event.WaystoneRemovedEvent;
import net.blay09.mods.waystones.api.event.WaystoneTeleportEvent;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import org.slf4j.Logger;

/**
 * Bridge between Waystones and Create Aeronautics (Sable sub-levels).
 *
 * <ul>
 *     <li>Waystone names follow the name of the Aeronautics structure they are placed on. Renaming a
 *     waystone (shift + right-click, the regular waystone edit screen) renames the structure too.</li>
 *     <li>Waystones can only be used (and broken) by the player who placed them.</li>
 *     <li>Whenever a waystone on a structure is placed or renamed, the structure is registered in a
 *     JSON list file containing the structure name and its Aeronautics structure code (the Sable
 *     sub-level UUID).</li>
 * </ul>
 */
@Mod(AeroWaystones.MOD_ID)
public final class AeroWaystones {
    public static final String MOD_ID = "aero_waystones";
    public static final Logger LOGGER = LogUtils.getLogger();

    public AeroWaystones(IEventBus modEventBus, ModContainer modContainer) {
        // Balm events (fired by Waystones)
        Balm.getEvents().onEvent(WaystoneInitializedEvent.class,
                event -> StructureSync.onWaystoneAppeared(event.getWaystone(), true));
        Balm.getEvents().onEvent(WaystoneRemovedEvent.class,
                event -> StructureRegistry.get().onWaystoneRemoved(event.getWaystone()));
        Balm.getEvents().onEvent(WaystoneTeleportEvent.Pre.class, OwnerGuard::onPreTeleport);

        // NeoForge events
        NeoForge.EVENT_BUS.addListener(OwnerGuard::onRightClickBlock);
        NeoForge.EVENT_BUS.addListener(OwnerGuard::onBlockBreak);
        NeoForge.EVENT_BUS.addListener(AeroWaystones::onServerStarted);
        NeoForge.EVENT_BUS.addListener(AeroWaystones::onServerStopping);
    }

    private static void onServerStarted(ServerStartedEvent event) {
        StructureRegistry.get().onServerStarted(event.getServer());
    }

    private static void onServerStopping(ServerStoppingEvent event) {
        StructureRegistry.get().onServerStopping();
    }
}
