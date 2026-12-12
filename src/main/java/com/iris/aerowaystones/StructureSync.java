package com.iris.aerowaystones;

import dev.ryanhcode.sable.companion.SableCompanion;
import dev.ryanhcode.sable.companion.SubLevelAccess;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.blay09.mods.balm.api.Balm;
import net.blay09.mods.waystones.api.MutableWaystone;
import net.blay09.mods.waystones.api.Waystone;
import net.blay09.mods.waystones.core.WaystoneImpl;
import net.blay09.mods.waystones.core.WaystoneManagerImpl;
import net.blay09.mods.waystones.core.WaystoneSyncManager;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Server side synchronisation between waystones and Aeronautics structures (Sable sub-levels).
 *
 * <p>Naming rules:</p>
 * <ul>
 *     <li>A waystone placed on a structure adopts the structure name if the structure already has one.</li>
 *     <li>Otherwise the waystone name becomes the structure name (first naming wins).</li>
 *     <li>After that, renaming either side renames the other side as well.</li>
 *     <li>A waystone rename that happens while its structure is unloaded is remembered and applied to
 *     the structure as soon as it loads again.</li>
 * </ul>
 *
 * <p>All entry points are guarded by {@link #reconciling} so that the recursive setters
 * ({@code WaystoneImpl#setName} and {@code SubLevel#setName}) cannot loop.</p>
 */
public final class StructureSync {
    /** Name of the waystone before its current {@code setName} call, used to detect real renames. */
    private static final ThreadLocal<String> PREVIOUS_WAYSTONE_NAME = new ThreadLocal<>();

    private static boolean reconciling = false;

    @Nullable
    private static WaystoneManagerImpl manager;

    private StructureSync() {
    }

    public static void setManager(@Nullable WaystoneManagerImpl waystoneManager) {
        manager = waystoneManager;
    }

    @Nullable
    public static WaystoneManagerImpl manager() {
        return manager;
    }

    public static String clean(@Nullable String value) {
        return value == null ? "" : value.trim();
    }

    // ------------------------------------------------------------------
    // entry points
    // ------------------------------------------------------------------

    /** Called when a waystone block is placed (Waystones fired its initialized event). */
    public static void onWaystoneAppeared(Waystone waystone, boolean notify) {
        MinecraftServer server = Balm.getHooks().getServer();
        if (server == null || !server.isSameThread() || reconciling) {
            return;
        }
        reconciling = true;
        try {
            syncAppeared(server, waystone, notify);
        } catch (Throwable t) {
            AeroWaystones.LOGGER.error("Failed to sync waystone {} with its structure", waystone.getWaystoneUid(), t);
        } finally {
            reconciling = false;
        }
        StructureRegistry.get().saveIfDirty();
    }

    /** Called from the {@code WaystoneImpl#setName} mixin (head) to remember the previous name. */
    public static void rememberWaystoneName(WaystoneImpl waystone) {
        PREVIOUS_WAYSTONE_NAME.set(clean(waystone.getName().getString()));
    }

    /** Called from the {@code WaystoneImpl#setName} mixin (tail). */
    public static void afterWaystoneSetName(WaystoneImpl waystone) {
        String previous = PREVIOUS_WAYSTONE_NAME.get();
        PREVIOUS_WAYSTONE_NAME.remove();
        if (previous == null) {
            return;
        }
        // Internal name copies (for example WaystoneManagerImpl#updateWaystone copying the name of the
        // passed instance onto the stored one) must not be treated as a rename.
        if (previous.equals(clean(waystone.getName().getString()))) {
            return;
        }
        onWaystoneNameChanged(waystone);
    }

    private static void onWaystoneNameChanged(WaystoneImpl waystone) {
        MinecraftServer server = Balm.getHooks().getServer();
        if (server == null || !server.isSameThread()) {
            return;
        }
        WaystoneManagerImpl waystoneManager = manager;
        if (waystoneManager == null) {
            // Waystone database not loaded yet, or this is the client side copy.
            return;
        }
        Waystone stored;
        try {
            stored = waystoneManager.getWaystoneById(waystone.getWaystoneUid()).orElse(null);
        } catch (Throwable t) {
            return;
        }
        // Only react to the instance that is actually stored on the server.
        if (stored != waystone || reconciling) {
            return;
        }
        reconciling = true;
        try {
            syncRenamed(server, stored);
        } catch (Throwable t) {
            AeroWaystones.LOGGER.error("Failed to sync rename of waystone {}", waystone.getWaystoneUid(), t);
        } finally {
            reconciling = false;
        }
        StructureRegistry.get().saveIfDirty();
    }

    /** Called from the {@code SubLevel#setName} mixin: an Aeronautics structure was renamed. */
    public static void onSubLevelNameChanged(SubLevel subLevel, @Nullable String newName) {
        if (reconciling || !(subLevel.getLevel() instanceof ServerLevel serverLevel)) {
            return;
        }
        MinecraftServer server = serverLevel.getServer();
        if (server == null) {
            return;
        }
        reconciling = true;
        try {
            syncStructureName(server, serverLevel, subLevel, newName);
        } catch (Throwable t) {
            AeroWaystones.LOGGER.error("Failed to sync rename of structure {}", subLevel.getUniqueId(), t);
        } finally {
            reconciling = false;
        }
        StructureRegistry.get().saveIfDirty();
    }

    /** Called from the {@code WaystoneBlockEntityBase#onLoad} mixin. */
    public static void onWaystoneBlockLoaded(ServerLevel level, Waystone waystone) {
        MinecraftServer server = level.getServer();
        if (server == null) {
            return;
        }
        if (!server.isSameThread()) {
            server.execute(() -> onWaystoneAppeared(waystone, false));
            return;
        }
        onWaystoneAppeared(waystone, false);
    }

    /** Full rescan, used when the server finished starting. */
    public static void reconcileAll(MinecraftServer server) {
        WaystoneManagerImpl waystoneManager = manager;
        if (waystoneManager == null) {
            return;
        }
        List<Waystone> all;
        try {
            all = waystoneManager.getWaystones().toList();
        } catch (Throwable t) {
            AeroWaystones.LOGGER.error("Failed to list waystones for structure reconciliation", t);
            return;
        }
        reconciling = true;
        try {
            for (Waystone waystone : all) {
                try {
                    syncAppeared(server, waystone, false);
                } catch (Throwable t) {
                    AeroWaystones.LOGGER.error("Failed to reconcile waystone {}", waystone.getWaystoneUid(), t);
                }
            }
        } finally {
            reconciling = false;
        }
        StructureRegistry.get().saveIfDirty();
    }

    // ------------------------------------------------------------------
    // internals
    // ------------------------------------------------------------------

    private static void syncAppeared(MinecraftServer server, Waystone waystone, boolean notify) {
        SubLevel structure = findStructure(server, waystone);
        if (structure == null) {
            return;
        }
        StructureRegistry registry = StructureRegistry.get();
        String structureName = clean(structure.getName());
        String waystoneName = clean(waystone.getName().getString());

        // A rename performed while the structure was unloaded takes priority over the stored name.
        String pending = registry.pendingWaystoneName(waystone.getWaystoneUid());
        if (pending != null && !pending.isEmpty() && !pending.equals(structureName)) {
            structure.setName(pending);
            applyNameToWaystones(server, structure, pending);
            registry.register(structure, waystone, pending);
            if (notify) {
                notifyOwner(server, waystone, structure, pending, StructureRegistry.Change.UPDATED);
            }
            return;
        }

        StructureRegistry.Change change;
        if (!structureName.isEmpty() && !waystoneName.equals(structureName)) {
            // the structure already has a name -> the waystone follows it
            setWaystoneName(server, waystone, structureName);
        } else if (structureName.isEmpty() && !waystoneName.isEmpty()) {
            // the waystone already has a name -> the structure takes it over
            structure.setName(waystoneName);
            applyNameToWaystones(server, structure, waystoneName);
            structureName = waystoneName;
        }
        change = registry.register(structure, waystone, structureName);
        if (notify) {
            if (structureName.isEmpty()) {
                notifyWaystoneOwner(waystone, Component.translatable("message.aero_waystones.name_structure_hint"));
            } else {
                notifyOwner(server, waystone, structure, structureName, change);
            }
        }
    }

    private static void syncRenamed(MinecraftServer server, Waystone waystone) {
        SubLevel structure = findStructure(server, waystone);
        String waystoneName = clean(waystone.getName().getString());
        StructureRegistry registry = StructureRegistry.get();
        if (structure == null) {
            // Structure currently unloaded: remember the new name, it is applied when it loads again.
            registry.noteUnloadedWaystoneName(waystone);
            return;
        }
        String structureName = clean(structure.getName());
        if (!waystoneName.isEmpty() && !waystoneName.equals(structureName)) {
            structure.setName(waystoneName);
            applyNameToWaystones(server, structure, waystoneName);
            structureName = waystoneName;
        } else if (waystoneName.isEmpty() && !structureName.isEmpty()) {
            setWaystoneName(server, waystone, structureName);
        }
        StructureRegistry.Change change = registry.register(structure, waystone, structureName);
        notifyOwner(server, waystone, structure, structureName, change);
    }

    private static void syncStructureName(MinecraftServer server, ServerLevel level, SubLevel structure, @Nullable String newName) {
        String effective = clean(newName);
        if (effective.isEmpty()) {
            return;
        }
        StructureRegistry registry = StructureRegistry.get();
        List<Waystone> waystones = waystonesOn(server, level, structure);

        // A waystone renamed while this structure was unloaded wins over the stored structure name.
        for (Waystone waystone : waystones) {
            String pending = registry.pendingWaystoneName(waystone.getWaystoneUid());
            if (pending != null && !pending.isEmpty() && !pending.equals(effective)) {
                effective = pending;
                structure.setName(effective);
                break;
            }
        }

        for (Waystone waystone : waystones) {
            if (!clean(waystone.getName().getString()).equals(effective)) {
                setWaystoneName(server, waystone, effective);
            }
            registry.register(structure, waystone, effective);
        }
    }

    private static void applyNameToWaystones(MinecraftServer server, SubLevel structure, String name) {
        if (!(structure.getLevel() instanceof ServerLevel level)) {
            return;
        }
        for (Waystone waystone : waystonesOn(server, level, structure)) {
            setWaystoneName(server, waystone, name);
            StructureRegistry.get().register(structure, waystone, name);
        }
    }

    @Nullable
    public static SubLevel findStructure(MinecraftServer server, Waystone waystone) {
        if (!waystone.isValid() || waystone.isTransient()) {
            return null;
        }
        ServerLevel level = server.getLevel(waystone.getDimension());
        if (level == null) {
            return null;
        }
        return findStructureAt(level, waystone.getPos());
    }

    @Nullable
    private static SubLevel findStructureAt(ServerLevel level, BlockPos pos) {
        SubLevelAccess access = SableCompanion.INSTANCE.getContaining(level, pos);
        return access instanceof SubLevel subLevel ? subLevel : null;
    }

    private static List<Waystone> waystonesOn(MinecraftServer server, ServerLevel level, SubLevel structure) {
        List<Waystone> result = new ArrayList<>();
        WaystoneManagerImpl waystoneManager = manager;
        if (waystoneManager == null) {
            return result;
        }
        UUID code = structure.getUniqueId();
        for (Waystone waystone : waystoneManager.getWaystones().toList()) {
            if (!waystone.isValid() || waystone.isTransient()) {
                continue;
            }
            if (!level.dimension().equals(waystone.getDimension())) {
                continue;
            }
            SubLevel found = findStructureAt(level, waystone.getPos());
            if (found != null && code.equals(found.getUniqueId())) {
                result.add(waystone);
            }
        }
        return result;
    }

    private static void setWaystoneName(MinecraftServer server, Waystone waystone, String name) {
        if (!(waystone instanceof MutableWaystone mutableWaystone)) {
            return;
        }
        if (clean(waystone.getName().getString()).equals(name)) {
            return;
        }
        mutableWaystone.setName(Component.literal(name));
        WaystoneManagerImpl waystoneManager = manager;
        if (waystoneManager != null) {
            waystoneManager.updateWaystone(waystone);
        }
        WaystoneSyncManager.sendWaystoneUpdateToAll(server, waystone);
    }

    private static void notifyOwner(MinecraftServer server, Waystone waystone, SubLevel structure,
                                    String structureName, StructureRegistry.Change change) {
        if (change == StructureRegistry.Change.NONE || structureName.isEmpty()) {
            return;
        }
        UUID owner = waystone.getOwnerUid();
        ServerPlayer player = owner != null ? server.getPlayerList().getPlayer(owner) : null;
        if (player == null) {
            return;
        }
        player.displayClientMessage(Component.translatable("message.aero_waystones.structure_registered",
                structureName, structure.getUniqueId().toString()), false);
    }

    private static void notifyWaystoneOwner(Waystone waystone, Component message) {
        MinecraftServer server = Balm.getHooks().getServer();
        if (server == null) {
            return;
        }
        UUID owner = waystone.getOwnerUid();
        ServerPlayer player = owner != null ? server.getPlayerList().getPlayer(owner) : null;
        if (player != null) {
            player.displayClientMessage(message, true);
        }
    }
}
