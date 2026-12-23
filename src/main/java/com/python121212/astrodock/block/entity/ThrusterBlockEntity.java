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
 * <p>Client-side, the same tick spawns the jet flame instead: a dense
 * cone of flame particles streaming out of the nozzle, wide at the
 * nozzle mouth and tapering to a point, longer and brighter the
 * stronger the signal. Positions and direction are transformed through
 * the containing sub-level's pose, so the flame follows a moving
 * structure instead of being left behind in world space.</p>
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
        double length = (engine ? 3.2 : 2.2) * (0.55 + 0.45 * signalFactor);
        double speed = 0.35 + 0.25 * signalFactor;
        int perSegment = engine ? 3 : 2;

        for (double distance = 0.0; distance <= length; distance += 0.35) {
            double taper = 1.0 - distance / (length + 0.001);
            double segmentRadius = radius * Math.max(0.08, taper);
            for (int i = 0; i < perSegment; i++) {
                Vec3 offset = u.scale((this.level.random.nextDouble() - 0.5) * 2.0 * segmentRadius)
                        .add(v.scale((this.level.random.nextDouble() - 0.5) * 2.0 * segmentRadius));
                Vec3 spawn = origin.add(axis.scale(distance)).add(offset);
                Vec3 velocity = axis.scale(speed * (0.75 + this.level.random.nextDouble() * 0.5))
                        .add(u.scale((this.level.random.nextDouble() - 0.5) * 0.08))
                        .add(v.scale((this.level.random.nextDouble() - 0.5) * 0.08));
                this.level.addParticle(ParticleTypes.FLAME,
                        spawn.x, spawn.y, spawn.z,
                        velocity.x, velocity.y, velocity.z);
            }
        }
    }
}
