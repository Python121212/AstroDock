package com.python121212.astrodock.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;

/**
 * The normal-size thruster, one size smaller than the engine (body
 * ~12x12). It fills the gap to a neighbouring block in each transverse
 * direction in which one is present — like a fence panel between posts
 * — including above and below. The {@code NORTH}/{@code SOUTH}/
 * {@code EAST}/{@code WEST}/{@code UP}/{@code DOWN} properties record
 * those neighbours and the multipart blockstate adds a filler element
 * for each present one. Alone, with no neighbours, it stays small.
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
