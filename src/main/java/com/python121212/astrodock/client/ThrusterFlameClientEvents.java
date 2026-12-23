package com.python121212.astrodock.client;

import com.python121212.astrodock.block.AbstractThrusterBlock;
import com.python121212.astrodock.block.EngineBlock;
import com.python121212.astrodock.block.entity.ThrusterBlockEntity;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/**
 * Client-side jet flame for powered thrusters and engines, in the style
 * of a bright rocket exhaust: a dense cone of flame particles streaming
 * out of the nozzle, wide at the nozzle mouth and tapering to a point,
 * longer and brighter the stronger the redstone signal is. The engine's
 * nozzle is bigger, so its flame is wider and longer than the thruster's.
 * Particles are spawned in world space (transformed through the
 * containing sub-level's pose when physicalized), so the flame follows
 * a moving structure instead of staying behind.
 */
public final class ThrusterFlameClientEvents {
    private ThrusterFlameClientEvents() {
    }

    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            return;
        }
        Level level = mc.level;
        for (net.minecraft.world.level.block.entity.BlockEntity blockEntity
                : new java.util.ArrayList<>(level.getBlockEntities().values())) {
            if (!(blockEntity instanceof ThrusterBlockEntity)) {
                continue;
            }
            BlockPos pos = blockEntity.getBlockPos();
            BlockState state = level.getBlockState(pos);
            if (!(state.getBlock() instanceof AbstractThrusterBlock)) {
                continue;
            }
            int signal = level.getBestNeighborSignal(pos);
            if (signal <= 0) {
                continue;
            }
            spawnFlame(level, pos, state, signal);
        }
    }

    private static void spawnFlame(Level level, BlockPos pos, BlockState state, int signal) {
        boolean engine = state.getBlock() instanceof EngineBlock;
        Direction facing = state.getValue(AbstractThrusterBlock.FACING);
        // Exhaust leaves through the nozzle, opposite the thrust direction.
        Vec3 localAxis = Vec3.of(facing.getNormal()).scale(-1.0);
        // Nozzle tip is at 20/16 from the cell origin, i.e. 0.75 past the
        // block centre; start the flame just inside the opening.
        Vec3 localOrigin = Vec3.atCenterOf(pos).add(localAxis.scale(1.1));

        SubLevel containing = Sable.HELPER.getContainingClient(pos);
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
                Vec3 offset = u.scale((level.random.nextDouble() - 0.5) * 2.0 * segmentRadius)
                        .add(v.scale((level.random.nextDouble() - 0.5) * 2.0 * segmentRadius));
                Vec3 spawn = origin.add(axis.scale(distance)).add(offset);
                Vec3 velocity = axis.scale(speed * (0.75 + level.random.nextDouble() * 0.5))
                        .add(u.scale((level.random.nextDouble() - 0.5) * 0.08))
                        .add(v.scale((level.random.nextDouble() - 0.5) * 0.08));
                level.addParticle(ParticleTypes.FLAME,
                        spawn.x, spawn.y, spawn.z,
                        velocity.x, velocity.y, velocity.z);
            }
        }
    }
}
