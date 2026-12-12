package com.iris.aerowaystones;

import net.blay09.mods.waystones.api.Waystone;
import net.blay09.mods.waystones.api.WaystoneTeleportContext;
import net.blay09.mods.waystones.api.event.WaystoneTeleportEvent;
import net.blay09.mods.waystones.block.WaystoneBlockBase;
import net.blay09.mods.waystones.block.entity.WaystoneBlockEntityBase;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Restricts waystones to the player who placed them.
 *
 * <ul>
 *     <li>Right clicking a waystone owned by somebody else is denied (this is the way the waystone
 *     settings / rename screen and the activation are opened).</li>
 *     <li>Breaking a waystone owned by somebody else is denied.</li>
 *     <li>Teleporting to (or from) a waystone owned by somebody else is denied, which also covers
 *     warp scrolls, the inventory button and the waystone selection screen.</li>
 * </ul>
 *
 * <p>Waystones that were not placed by a player (world generation, admin placement) have no owner and
 * stay usable by everyone. Creative mode players are treated as owners, matching Waystones' own
 * permission model.</p>
 */
public final class OwnerGuard {
    private OwnerGuard() {
    }

    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        Level level = event.getLevel();
        if (level.isClientSide()) {
            return;
        }
        Player player = event.getEntity();
        if (player == null) {
            return;
        }
        Waystone waystone = waystoneAt(level, event.getPos());
        if (waystone == null || waystone.isOwner(player)) {
            return;
        }
        event.setCanceled(true);
        player.displayClientMessage(Component.translatable("message.aero_waystones.only_owner_can_use"), true);
    }

    public static void onBlockBreak(BlockEvent.BreakEvent event) {
        LevelAccessor levelAccessor = event.getLevel();
        if (!(levelAccessor instanceof Level level) || level.isClientSide()) {
            return;
        }
        Player player = event.getPlayer();
        if (player == null) {
            return;
        }
        Waystone waystone = waystoneAt(level, event.getPos());
        if (waystone == null || waystone.isOwner(player)) {
            return;
        }
        event.setCanceled(true);
        player.displayClientMessage(Component.translatable("message.aero_waystones.only_owner_can_break"), true);
    }

    public static void onPreTeleport(WaystoneTeleportEvent.Pre event) {
        WaystoneTeleportContext context = event.getContext();
        if (!(context.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        if (isDenied(context.getTargetWaystone(), player) || context.getFromWaystone().map(from -> isDenied(from, player)).orElse(false)) {
            event.setCanceled(true);
            player.displayClientMessage(Component.translatable("message.aero_waystones.only_owner_can_use"), true);
        }
    }

    private static boolean isDenied(@Nullable Waystone waystone, Player player) {
        return waystone != null && waystone.isValid() && !waystone.isOwner(player);
    }

    @Nullable
    private static Waystone waystoneAt(Level level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof WaystoneBlockBase)) {
            return null;
        }
        BlockEntity blockEntity = level.getBlockEntity(pos);
        if (!(blockEntity instanceof WaystoneBlockEntityBase waystoneBlockEntity)) {
            return null;
        }
        Waystone waystone = waystoneBlockEntity.getWaystone();
        return waystone.isValid() ? waystone : null;
    }
}
