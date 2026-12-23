package com.python121212.astrodock.block.entity;

import org.joml.Vector3d;

import com.python121212.astrodock.AstroDock;
import com.python121212.astrodock.Config;
import com.python121212.astrodock.block.AbstractThrusterBlock;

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
 * Ticks an {@link AbstractThrusterBlock}: while powered by redstone, applies a
 * continuous impulse to the containing sub-level along the block's FACING
 * direction (in plot space, so it rotates with the structure). Thrust is
 * proportional to the incoming signal strength and scaled by the body's
 * mass, giving a roughly constant acceleration regardless of size.
 * Exhaust particles are spawned at the nozzle (the back face) whenever
 * powered, even outside a sub-level, as visual feedback.
 */
public class ThrusterBlockEntity extends BlockEntity {
    // Seconds per tick, to convert acceleration into a per-tick impulse.
    private static final double TICK_SECONDS = 0.05;

    public ThrusterBlockEntity(BlockPos pos, BlockState state) {
        super(AstroDock.THRUSTER_TYPE.get(), pos, state);
    }

    public void tick() {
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
        this.spawnExhaust(level, facing, containing);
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

    private void spawnExhaust(ServerLevel level, Direction facing, SubLevel containing) {
        if (level.getGameTime() % 2 != 0) {
            return;
        }
        var normal = facing.getNormal();
        Vec3 localNozzle = Vec3.atCenterOf(this.worldPosition)
                .add(normal.getX() * -0.55, normal.getY() * -0.55, normal.getZ() * -0.55);
        Vec3 worldNozzle = containing != null
                ? containing.logicalPose().transformPosition(localNozzle)
                : localNozzle;
        level.sendParticles(ParticleTypes.FLAME,
                worldNozzle.x, worldNozzle.y, worldNozzle.z, 2, 0.06, 0.06, 0.06, 0.02);
        level.sendParticles(ParticleTypes.SMOKE,
                worldNozzle.x, worldNozzle.y, worldNozzle.z, 1, 0.04, 0.04, 0.04, 0.02);
    }
}
