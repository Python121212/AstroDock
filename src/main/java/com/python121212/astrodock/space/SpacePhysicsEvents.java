package com.python121212.astrodock.space;

import java.util.ArrayList;
import java.util.List;

import org.joml.Vector3d;

import com.python121212.astrodock.Config;

import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/**
 * Server-side seamless Overworld &lt;-&gt; Space transitions and zero/low gravity
 * for players, falling entities, and Sable sub-levels.
 */
public final class SpacePhysicsEvents {
    private static final double TICK_SECONDS = 0.05;
    private static final double PLAYER_GRAVITY_PER_TICK = 0.08;
    private static final double SABLE_GRAVITY_MS2 = 9.81;
    /**
     * Ships lead the player across a boundary: they transfer a little before the exact exit/entry
     * line, carrying whoever stands on deck, so a ship is never left behind by its crew.
     */
    private static final double SHIP_EXIT_LEAD = 24.0;

    private static final Vector3d SCRATCH_POS = new Vector3d();
    private static final Vector3d SCRATCH_IMPULSE = new Vector3d();
    private static final List<Entity> SCRATCH_ENTITIES = new ArrayList<>();
    private static final List<ServerSubLevel> SCRATCH_SUB_LEVELS = new ArrayList<>();

    private SpacePhysicsEvents() {
    }

    public static void onLevelTick(LevelTickEvent.Post event) {
        if (!Config.SPACE_ENABLED.get()) {
            return;
        }
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }

        if (SpaceDimension.isOverworld(level)) {
            tickOverworld(level);
        } else if (SpaceDimension.isSpace(level)) {
            tickSpace(level);
        }
    }

    private static void tickOverworld(ServerLevel overworld) {
        ServerLevel space = overworld.getServer().getLevel(SpaceDimension.SPACE);

        // Sable sub-levels: gentle upward counter-gravity in the upper atmosphere, and a full
        // seamless transfer into the space dimension once the hull crosses the boundary. Ships are
        // handled before players so a player standing on deck is carried across with their ship
        // instead of falling out of it.
        ServerSubLevelContainer container = SubLevelContainer.getContainer(overworld);
        if (container != null) {
            var pipeline = container.physicsSystem().getPipeline();
            SCRATCH_SUB_LEVELS.clear();
            for (ServerSubLevel subLevel : container.getAllSubLevels()) {
                var pose = subLevel.logicalPose();
                if (pose == null) {
                    continue;
                }
                double y = pose.position().y();
                var bounds = subLevel.boundingBox();
                double hullTop = bounds != null ? bounds.maxY() : y;
                if (space != null && hullTop >= SpaceDimension.OVERWORLD_EXIT_Y - SHIP_EXIT_LEAD) {
                    SCRATCH_SUB_LEVELS.add(subLevel);
                    continue;
                }
                if (y <= SpaceDimension.OVERWORLD_ATMO_START_Y) {
                    continue;
                }
                // Counter-gravity keeps the ship floaty, and the extra lift near the ceiling lets a
                // ship follow the player up instead of being left behind.
                double spaceFactor = SpaceDimension.getOverworldSpaceFactor(y);
                double lift = 0.45 * AtmosphereZone.smooth01(y, 300.0, SpaceDimension.OVERWORLD_EXIT_Y);
                applyCounterGravity(pipeline, subLevel, spaceFactor * 0.8 + lift);
            }

            // Transfers happen after iteration: they add/remove sub-levels in both containers.
            if (space != null) {
                for (ServerSubLevel subLevel : SCRATCH_SUB_LEVELS) {
                    SubLevelTransition.queue(subLevel, space, spaceArrivalY(subLevel));
                }
            }
            SCRATCH_SUB_LEVELS.clear();
        }

        // Players: gentle low gravity near top of Overworld, then seamless transition to Space.
        for (ServerPlayer player : new ArrayList<>(overworld.players())) {
            double y = player.getY();
            if (y <= SpaceDimension.OVERWORLD_ATMO_START_Y) {
                continue;
            }
            if (space != null && y >= SpaceDimension.OVERWORLD_EXIT_Y && !player.isPassenger()) {
                SpaceDimension.transferEntity(player, space, SpaceDimension.SPACE_ARRIVAL_Y);
                continue;
            }
            if (player.isCreative() && player.getAbilities().flying) {
                continue;
            }
            double spaceFactor = SpaceDimension.getOverworldSpaceFactor(y);
            if (spaceFactor > 0.0 && !player.onGround() && !player.isNoGravity()) {
                Vec3 motion = player.getDeltaMovement();
                double compensation = PLAYER_GRAVITY_PER_TICK * spaceFactor * 0.8;
                player.setDeltaMovement(motion.x, motion.y + compensation, motion.z);
                player.hurtMarked = true;
                player.fallDistance = 0.0F;
            }
        }
    }

    private static void tickSpace(ServerLevel space) {
        ServerLevel overworld = space.getServer().getLevel(Level.OVERWORLD);

        // Sable sub-levels: zero gravity while in space, and a seamless re-entry into the
        // Overworld once a ship drops below the Earth boundary. Handled before entities so the
        // crew is carried down together with their ship.
        ServerSubLevelContainer container = SubLevelContainer.getContainer(space);
        if (container != null) {
            var pipeline = container.physicsSystem().getPipeline();
            SCRATCH_SUB_LEVELS.clear();
            for (ServerSubLevel subLevel : container.getAllSubLevels()) {
                var pose = subLevel.logicalPose();
                if (pose == null) {
                    continue;
                }
                double y = pose.position().y();
                var bounds = subLevel.boundingBox();
                double hullBottom = bounds != null ? bounds.minY() : y;
                if (overworld != null && hullBottom <= SpaceDimension.SPACE_ENTRY_Y + SHIP_EXIT_LEAD) {
                    SCRATCH_SUB_LEVELS.add(subLevel);
                    continue;
                }
                applyCounterGravity(pipeline, subLevel, 1.0);
            }

            if (overworld != null) {
                for (ServerSubLevel subLevel : SCRATCH_SUB_LEVELS) {
                    SubLevelTransition.queue(subLevel, overworld, overworldArrivalY(subLevel));
                }
            }
            SCRATCH_SUB_LEVELS.clear();
        }

        // Collect all entities that dropped below the Earth re-entry boundary.
        SCRATCH_ENTITIES.clear();
        for (Entity entity : space.getAllEntities()) {
            if (entity.isRemoved() || entity.isPassenger()) {
                continue;
            }
            if (overworld != null && entity.getY() <= SpaceDimension.SPACE_ENTRY_Y) {
                SCRATCH_ENTITIES.add(entity);
                continue;
            }
            // Zero gravity inside astrodock:space.
            if (entity instanceof ServerPlayer player && player.isCreative() && player.getAbilities().flying) {
                continue;
            }
            if (!entity.onGround() && !entity.isNoGravity()) {
                Vec3 motion = entity.getDeltaMovement();
                entity.setDeltaMovement(motion.x, motion.y + PLAYER_GRAVITY_PER_TICK, motion.z);
                entity.hurtMarked = true;
                entity.fallDistance = 0.0F;
            }
        }

        // Perform transfers outside iteration to avoid ConcurrentModificationException.
        if (overworld != null && !SCRATCH_ENTITIES.isEmpty()) {
            for (Entity entity : SCRATCH_ENTITIES) {
                if (!entity.isRemoved()) {
                    SpaceDimension.transferEntity(entity, overworld, SpaceDimension.OVERWORLD_ENTRY_Y);
                }
            }
            SCRATCH_ENTITIES.clear();
        }
    }

    /**
     * Arrival height in space: keeps the whole hull above the re-entry boundary so a large ship
     * does not immediately fall back down to Earth.
     */
    private static double spaceArrivalY(ServerSubLevel subLevel) {
        double below = hullExtentBelow(subLevel);
        // The hull bottom lands well above the entry line so the ship does not bounce straight back.
        return Mth.clamp(
                SpaceDimension.SPACE_ENTRY_Y + 64.0 + below,
                SpaceDimension.SPACE_ARRIVAL_Y,
                420.0);
    }

    /**
     * Arrival height in the Overworld: keeps the whole hull below the exit boundary so a tall ship
     * does not immediately climb back into space.
     */
    private static double overworldArrivalY(ServerSubLevel subLevel) {
        double above = hullExtentAbove(subLevel);
        return Mth.clamp(
                SpaceDimension.OVERWORLD_EXIT_Y - 40.0 - above,
                96.0,
                SpaceDimension.OVERWORLD_ENTRY_Y);
    }

    private static double hullExtentBelow(ServerSubLevel subLevel) {
        var pose = subLevel.logicalPose();
        var bounds = subLevel.boundingBox();
        if (pose == null || bounds == null) {
            return 0.0;
        }
        return Math.max(0.0, pose.position().y() - bounds.minY());
    }

    private static double hullExtentAbove(ServerSubLevel subLevel) {
        var pose = subLevel.logicalPose();
        var bounds = subLevel.boundingBox();
        if (pose == null || bounds == null) {
            return 0.0;
        }
        return Math.max(0.0, bounds.maxY() - pose.position().y());
    }

    private static void applyCounterGravity(
            dev.ryanhcode.sable.api.physics.PhysicsPipeline pipeline,
            ServerSubLevel subLevel,
            double factor) {
        if (factor <= 0.0) {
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
        var com = tracker.getCenterOfMass();
        if (com == null) {
            return;
        }
        SCRATCH_POS.set(com.x(), com.y(), com.z());
        double upwardAccel = SABLE_GRAVITY_MS2 * factor;
        SCRATCH_IMPULSE.set(0.0, mass * upwardAccel * TICK_SECONDS, 0.0);
        pipeline.applyImpulse(subLevel, SCRATCH_POS, SCRATCH_IMPULSE);
    }
}
