package com.python121212.astrodock.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * The normal-size thruster, one size smaller than the nozzle (body
 * ~12x12). It fills the gap to a neighbouring block in each transverse
 * direction in which one is present — like a fence panel between posts
 * — including above and below. The {@code NORTH}/{@code SOUTH}/
 * {@code EAST}/{@code WEST}/{@code UP}/{@code DOWN} properties record
 * those neighbours and the multipart blockstate adds a filler element
 * for each present one. Alone, with no neighbours, it stays small.
 *
 * <p>The selection and collision boxes follow the model (body plus the
 * fillers of the connected directions) instead of the full block cube,
 * so clicking and standing on a thruster matches what is drawn.</p>
 */
public class ThrusterBlock extends AbstractThrusterBlock {
    // A neighbouring block is present in this (world) direction, so the
    // model extends a filler to meet it instead of leaving a gap.
    public static final BooleanProperty NORTH = BlockStateProperties.NORTH;
    public static final BooleanProperty SOUTH = BlockStateProperties.SOUTH;
    public static final BooleanProperty EAST = BlockStateProperties.EAST;
    public static final BooleanProperty WEST = BlockStateProperties.WEST;
    public static final BooleanProperty UP = BlockStateProperties.UP;
    public static final BooleanProperty DOWN = BlockStateProperties.DOWN;

    // Outer silhouette of the model in 0..16 model space (exhaust along +Z):
    // the body, whose footprint also covers the nozzle steps (they are
    // narrower and only stick out past z = 14).
    private static final double[] BODY_BOX = {2.0, 2.0, 0.0, 13.9, 13.9, 14.0};
    // Gap fillers, only needed along the four transverse model directions
    // (model space, same 0..16 units as the model elements).
    private static final Direction[] FILLER_DIRECTIONS = {
            Direction.DOWN, Direction.UP, Direction.WEST, Direction.EAST };
    private static final double[][] FILLER_BOXES = {
            {2.0, 0.0, 2.0, 13.9, 2.0, 14.0},
            {2.0, 13.9, 2.0, 13.9, 16.0, 14.0},
            {0.0, 2.0, 2.0, 2.0, 13.9, 14.0},
            {13.9, 2.0, 2.0, 16.0, 13.9, 14.0},
    };
    // Lazily filled cache: facing ordinal * 64 + connection bitmask.
    private static final VoxelShape[] SHAPES = new VoxelShape[6 * 64];

    public ThrusterBlock(Properties properties, double thrust) {
        super(properties, thrust);
        this.registerDefaultState(this.stateDefinition.any()
                .setValue(FACING, Direction.SOUTH)
                .setValue(NORTH, false)
                .setValue(SOUTH, false)
                .setValue(EAST, false)
                .setValue(WEST, false)
                .setValue(UP, false)
                .setValue(DOWN, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, NORTH, SOUTH, EAST, WEST, UP, DOWN);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockState state = super.getStateForPlacement(context);
        return withConnections(state, context.getLevel(), context.getClickedPos());
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return shapeFor(state);
    }

    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return shapeFor(state);
    }

    /**
     * The block's box: the model body plus a filler to every cell edge
     * where a neighbouring block is recorded. Boxes are authored in model
     * space (exhaust along +Z) and rotated exactly like the blockstate
     * rotations, so the box always sits where the model is drawn.
     */
    private static VoxelShape shapeFor(BlockState state) {
        Direction facing = state.getValue(FACING);
        int mask = 0;
        for (Direction direction : Direction.values()) {
            if (state.getValue(propertyFor(direction))) {
                mask |= 1 << direction.ordinal();
            }
        }
        int key = facing.ordinal() * 64 + mask;
        VoxelShape cached = SHAPES[key];
        if (cached != null) {
            return cached;
        }
        VoxelShape shape = box(BODY_BOX, facing);
        for (int i = 0; i < FILLER_DIRECTIONS.length; i++) {
            Direction worldDirection = rotateDirection(FILLER_DIRECTIONS[i], facing);
            if (worldDirection != null && (mask & (1 << worldDirection.ordinal())) != 0) {
                shape = Shapes.or(shape, box(FILLER_BOXES[i], facing));
            }
        }
        SHAPES[key] = shape;
        return shape;
    }

    private static VoxelShape box(double[] bounds, Direction facing) {
        double[] a = toWorld(bounds[0], bounds[1], bounds[2], facing);
        double[] c = toWorld(bounds[3], bounds[4], bounds[5], facing);
        return Shapes.box(
                Math.min(a[0], c[0]) / 16.0, Math.min(a[1], c[1]) / 16.0, Math.min(a[2], c[2]) / 16.0,
                Math.max(a[0], c[0]) / 16.0, Math.max(a[1], c[1]) / 16.0, Math.max(a[2], c[2]) / 16.0);
    }

    /**
     * Model space (0..16, exhaust along +Z) to block space for one facing.
     * These rotations mirror the blockstate's (north none / south y180 /
     * east y90 / west y270 / up x270 / down x90), i.e. the model's +Z end
     * ends up on the exhaust side, opposite {@code FACING}.
     */
    private static double[] toWorld(double x, double y, double z, Direction facing) {
        double cx = x - 8.0;
        double cy = y - 8.0;
        double cz = z - 8.0;
        double wx;
        double wy;
        double wz;
        switch (facing) {
            case UP -> {
                wx = cx;
                wy = cz;
                wz = -cy;
            }
            case DOWN -> {
                wx = cx;
                wy = -cz;
                wz = cy;
            }
            case NORTH -> {
                wx = cx;
                wy = cy;
                wz = cz;
            }
            case SOUTH -> {
                wx = -cx;
                wy = cy;
                wz = -cz;
            }
            case EAST -> {
                wx = -cz;
                wy = cy;
                wz = cx;
            }
            case WEST -> {
                wx = cz;
                wy = cy;
                wz = -cx;
            }
            default -> throw new IllegalStateException("Unknown facing " + facing);
        }
        return new double[] {wx + 8.0, wy + 8.0, wz + 8.0};
    }

    private static Direction rotateDirection(Direction modelDirection, Direction facing) {
        Vec3i normal = modelDirection.getNormal();
        int x = normal.getX();
        int y = normal.getY();
        int z = normal.getZ();
        int wx;
        int wy;
        int wz;
        switch (facing) {
            case UP -> {
                wx = x;
                wy = z;
                wz = -y;
            }
            case DOWN -> {
                wx = x;
                wy = -z;
                wz = y;
            }
            case NORTH -> {
                wx = x;
                wy = y;
                wz = z;
            }
            case SOUTH -> {
                wx = -x;
                wy = y;
                wz = -z;
            }
            case EAST -> {
                wx = -z;
                wy = y;
                wz = x;
            }
            case WEST -> {
                wx = z;
                wy = y;
                wz = -x;
            }
            default -> {
                return null;
            }
        }
        return Direction.fromDelta(wx, wy, wz);
    }

    @Override
    protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block block,
                                   BlockPos fromPos, boolean movedByPiston) {
        super.neighborChanged(state, level, pos, block, fromPos, movedByPiston);
        if (level.isClientSide()) {
            return;
        }
        BlockState updated = withConnections(state, level, pos);
        if (!updated.equals(state)) {
            level.setBlock(pos, updated, Block.UPDATE_NEIGHBORS);
        }
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        BlockState result = super.rotate(state, rotation);
        for (Direction direction : Direction.values()) {
            result = result.setValue(propertyFor(rotation.rotate(direction)), state.getValue(propertyFor(direction)));
        }
        return result;
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        BlockState result = super.mirror(state, mirror);
        for (Direction direction : Direction.values()) {
            result = result.setValue(propertyFor(mirror.mirror(direction)), state.getValue(propertyFor(direction)));
        }
        return result;
    }

    private static BooleanProperty propertyFor(Direction direction) {
        return switch (direction) {
            case NORTH -> NORTH;
            case SOUTH -> SOUTH;
            case EAST -> EAST;
            case WEST -> WEST;
            case UP -> UP;
            case DOWN -> DOWN;
        };
    }

    /** Recomputes the connection properties from the current neighbours. */
    private static BlockState withConnections(BlockState state, Level level, BlockPos pos) {
        BlockState result = state;
        for (Direction direction : Direction.values()) {
            boolean connected = !level.getBlockState(pos.relative(direction)).isAir();
            BooleanProperty property = switch (direction) {
                case NORTH -> NORTH;
                case SOUTH -> SOUTH;
                case EAST -> EAST;
                case WEST -> WEST;
                case UP -> UP;
                case DOWN -> DOWN;
            };
            if (result.getValue(property) != connected) {
                result = result.setValue(property, connected);
            }
        }
        return result;
    }
}
