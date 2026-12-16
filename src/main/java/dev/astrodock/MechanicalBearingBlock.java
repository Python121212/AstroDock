package dev.astrodock;

import com.mojang.serialization.MapCodec;
import dev.ryanhcode.sable.api.block.BlockSubLevelAssemblyListener;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;

/**
 * A redstone-powered turntable: the face opposite the support holds the spinning payload, matching
 * Create's Mechanical Bearing but driven by a redstone signal instead of rotational force.
 */
public final class MechanicalBearingBlock extends Block implements EntityBlock, BlockSubLevelAssemblyListener {
    public static final MapCodec<MechanicalBearingBlock> CODEC = simpleCodec(MechanicalBearingBlock::new);
    /** The side the payload sits on, pointing away from the support. */
    public static final DirectionProperty FACING = BlockStateProperties.FACING;

    public MechanicalBearingBlock(final Properties properties) {
        super(properties);
        this.registerDefaultState(this.stateDefinition.any().setValue(FACING, Direction.UP));
    }

    @Override
    public MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    public BlockState getStateForPlacement(final BlockPlaceContext context) {
        return this.defaultBlockState().setValue(FACING, context.getClickedFace());
    }

    @Override
    protected void createBlockStateDefinition(final StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public BlockState rotate(final BlockState state, final Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    public BlockState mirror(final BlockState state, final Mirror mirror) {
        return state.rotate(mirror.getRotation(state.getValue(FACING)));
    }

    @Override
    public boolean canSurvive(final BlockState state, final LevelReader level, final BlockPos pos) {
        final BlockPos support = pos.relative(state.getValue(FACING).getOpposite());
        return !level.getBlockState(support).getCollisionShape(level, support).isEmpty();
    }

    @Override
    public void neighborChanged(final BlockState state, final Level level, final BlockPos pos, final Block block,
                                final BlockPos from, final boolean moving) {
        super.neighborChanged(state, level, pos, block, from, moving);
        if (level.isClientSide || moving) {
            return;
        }
        if (from.equals(pos.relative(state.getValue(FACING).getOpposite())) && !this.canSurvive(state, level, pos)) {
            level.destroyBlock(pos, true);
            return;
        }
        if (level instanceof ServerLevel serverLevel) {
            final boolean signal = serverLevel.hasNeighborSignal(pos);
            if (serverLevel.getBlockEntity(pos) instanceof MechanicalBearingBlockEntity bearing) {
                bearing.setPowered(signal);
            }
            if (signal) {
                MechanicalBearing.requestStart(serverLevel, pos);
            } else {
                MechanicalBearing.unpower(serverLevel, pos);
            }
        }
    }

    @Override
    public void onRemove(final BlockState state, final Level level, final BlockPos pos, final BlockState newState,
                         final boolean movedByPiston) {
        // Sable passes true when moving a block between the world and a plot; the bearing keeps spinning there.
        if (!movedByPiston && !state.is(newState.getBlock()) && level instanceof ServerLevel serverLevel) {
            MechanicalBearing.stop(serverLevel, pos);
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }

    @Override
    public void afterMove(final ServerLevel originLevel, final ServerLevel resultingLevel, final BlockState newState,
                          final BlockPos oldPos, final BlockPos newPos) {
        MechanicalBearing.retarget(originLevel, oldPos, resultingLevel, newPos);
    }

    @Override
    public BlockEntity newBlockEntity(final BlockPos pos, final BlockState state) {
        return new MechanicalBearingBlockEntity(pos, state);
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(final Level level, final BlockState state,
                                                                 final BlockEntityType<T> type) {
        // A physicalized bearing only sees its storage position: world-side placements never reach it
        // through neighborChanged, so the block entity polls for a payload to spin. The ticker class is
        // concrete (BlockEntityTicker<BlockEntity>) because lambdas cannot be inferred reliably here.
        if (level.isClientSide) {
            return null;
        }
        return (BlockEntityTicker<T>) new PollingTicker();
    }

    private static final class PollingTicker implements BlockEntityTicker<BlockEntity> {
        @Override
        public void tick(final Level level, final BlockPos pos, final BlockState state,
                         final BlockEntity blockEntity) {
            if (level instanceof ServerLevel serverLevel
                    && blockEntity instanceof MechanicalBearingBlockEntity bearing) {
                MechanicalBearing.poll(serverLevel, pos, bearing);
            }
        }
    }
}
