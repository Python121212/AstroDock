package dev.astrodock.block;

import com.mojang.serialization.MapCodec;
import dev.astrodock.AstroDock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

/**
 * Coil that turns the magnetic field of nearby magnets into charge.
 * <p>
 * {@link #FACING} is the winding axis. Connected coils add turns, so a longer coil is stronger.
 * The coil is the counterpart of {@link MagnetBlock} for the upcoming electricity system.
 */
public final class CoilBlock extends BaseEntityBlock {
    public static final MapCodec<CoilBlock> CODEC = simpleCodec(CoilBlock::new);
    public static final DirectionProperty FACING = BlockStateProperties.FACING;

    public CoilBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(FACING, Direction.UP));
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getClickedFace());
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    public BlockState mirror(BlockState state, Mirror mirror) {
        return state.rotate(mirror.getRotation(state.getValue(FACING)));
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
                                              BlockHitResult hit) {
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof CoilBlockEntity coil) {
            player.displayClientMessage(Component.translatable("message.astrodock.coil_status",
                    coil.getTurns(), coil.getField(), String.format(java.util.Locale.ROOT, "%.2f", coil.getFlux()),
                    String.format(java.util.Locale.ROOT, "%.1f", coil.getEnergyUnits()),
                    coil.getCapacityUnits()), true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    /** A comparator reads how full the coil is, which makes the generator visible without extra blocks. */
    @Override
    protected boolean hasAnalogOutputSignal(BlockState state) {
        return true;
    }

    @Override
    protected int getAnalogOutputSignal(BlockState state, Level level, BlockPos pos) {
        if (level.getBlockEntity(pos) instanceof CoilBlockEntity coil) {
            float capacity = coil.capacity();
            if (capacity > 0.0F) {
                return Math.round(15.0F * Math.min(1.0F, coil.getEnergy() / capacity));
            }
        }
        return 0;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new CoilBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> @Nullable BlockEntityTicker<T> getTicker(Level level, BlockState state,
                                                                           BlockEntityType<T> blockEntityType) {
        if (level.isClientSide) {
            return null;
        }
        return createTickerHelper(blockEntityType, AstroDock.COIL_BLOCK_ENTITY.get(),
                CoilBlockEntity::serverTick);
    }
}
