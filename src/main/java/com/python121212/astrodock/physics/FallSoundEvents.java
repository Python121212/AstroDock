package com.python121212.astrodock.physics;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.joml.Vector3d;

import com.python121212.astrodock.AstroDock;

import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.api.physics.mass.MassData;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.companion.math.BoundingBox3ic;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.plot.LevelPlot;
import dev.ryanhcode.sable.sublevel.plot.PlotChunkHolder;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Plays a landing/thud sound when a physicalized sub-level suddenly stops
 * (hits the ground or a wall). The volume and pitch depend on how fast it
 * was moving, how much it was tumbling, and how heavy it is:
 *
 * <ul>
 *   <li>faster fall / harder impact -&gt; louder</li>
 *   <li>heavier (more mass) -&gt; louder and deeper</li>
 *   <li>more tumbling (angular velocity) -&gt; a bit louder and brighter</li>
 * </ul>
 *
 * The sound type comes from a representative block inside the sub-level.
 */
public final class FallSoundEvents {
    private record State(double speed, double vy, double angular, long lastSoundTick) {
    }

    private static final Map<UUID, State> PREVIOUS = new HashMap<>();
    private static final double MIN_IMPACT_SPEED = 1.2;
    private static final long SOUND_COOLDOWN_TICKS = 10L;

    private FallSoundEvents() {
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        var server = event.getServer();
        long tick = server.getTickCount();
        Set<UUID> seen = new HashSet<>();
        for (ServerLevel level : server.getAllLevels()) {
            ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
            if (container == null) {
                continue;
            }
            for (ServerSubLevel subLevel : container.getAllSubLevels()) {
                UUID id = subLevel.getUniqueId();
                seen.add(id);
                handle(level, subLevel, tick);
            }
        }
        PREVIOUS.keySet().retainAll(seen);
    }

    private static void handle(ServerLevel level, ServerSubLevel subLevel, long tick) {
        UUID id = subLevel.getUniqueId();
        RigidBodyHandle handle = RigidBodyHandle.of(subLevel);
        if (handle == null) {
            PREVIOUS.remove(id);
            return;
        }
        Vector3d velocity = handle.getLinearVelocity(new Vector3d());
        Vector3d angularVelocity = handle.getAngularVelocity(new Vector3d());
        double speed = velocity.length();
        double angular = angularVelocity.length();

        State previous = PREVIOUS.get(id);
        boolean impact = previous != null
                && previous.speed() >= MIN_IMPACT_SPEED
                && speed <= previous.speed() * 0.4;
        long lastSoundTick = previous != null ? previous.lastSoundTick() : Long.MIN_VALUE / 4;

        boolean played = false;
        if (impact && tick - lastSoundTick >= SOUND_COOLDOWN_TICKS) {
            playImpact(level, subLevel, previous, tick);
            played = true;
        }
        PREVIOUS.put(id, new State(speed, velocity.y, angular, played ? tick : lastSoundTick));
    }

    private static void playImpact(ServerLevel level, ServerSubLevel subLevel, State previous, long tick) {
        double totalSpeed = previous.speed();
        double fallSpeed = Math.abs(Math.min(0.0, previous.vy()));
        double angular = previous.angular();

        double mass = 1.0;
        MassData tracker = subLevel.getMassTracker();
        if (tracker != null) {
            mass = tracker.getMass();
            if (!(mass > 0.0)) {
                mass = 1.0;
            }
        }
        double massFactor = clamp(0.65 + Math.log10(Math.max(1.0, mass)) * 0.35, 0.65, 1.8);
        double tumbleFactor = clamp(angular * 0.08, 0.0, 0.5);
        // Base and coefficients raised ~1.5x (and cap 2.0 -> 3.0) so even
        // small drops are clearly audible, per user feedback.
        double volume = clamp((0.45 + fallSpeed * 0.14 + totalSpeed * 0.07) * massFactor + tumbleFactor * 0.4,
                0.35, 3.0);
        double pitch = clamp(1.05 - (massFactor - 0.65) * 0.18 - fallSpeed * 0.008 + angular * 0.03,
                0.55, 1.35);

        SoundType soundType = representativeSoundType(level, subLevel);
        var posePosition = subLevel.logicalPose().position();
        Vec3 pos = new Vec3(posePosition.x(), posePosition.y(), posePosition.z());
        level.playSound(null, pos.x, pos.y, pos.z, soundType.getBreakSound(), SoundSource.BLOCKS,
                (float) volume, (float) pitch);
        AstroDock.LOGGER.debug("[astrodock-fall] impact vol={} pitch={} speed={} angular={} mass={}",
                volume, pitch, totalSpeed, angular, mass);
    }

    private static SoundType representativeSoundType(ServerLevel level, ServerSubLevel subLevel) {
        LevelPlot plot = subLevel.getPlot();
        if (plot != null) {
            for (PlotChunkHolder holder : plot.getLoadedChunks()) {
                BoundingBox3ic chunkBounds = holder.getBoundingBox();
                if (chunkBounds == null || chunkBounds == BoundingBox3i.EMPTY) {
                    continue;
                }
                LevelChunk chunk = level.getChunk(holder.getPos().x, holder.getPos().z);
                int minSection = chunkBounds.minY() >> 4;
                int maxSection = chunkBounds.maxY() >> 4;
                for (int sectionY = minSection; sectionY <= maxSection; sectionY++) {
                    int index = chunk.getSectionIndexFromSectionY(sectionY);
                    if (index < 0 || index >= chunk.getSectionsCount()) {
                        continue;
                    }
                    if (chunk.getSection(index).hasOnlyAir()) {
                        // Empty sections hold no block: skip them so the
                        // search stays cheap even for tall plots.
                        continue;
                    }
                    int baseY = sectionY << 4;
                    int fromY = Math.max(chunkBounds.minY(), baseY);
                    int toY = Math.min(chunkBounds.maxY(), baseY + 15);
                    for (int y = fromY; y <= toY; y++) {
                        for (int x = chunkBounds.minX(); x <= chunkBounds.maxX(); x++) {
                            for (int z = chunkBounds.minZ(); z <= chunkBounds.maxZ(); z++) {
                                BlockPos plotPos = new BlockPos(
                                        x + holder.getPos().getMinBlockX(),
                                        y,
                                        z + holder.getPos().getMinBlockZ());
                                BlockState state = level.getBlockState(plotPos);
                                if (!state.isAir()) {
                                    return state.getSoundType(level, plotPos, null);
                                }
                            }
                        }
                    }
                }
            }
        }
        return SoundType.STONE;
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
