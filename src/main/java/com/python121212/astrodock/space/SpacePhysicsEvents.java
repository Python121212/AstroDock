package com.python121212.astrodock.space;

import org.joml.Vector3d;

import com.python121212.astrodock.Config;

import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/**
 * Lightweight server-side gravity reduction for players and Sable sub-levels
 * as they ascend through the upper atmosphere toward outer space (Y = 10,000).
 *
 * <p>Uses cached/reusable scratch vectors and skips entities/sub-levels below
 * {@link AtmosphereZone#STRATOSPHERE_START} so surface worlds pay almost
 * zero overhead even with many ships.</p>
 */
public final class SpacePhysicsEvents {
    private static final double TICK_SECONDS = 0.05;
    private static final double PLAYER_GRAVITY_PER_TICK = 0.08;
    // Sable physics runs in SI-like units where gravity is roughly -9.81 m/s^2.
    private static final double SABLE_GRAVITY_MS2 = 9.81;

    private static final Vector3d SCRATCH_POS = new Vector3d();
    private static final Vector3d SCRATCH_IMPULSE = new Vector3d();

    private SpacePhysicsEvents() {
    }

    public static void onLevelTick(LevelTickEvent.Post event) {
        if (!Config.SPACE_ENABLED.get()) {
            return;
        }
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        if (!level.dimension().equals(Level.OVERWORLD)) {
            return;
        }

        // Players: counteract a fraction of gravity based on altitude.
        for (ServerPlayer player : level.players()) {
            double y = player.getY();
            if (y <= AtmosphereZone.STRATOSPHERE_START) {
                continue;
            }
            if (player.isCreative() && player.getAbilities().flying) {
                continue;
            }
            double gravityFactor = AtmosphereZone.getGravityFactor(y);
            if (gravityFactor < 1.0 && !player.onGround() && !player.isNoGravity()) {
                Vec3 motion = player.getDeltaMovement();
                double compensation = PLAYER_GRAVITY_PER_TICK * (1.0 - gravityFactor);
                player.setDeltaMovement(motion.x, motion.y + compensation, motion.z);
                player.hurtMarked = true;
                player.fallDistance = 0.0F;
            }
        }

        // Sable sub-levels: apply upward counter-gravity impulse at center of mass.
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) {
            return;
        }
        var pipeline = container.physicsSystem().getPipeline();
        for (ServerSubLevel subLevel : container.getAllSubLevels()) {
            var pose = subLevel.logicalPose();
            if (pose == null) {
                continue;
            }
            var pos = pose.position();
            double y = pos.y();
            if (y <= AtmosphereZone.STRATOSPHERE_START) {
                continue;
            }
            double gravityFactor = AtmosphereZone.getGravityFactor(y);
            if (gravityFactor >= 1.0) {
                continue;
            }
            var tracker = subLevel.getMassTracker();
            if (tracker == null) {
                continue;
            }
            double mass = tracker.getMass();
            if (!(mass > 0.0)) {
                continue;
            }
            var com = tracker.getCenterOfMass();
            if (com == null) {
                continue;
            }
            SCRATCH_POS.set(com.x(), com.y(), com.z());
            double upwardAccel = SABLE_GRAVITY_MS2 * (1.0 - gravityFactor);
            SCRATCH_IMPULSE.set(0.0, mass * upwardAccel * TICK_SECONDS, 0.0);
            pipeline.applyImpulse(subLevel, SCRATCH_POS, SCRATCH_IMPULSE);
        }
    }
}
