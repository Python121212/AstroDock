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
        // seamless transfer into the space dimension once they cross the boundary. Ships are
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
                if (y <= SpaceDimension.OVERWORLD_ATMO_START_Y) {
                    continue;
                }
                if (space != null && y >= SpaceDimension.OVERWORLD_EXIT_Y) {
                    SCRATCH_SUB_LEVELS.add(subLevel);
                    continue;
                }
                double spaceFactor = SpaceDimension.getOverworldSpaceFactor(y);
                applyCounterGravity(pipeline, subLevel, spaceFactor * 0.8);
            }

            // Transfers happen after iteration: they add/remove sub-levels in both containers.
            if (space != null) {
                for (ServerSubLevel subLevel : SCRATCH_SUB_LEVELS) {
                    SubLevelTransition.transfer(subLevel, space, SpaceDimension.SPACE_ARRIVAL_Y);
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
                if (overworld != null && pose.position().y() <= SpaceDimension.SPACE_ENTRY_Y) {
                    SCRATCH_SUB_LEVELS.add(subLevel);
                    continue;
                }
                applyCounterGravity(pipeline, subLevel, 1.0);
            }

            if (overworld != null) {
                for (ServerSubLevel subLevel : SCRATCH_SUB_LEVELS) {
                    SubLevelTransition.transfer(subLevel, overworld, SpaceDimension.OVERWORLD_ENTRY_Y);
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
