package dev.astrodock.block;

import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Keeps track of every loaded magnet per dimension.
 * <p>
 * A coil cannot find a rotating magnet by scanning blocks around itself: the magnet spins as its
 * own Sable sub-level, so its block position is a plot coordinate far away from the coil. The
 * registry lets a coil ask for magnets by their real world position instead.
 */
final class MagnetRegistry {
    private static final Map<ResourceKey<Level>, Set<MagnetBlockEntity>> MAGNETS = new HashMap<>();

    private MagnetRegistry() {}

    static void add(final MagnetBlockEntity magnet) {
        final Level level = magnet.getLevel();
        if (level instanceof ServerLevel serverLevel) {
            MAGNETS.computeIfAbsent(serverLevel.dimension(), key -> new HashSet<>()).add(magnet);
        }
    }

    static void remove(final MagnetBlockEntity magnet) {
        final Level level = magnet.getLevel();
        if (!(level instanceof ServerLevel serverLevel)) {
            return;
        }
        final Set<MagnetBlockEntity> magnets = MAGNETS.get(serverLevel.dimension());
        if (magnets == null) {
            return;
        }
        magnets.remove(magnet);
        if (magnets.isEmpty()) {
            MAGNETS.remove(serverLevel.dimension());
        }
    }

    /** Every live magnet whose centre is within {@code range} of {@code center}, in world space. */
    static List<MagnetBlockEntity> near(final ServerLevel level, final Vector3d center, final double range) {
        final Set<MagnetBlockEntity> magnets = MAGNETS.get(level.dimension());
        if (magnets == null || magnets.isEmpty()) {
            return List.of();
        }

        final double rangeSquared = range * range;
        final List<MagnetBlockEntity> found = new ArrayList<>();
        for (final MagnetBlockEntity magnet : new ArrayList<>(magnets)) {
            if (magnet.isRemoved()) {
                magnets.remove(magnet);
                continue;
            }
            if (magnet.worldCenter().distanceSquared(center) <= rangeSquared) {
                found.add(magnet);
            }
        }
        return found;
    }
}
