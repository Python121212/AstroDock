package com.python121212.astrodock.block.entity;

import org.joml.Vector3d;

import com.python121212.astrodock.AstroDock;
import com.python121212.astrodock.Config;
import com.python121212.astrodock.block.AbstractThrusterBlock;
import com.python121212.astrodock.block.EngineBlock;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Ticks an {@link AbstractThrusterBlock}: while powered by redstone, the
 * server applies a continuous impulse to the containing sub-level along
 * the block's FACING direction (in plot space, so it rotates with the
 * structure). Thrust is proportional to the incoming signal strength
 * and scaled by the body's mass, giving a roughly constant acceleration
 * regardless of size.
 *
 * <p>Client-side, the same tick spawns the jet flame instead: flame
 * particles thrown fast out of the nozzle mouth, widening as they
 * travel, plus a slow bright core at the opening. Faster and denser
 * the stronger the signal (and the engine's jet is bigger and longer
 * than the thruster's). Positions and direction are transformed
 * through the containing sub-level's pose, so the flame follows a
 * moving structure instead of being left behind in world space.</p>
 */
public class ThrusterBlockEntity extends BlockEntity {
    // Seconds per tick, to convert acceleration into a per-tick impulse.
    private static final double TICK_SECONDS = 0.05;

    public ThrusterBlockEntity(BlockPos pos, BlockState state) {
        super(AstroDock.THRUSTER_TYPE.get(), pos, state);
    }

    public void tick() {
        if (this.level.isClientSide()) {
            spawnFlame();
            return;
        }
        if (!(this.level instanceof ServerLevel level)) {
            return;
        }
        BlockState state = this.getBlockState();
        if (!(state.getBlock() instanceof AbstractThrusterBlock thruster)) {
            return;
        }
        int signal = level.getBestNeighborSignal(this.worldPosition);
        if (signal <= 0) {
            return;
        }
        Direction facing = state.getValue(AbstractThrusterBlock.FACING);

        SubLevel containing = Sable.HELPER.getContaining(level, this.worldPosition);
        if (!(containing instanceof ServerSubLevel serverSub)) {
            // Not physicalized: powered thrusters only show exhaust.
            return;
        }
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) {
            return;
        }
        var tracker = serverSub.getMassTracker();
        if (tracker == null) {
            return;
        }
        double mass = tracker.getMass();
        if (!(mass > 0.0)) {
            return;
        }

        double signalFactor = signal / 15.0;
        double accel = thruster.getThrust() * Config.THRUSTER_STRENGTH.get() * signalFactor;
        double magnitude = mass * accel * TICK_SECONDS;
        Vector3d localPos = new Vector3d(
                this.worldPosition.getX() + 0.5,
                this.worldPosition.getY() + 0.5,
                this.worldPosition.getZ() + 0.5);
        var normal = facing.getNormal();
        Vector3d impulse = new Vector3d(normal.getX(), normal.getY(), normal.getZ()).mul(magnitude);
        container.physicsSystem().getPipeline().applyImpulse(serverSub, localPos, impulse);
    }

    private void spawnFlame() {
        BlockState state = this.getBlockState();
        if (!(state.getBlock() instanceof AbstractThrusterBlock)) {
            return;
        }
        int signal = this.level.getBestNeighborSignal(this.worldPosition);
        if (signal <= 0) {
            return;
        }
        boolean engine = state.getBlock() instanceof EngineBlock;
        Direction facing = state.getValue(AbstractThrusterBlock.FACING);
        // Exhaust leaves through the nozzle, opposite the thrust direction.
        var normal = facing.getNormal();
        Vec3 localAxis = new Vec3(normal.getX(), normal.getY(), normal.getZ()).scale(-1.0);
        // Nozzle tip is at 20/16 from the cell origin, i.e. 0.75 past the
        // block centre; start the flame just inside the opening.
        Vec3 localOrigin = Vec3.atCenterOf(this.worldPosition).add(localAxis.scale(1.1));

        SubLevel containing = Sable.HELPER.getContainingClient(this.worldPosition);
        Vec3 origin = localOrigin;
        Vec3 axis = localAxis;
        if (containing != null) {
            var pose = containing.logicalPose();
            Vec3 worldOrigin = pose.transformPosition(localOrigin);
            Vec3 worldTip = pose.transformPosition(localOrigin.add(localAxis));
            axis = worldTip.subtract(worldOrigin).normalize();
            origin = worldOrigin;
        }

        // Perpendicular basis for sampling inside the nozzle opening.
        Vec3 u = Math.abs(axis.y) > 0.9 ? new Vec3(1.0, 0.0, 0.0) : new Vec3(0.0, 1.0, 0.0);
        Vec3 v = axis.cross(u).normalize();

        double signalFactor = signal / 15.0;
        double radius = engine ? 0.38 : 0.30;
        // Spawn only at the nozzle mouth, but fast: each particle then
        // travels far before it dies, so the flame reaches much farther
        // than the old cone-spawning version while keeping far fewer
        // live particles (that version respawned the whole cone every
        // tick). The engine's bigger nozzle gets a faster, denser jet.
        double speed = (engine ? 1.6 : 1.3) + (engine ? 0.9 : 0.7) * signalFactor;
        int count = engine ? 12 : 8;

        for (int i = 0; i < count; i++) {
            // Uniform sample inside the nozzle opening.
            double r = radius * Math.sqrt(this.level.random.nextDouble());
            double angle = this.level.random.nextDouble() * Math.PI * 2.0;
            Vec3 spawn = origin.add(u.scale(Math.cos(angle) * r)).add(v.scale(Math.sin(angle) * r));
            // Fast along the axis (far flame) and spreading sideways, so
            // the jet widens as it travels, like a real exhaust.
            Vec3 velocity = axis.scale(speed * (0.85 + this.level.random.nextDouble() * 0.3))
                    .add(u.scale((this.level.random.nextDouble() - 0.5) * 0.25))
                    .add(v.scale((this.level.random.nextDouble() - 0.5) * 0.25));
            this.level.addParticle(ParticleTypes.FLAME,
                    spawn.x, spawn.y, spawn.z,
                    velocity.x, velocity.y, velocity.z);
        }
        // A slow bright core lingering at the nozzle mouth.
        for (int i = 0; i < 2; i++) {
            Vec3 spawn = origin.add(u.scale((this.level.random.nextDouble() - 0.5) * radius * 0.8))
                    .add(v.scale((this.level.random.nextDouble() - 0.5) * radius * 0.8));
            Vec3 velocity = axis.scale(0.3);
            this.level.addParticle(ParticleTypes.FLAME,
                    spawn.x, spawn.y, spawn.z,
                    velocity.x, velocity.y, velocity.z);
        }
    }
}
