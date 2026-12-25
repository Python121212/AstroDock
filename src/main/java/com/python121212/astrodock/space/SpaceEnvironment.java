package com.python121212.astrodock.space;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.joml.Vector3d;

import com.python121212.astrodock.AstroDock;
import com.python121212.astrodock.Config;

import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3dc;
import dev.ryanhcode.sable.companion.math.Pose3d;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.player.Abilities;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Altitude-based space inside the same world - no separate dimension is
 * ever loaded; crossing a Y threshold is all there is to it.
 *
 * <ul>
 *   <li>Stage 0 (below {@code spaceHeight}): normal atmosphere</li>
 *   <li>Stage 1 ({@code spaceHeight} and up): zero gravity - players get
 *       a transient x0 gravity attribute modifier, and physicalized
 *       sub-levels (ships) get a counter-gravity impulse every tick so
 *       they hang weightless instead of falling</li>
 *   <li>Stage 2 ({@code vacuumHeight} and up): vacuum - like space, plus
 *       no breathable air (players are held at 0 air supply)</li>
 * </ul>
 *
 * <p>Players standing on a sub-level use their world Y, so riding a ship
 * into space applies the same stages as flying there directly.</p>
 */
public final class SpaceEnvironment {
    private static final int STAGE_GROUND = 0;
    private static final int STAGE_SPACE = 1;
    private static final int STAGE_VACUUM = 2;

    private static final ResourceLocation ZERO_GRAVITY_MODIFIER =
            ResourceLocation.fromNamespaceAndPath(AstroDock.MODID, "space_zero_gravity");
    // Seconds per tick, to convert gravity into a per-tick impulse.
    private static final double TICK_SECONDS = 0.05;

    private static final Map<UUID, Integer> PLAYER_STAGES = new HashMap<>();
    private static boolean wasEnabled = false;
    /** Players that were granted space flight, so it can be revoked later. */
    private static final Set<UUID> FLIGHT_GRANTED = new HashSet<>();
    /** Players who left space mid-air: keep flight until they touch ground. */
    private static final Set<UUID> FLIGHT_PENDING = new HashSet<>();

    private SpaceEnvironment() {
    }

    private static int stageAt(double y) {
        if (!Config.SPACE_ENABLED.get()) {
            return STAGE_GROUND;
        }
        if (y >= Config.VACUUM_HEIGHT.get()) {
            return STAGE_VACUUM;
        }
        if (y >= Config.SPACE_HEIGHT.get()) {
            return STAGE_SPACE;
        }
        return STAGE_GROUND;
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        var server = event.getServer();
        boolean enabled = Config.SPACE_ENABLED.get();
        if (!enabled) {
            if (wasEnabled) {
                // The feature was just turned off: restore normal gravity.
                for (UUID id : PLAYER_STAGES.keySet()) {
                    var player = server.getPlayerList().getPlayer(id);
                    if (player != null) {
                        setZeroGravity(player, false);
                    }
                }
                PLAYER_STAGES.clear();
                wasEnabled = false;
            }
            // Players granted flight keep it until they land - nobody
            // should drop out of the sky because a config was flipped.
            for (UUID id : Set.copyOf(FLIGHT_GRANTED)) {
                var player = server.getPlayerList().getPlayer(id);
                if (player != null) {
                    FLIGHT_PENDING.add(id);
                    revokeFlightWhenLanded(player, id);
                }
            }
            return;
        }
        wasEnabled = true;

        Set<UUID> seen = new HashSet<>();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            seen.add(player.getUUID());
            tickPlayer(player);
        }
        PLAYER_STAGES.keySet().retainAll(seen);

        for (ServerLevel level : server.getAllLevels()) {
            ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
            if (container == null) {
                continue;
            }
            for (ServerSubLevel subLevel : container.getAllSubLevels()) {
                tickSubLevel(container, subLevel);
            }
        }
    }

    private static void tickPlayer(ServerPlayer player) {
        int stage = (player.isSpectator() || !player.isAlive())
                ? STAGE_GROUND
                : stageAt(player.getY());
        int previous = PLAYER_STAGES.getOrDefault(player.getUUID(), STAGE_GROUND);

        if (stage != previous) {
            setZeroGravity(player, stage >= STAGE_SPACE);
            if (stage == STAGE_VACUUM) {
                player.displayClientMessage(Component.translatable("astrodock.message.space.vacuum"), true);
            } else if (stage == STAGE_SPACE) {
                player.displayClientMessage(Component.translatable("astrodock.message.space.entered"), true);
            } else if (previous >= STAGE_SPACE) {
                player.displayClientMessage(Component.translatable("astrodock.message.space.left"), true);
            }
            PLAYER_STAGES.put(player.getUUID(), stage);
        }

        if (stage == STAGE_VACUUM && player.isAlive() && !player.isSpectator()) {
            // Vacuum: no breathable air. Holding the supply at 0 makes
            // vanilla apply its usual drowning damage cadence.
            player.setAirSupply(0);
        }

        updateFlight(player, stage >= STAGE_SPACE, previous >= STAGE_SPACE);
    }

    /**
     * Free movement in space (A-1): while in space, survival players get
     * flight so they can move around in zero gravity. After leaving
     * space the flight is kept until they touch the ground, so nobody
     * rains down from the sky the moment gravity returns.
     */
    private static void updateFlight(ServerPlayer player, boolean inSpace, boolean wasInSpace) {
        if (player.isCreative() || player.isSpectator()) {
            // Already able to fly; never touch their abilities.
            return;
        }
        UUID id = player.getUUID();
        if (inSpace) {
            FLIGHT_PENDING.remove(id);
            FLIGHT_GRANTED.add(id);
            Abilities abilities = player.getAbilities();
            if (!abilities.mayfly || !abilities.flying) {
                abilities.mayfly = true;
                abilities.flying = true;
                player.onUpdateAbilities();
            }
        } else {
            if (wasInSpace) {
                FLIGHT_PENDING.add(id);
            }
            revokeFlightWhenLanded(player, id);
        }
    }

    /** Revoke space-granted flight once the player is back on the ground. */
    private static void revokeFlightWhenLanded(ServerPlayer player, UUID id) {
        if (!FLIGHT_PENDING.contains(id) || !player.onGround()) {
            return;
        }
        if (player.isCreative() || player.isSpectator()) {
            FLIGHT_PENDING.remove(id);
            FLIGHT_GRANTED.remove(id);
            return;
        }
        Abilities abilities = player.getAbilities();
        abilities.mayfly = false;
        abilities.flying = false;
        player.onUpdateAbilities();
        FLIGHT_PENDING.remove(id);
        FLIGHT_GRANTED.remove(id);
    }

    private static void setZeroGravity(ServerPlayer player, boolean zeroGravity) {
        AttributeInstance gravity = player.getAttribute(Attributes.GRAVITY);
        if (gravity == null) {
            return;
        }
        if (zeroGravity) {
            if (gravity.getModifier(ZERO_GRAVITY_MODIFIER) == null) {
                gravity.addTransientModifier(new AttributeModifier(
                        ZERO_GRAVITY_MODIFIER, -1.0, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
            }
        } else {
            gravity.removeModifier(ZERO_GRAVITY_MODIFIER);
        }
    }

    private static void tickSubLevel(ServerSubLevelContainer container, ServerSubLevel subLevel) {
        BoundingBox3dc bounds = subLevel.boundingBox();
        double centreY = (bounds.minY() + bounds.maxY()) * 0.5;
        if (stageAt(centreY) == STAGE_GROUND) {
            return;
        }
        var tracker = subLevel.getMassTracker();
        if (tracker == null) {
            return;
        }
        double mass = tracker.getMass();
        if (!(mass > 0.0)) {
            return;
        }
        Pose3d pose = subLevel.logicalPose();
        Vector3d centreWorld = new Vector3d(
                (bounds.minX() + bounds.maxX()) * 0.5,
                centreY,
                (bounds.minZ() + bounds.maxZ()) * 0.5);
        Vector3d localCentre = pose.transformPositionInverse(new Vector3d(centreWorld));
        // World up expressed in plot space, from the difference of two
        // inverse-transformed points (the translation cancels out).
        Vector3d localUp = pose.transformPositionInverse(new Vector3d(centreWorld).add(0.0, 1.0, 0.0))
                .sub(localCentre).normalize();
        double magnitude = mass * Config.SUB_LEVEL_COUNTER_GRAVITY.get() * TICK_SECONDS;
        Vector3d impulse = localUp.mul(magnitude);
        container.physicsSystem().getPipeline().applyImpulse(subLevel, localCentre, impulse);
    }
}
