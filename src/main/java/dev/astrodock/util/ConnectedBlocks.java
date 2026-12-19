package dev.astrodock.util;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Predicate;

/** Counts blocks of the same kind that are connected through shared faces. */
public final class ConnectedBlocks {
    private ConnectedBlocks() {}

    /**
     * @param limit stop counting once this many blocks were found, so a very large structure cannot
     *              make a block entity pay for an unbounded flood fill
     * @return the amount of blocks in the connected group, including {@code origin}
     */
    public static int count(Level level, BlockPos origin, Predicate<BlockState> matches, int limit) {
        BlockPos start = origin.immutable();
        if (!matches.test(level.getBlockState(start))) {
            return 0;
        }

        Set<BlockPos> visited = new HashSet<>();
        Deque<BlockPos> queue = new ArrayDeque<>();
        visited.add(start);
        queue.add(start);

        int count = 0;
        while (!queue.isEmpty() && count < limit) {
            BlockPos current = queue.poll();
            count++;
            for (Direction direction : Direction.values()) {
                BlockPos neighbour = current.relative(direction).immutable();
                if (visited.contains(neighbour)) {
                    continue;
                }
                if (!matches.test(level.getBlockState(neighbour))) {
                    continue;
                }
                visited.add(neighbour);
                queue.add(neighbour);
            }
        }
        return count;
    }
}
