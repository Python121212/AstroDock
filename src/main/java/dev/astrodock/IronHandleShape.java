package dev.astrodock;

import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.shapes.VoxelShape;

/** The handle's collision is a single compact box; the model leaves the center visibly open. */
final class IronHandleShape {
    private static final VoxelShape[][] SHAPES = new VoxelShape[Direction.values().length][2];

    private IronHandleShape() {
    }

    static VoxelShape shape(final Direction facing, final boolean alongFirst) {
        final int axis = alongFirst ? 1 : 0;
        VoxelShape shape = SHAPES[facing.ordinal()][axis];
        if (shape == null) {
            shape = switch (facing) {
                case UP -> alongFirst ? Block.box(0, 0, 4, 16, 6, 12) : Block.box(4, 0, 0, 12, 6, 16);
                case DOWN -> alongFirst ? Block.box(0, 10, 4, 16, 16, 12) : Block.box(4, 10, 0, 12, 16, 16);
                case NORTH -> alongFirst ? Block.box(0, 4, 10, 16, 12, 16) : Block.box(4, 0, 10, 12, 16, 16);
                case SOUTH -> alongFirst ? Block.box(0, 4, 0, 16, 12, 6) : Block.box(4, 0, 0, 12, 16, 6);
                case EAST -> alongFirst ? Block.box(0, 0, 4, 6, 16, 12) : Block.box(0, 4, 0, 6, 12, 16);
                case WEST -> alongFirst ? Block.box(10, 0, 4, 16, 16, 12) : Block.box(10, 4, 0, 16, 12, 16);
            };
            SHAPES[facing.ordinal()][axis] = shape;
        }
        return shape;
    }
}
