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
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Ticks an {@link AbstractThrusterBlock}: while powered by redstone, the
 * server applies a continuous impulse to the containing sub-level along
 * the block's FACING direction (in plot space, so it rotates with the
 * structure). Thrust is proportional to the incoming signal strength
 * and scaled by the body's mass, giving a roughly constant acceleration
 * regardless of size.
 *
 * <p>The jet flame itself is not simulated here: on the client it is
 * drawn as a fixed mesh by {@code ThrusterFlameRenderer} (a few
 * translucent quads, no particles), which Sable's pose handling
 * keeps attached to the block when the structure is physicalized.
 * Thrust physics is unchanged.</p>
 */
public class ThrusterBlockEntity extends BlockEntity {
    // Seconds per tick, to convert acceleration into a per-tick impulse.
    private static final double TICK_SECONDS = 0.05;

    /**
     * Client-side only: the game time of the last tick the flame was
     * seen in the player's view. The flame renderer keeps drawing a
     * fading flame for a few seconds after the block leaves the
     * view instead of popping out instantly.
     */
    public long lastFlameSeenTick = -1000L;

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
}
