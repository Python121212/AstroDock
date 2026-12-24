package com.python121212.astrodock.space;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import org.joml.Vector3d;

import com.python121212.astrodock.AstroDock;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Launch / return transitions between the overworld and the space
 * dimension.
 *
 * <p>Fly a (physicalized) ship &mdash; or just yourself &mdash; up to
 * Y {@value SpaceDimensions#LAUNCH_Y} in the overworld and it is
 * carried into space; dip below Y {@value SpaceDimensions#RETURN_Y}
 * in space and it comes back down. When a ship is involved, the
 * whole sub-level is warped with the Dimensional Sable addon if it
 * is installed (its {@code dev.egg.SubLevelWarper} API is called
 * reflectively, so AstroDock works without it too); otherwise only
 * the player moves and a hint is shown.</p>
 */
public final class SpaceEvents {
    private static final long COOLDOWN_TICKS = 60L;
    private static final Map<UUID, Long> LAST_TRANSITION = new HashMap<>();
    private static boolean warpFailureWarned;

    private SpaceEvents() {
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        long tick = server.getTickCount();

        ServerLevel space = server.getLevel(SpaceDimensions.SPACE_KEY);
        if (space != null) {
            SpacePlanets.ensureGenerated(space);
        }

        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (tick - LAST_TRANSITION.getOrDefault(player.getUUID(), -1_000_000L) < COOLDOWN_TICKS) {
                continue;
            }
            Level level = player.level();
            if (level.dimension().equals(SpaceDimensions.SPACE_KEY)) {
                if (player.getY() <= SpaceDimensions.RETURN_Y) {
                    transition(player, server.getLevel(Level.OVERWORLD), SpaceDimensions.OVERWORLD_RETURN_Y, tick);
                }
            } else if (level.dimension().equals(Level.OVERWORLD)) {
                if (player.getY() >= SpaceDimensions.LAUNCH_Y) {
                    ServerLevel destination = server.getLevel(SpaceDimensions.SPACE_KEY);
                    if (destination != null) {
                        SpacePlanets.ensureGenerated(destination);
                        transition(player, destination, SpaceDimensions.SPACE_ENTRY_Y, tick);
                    }
                }
            }
        }
    }

    private static void transition(ServerPlayer player, ServerLevel destination, double entryY, long tick) {
        if (destination == null) {
            return;
        }
        LAST_TRANSITION.put(player.getUUID(), tick);
        ServerLevel source = (ServerLevel) player.level();

        SubLevel containing = Sable.HELPER.getContaining(source, player.blockPosition());
        if (containing instanceof ServerSubLevel subLevel && warpSubLevel(subLevel, destination, entryY)) {
            // Dimensional Sable moved the ship (and its riders) with it.
            return;
        }

        Vec3 velocity = player.getDeltaMovement();
        player.teleportTo(destination, player.getX(), entryY, player.getZ(), player.getYRot(), player.getXRot());
        player.setDeltaMovement(velocity);
        if (containing instanceof ServerSubLevel) {
            player.sendSystemMessage(Component.translatable("message.astrodock.space_player_only"));
        }
    }

    /**
     * Reflective call into the Dimensional Sable addon. Returns true
     * when the sub-level (and its riders) were warped successfully.
     * Any failure falls back to moving only the player.
     */
    private static boolean warpSubLevel(ServerSubLevel subLevel, ServerLevel destination, double entryY) {
        try {
            Class<?> warper = Class.forName("dev.egg.SubLevelWarper");
            Vector3d position = subLevel.logicalPose().position();
            Vector3d target = new Vector3d(position.x, entryY, position.z);

            try {
                Method method = warper.getMethod("WarpSubLevel", ServerSubLevel.class, Level.class, Vector3d.class);
                return isWarped(method.invoke(null, subLevel, destination, target));
            } catch (NoSuchMethodException ignored) {
                // Try the other known signatures below.
            }
            try {
                Method method = warper.getMethod("WarpSubLevel", ServerSubLevel.class, Level.class, Vector3d.class, boolean.class);
                return isWarped(method.invoke(null, subLevel, destination, target, true));
            } catch (NoSuchMethodException ignored) {
                // Try the last known signature below.
            }
            try {
                Method method = warper.getMethod("WarpSubLevel", ServerSubLevel.class, Level.class);
                return isWarped(method.invoke(null, subLevel, destination));
            } catch (NoSuchMethodException ignored) {
                return false;
            }
        } catch (Throwable throwable) {
            if (!warpFailureWarned) {
                warpFailureWarned = true;
                AstroDock.LOGGER.warn("AstroDock: Dimensional Sable warp unavailable, moving only the player: {}", throwable.toString());
            }
            return false;
        }
    }

    private static boolean isWarped(Object result) {
        return result instanceof Integer count && count > 0;
    }
}
