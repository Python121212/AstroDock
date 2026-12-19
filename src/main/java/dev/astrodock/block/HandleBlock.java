package dev.astrodock.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.BlockHitResult;

import java.util.Locale;

/**
 * Hand crank. Every right-click turns the handle a quarter turn by hand and pushes one unit of
 * electricity into the coils that touch it, so a player can charge a coil group without a magnet.
 */
public final class HandleBlock extends Block {
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    /** Which of the two quarter-turn positions the crank arm is drawn in. */
    public static final IntegerProperty STEP = IntegerProperty.create("step", 0, 1);

    /** One click feeds one unit of electricity, the capacity of a single coil. */
    private static final float UNITS_PER_TURN = 1.0F;
    /** Clicks in one full rotation of the crank, each one a quarter turn. */
    public static final int CLICKS_PER_ROTATION = 4;
    /** Units pushed into the coils by one click; the goggles show this in the HUD. */
    public static final float UNITS_PER_CLICK = UNITS_PER_TURN;
    /** Units pushed into the coils by one full turn of the handle. */
    public static final float UNITS_PER_ROTATION = UNITS_PER_TURN * CLICKS_PER_ROTATION;

    public HandleBlock(final Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState()
                .setValue(FACING, Direction.NORTH)
                .setValue(STEP, 0));
    }

    @Override
    protected void createBlockStateDefinition(final StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, STEP);
    }

    @Override
    public BlockState getStateForPlacement(final BlockPlaceContext context) {
        final Direction clicked = context.getClickedFace();
        final Direction facing = clicked.getAxis().isHorizontal()
                ? clicked
                : context.getHorizontalDirection().getOpposite();
        return defaultBlockState().setValue(FACING, facing).setValue(STEP, 0);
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
        if (player.isShiftKeyDown()) {
            return InteractionResult.PASS;
        }
        if (level.isClientSide) {
            return InteractionResult.SUCCESS;
        }
        return crank(state, level, pos, player);
    }

    @Override
    public ItemInteractionResult useItemOn(final ItemStack itemStack, final BlockState state, final Level level,
                                           final BlockPos pos, final Player player, final InteractionHand hand,
                                           final BlockHitResult hit) {
        if (player.isShiftKeyDown()) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        if (level.isClientSide) {
            return ItemInteractionResult.SUCCESS;
        }
        crank(state, level, pos, player);
        return ItemInteractionResult.CONSUME;
    }

    /** Turns the handle and moves up to one unit into the coils that touch it. */
    private static InteractionResult crank(final BlockState state, final Level level, final BlockPos pos,
                                           final Player player) {
        if (!(level instanceof ServerLevel serverLevel)) {
            return InteractionResult.FAIL;
        }

        float remaining = UNITS_PER_TURN * CoilBlockEntity.CHARGE_PER_UNIT;
        float delivered = 0.0F;
        float storedUnits = 0.0F;
        int capacityUnits = 0;
        boolean coilFound = false;

        for (final Direction direction : Direction.values()) {
            if (!(level.getBlockEntity(pos.relative(direction)) instanceof CoilBlockEntity coil)) {
                continue;
            }
            coilFound = true;
            storedUnits += coil.getEnergyUnits();
            capacityUnits += coil.getCapacityUnits();
            if (remaining > 0.0F) {
                final float accepted = coil.addEnergy(remaining);
                delivered += accepted;
                remaining -= accepted;
            }
        }

        storedUnits += delivered / CoilBlockEntity.CHARGE_PER_UNIT;

        // Turn the arm a quarter turn so the crank visibly moves with every click.
        level.setBlock(pos, state.setValue(STEP, state.getValue(STEP) == 0 ? 1 : 0), Block.UPDATE_ALL);
        serverLevel.playSound(null, pos, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.55F, 1.35F);

        if (delivered <= 0.0F) {
            player.displayClientMessage(Component.translatable(
                    coilFound ? "message.astrodock.handle_full" : "message.astrodock.handle_empty"), true);
            return InteractionResult.CONSUME;
        }

        player.displayClientMessage(Component.translatable("message.astrodock.handle_status",
                String.format(Locale.ROOT, "%.1f", delivered / CoilBlockEntity.CHARGE_PER_UNIT),
                String.format(Locale.ROOT, "%.1f", storedUnits),
                capacityUnits), true);
        return InteractionResult.CONSUME;
    }
}
