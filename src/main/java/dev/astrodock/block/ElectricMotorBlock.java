package dev.astrodock.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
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

import java.util.Locale;

/**
 * Motor that turns the charge stored in neighbouring coils into rotation of the block on its face.
 * Right-click starts and stops it; it only turns while it can draw electricity.
 */
public final class ElectricMotorBlock extends BaseEntityBlock {
    public static final MapCodec<ElectricMotorBlock> CODEC = simpleCodec(ElectricMotorBlock::new);
    public static final DirectionProperty FACING = BlockStateProperties.FACING;

    public ElectricMotorBlock(final Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(FACING, Direction.UP));
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    @Override
    protected RenderShape getRenderShape(final BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    public BlockState getStateForPlacement(final BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getClickedFace());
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
    protected InteractionResult useWithoutItem(final BlockState state, final Level level, final BlockPos pos,
                                               final Player player, final BlockHitResult hit) {
        if (!canUse(player)) {
            return InteractionResult.FAIL;
        }
        if (level.isClientSide) {
            return InteractionResult.SUCCESS;
        }
        return toggle(state, level, pos, player)
                ? InteractionResult.CONSUME : InteractionResult.FAIL;
    }

    @Override
    public ItemInteractionResult useItemOn(final ItemStack itemStack, final BlockState state, final Level level,
                                           final BlockPos pos, final Player player, final InteractionHand hand,
                                           final BlockHitResult hit) {
        if (!canUse(player)) {
            return ItemInteractionResult.FAIL;
        }
        if (level.isClientSide) {
            return ItemInteractionResult.SUCCESS;
        }
        toggle(state, level, pos, player);
        return itemStack.isEmpty() ? ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION
                : ItemInteractionResult.CONSUME;
    }

    private static boolean canUse(final Player player) {
        return player.mayBuild() && !player.isShiftKeyDown();
    }

    private static boolean toggle(final BlockState state, final Level level, final BlockPos pos,
                                  final Player player) {
        if (!(level instanceof ServerLevel serverLevel)
                || !(level.getBlockEntity(pos) instanceof ElectricMotorBlockEntity motor)) {
            return false;
        }

        final boolean running = motor.toggleAssembly(serverLevel, state.getValue(FACING));
        final String stateKey = !running
                ? "message.astrodock.motor_idle"
                : motor.isPowered() ? "message.astrodock.motor_running" : "message.astrodock.motor_unpowered";
        player.displayClientMessage(Component.translatable("message.astrodock.motor_status",
                Component.translatable(stateKey),
                String.format(Locale.ROOT, "%.1f", motor.getAvailableUnits())), true);
        return running;
    }

    @Override
    public BlockEntity newBlockEntity(final BlockPos pos, final BlockState state) {
        return new ElectricMotorBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> @Nullable BlockEntityTicker<T> getTicker(final Level level, final BlockState state,
                                                                           final BlockEntityType<T> blockEntityType) {
        if (level.isClientSide) {
            return null;
        }
        return createTickerHelper(blockEntityType, dev.astrodock.AstroDock.ELECTRIC_MOTOR_BLOCK_ENTITY.get(),
                ElectricMotorBlockEntity::serverTick);
    }

    @Override
    public void onRemove(final BlockState state, final Level level, final BlockPos pos, final BlockState newState,
                         final boolean movedByPiston) {
        if (!state.is(newState.getBlock()) && !level.isClientSide
                && level.getBlockEntity(pos) instanceof MechanicalBearingBlockEntity motor) {
            motor.onBearingRemoved(state.getValue(FACING));
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }
}
