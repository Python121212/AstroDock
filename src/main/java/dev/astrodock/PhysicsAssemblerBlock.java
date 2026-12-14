package dev.astrodock;

import com.mojang.serialization.MapCodec;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.SubLevel;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

public final class PhysicsAssemblerBlock extends Block implements EntityBlock {
    public static final MapCodec<PhysicsAssemblerBlock> CODEC = simpleCodec(PhysicsAssemblerBlock::new);
    /** The direction from the assembler to the suction cup and its target. */
    public static final DirectionProperty FACING = BlockStateProperties.FACING;
    /** The front of the upright body when the suction cup points up or down. */
    public static final DirectionProperty ORIENTATION = DirectionProperty.create("orientation", Direction.Plane.HORIZONTAL);
    public static final BooleanProperty ACTIVE = BooleanProperty.create("active");

    private static Consumer<BlockPos> clientInteraction = pos -> {};

    public PhysicsAssemblerBlock(final Properties properties) {
        super(properties);
        this.registerDefaultState(this.stateDefinition.any()
                .setValue(FACING, Direction.NORTH)
                .setValue(ORIENTATION, Direction.NORTH)
                .setValue(ACTIVE, false));
    }

    public static void setClientInteraction(final Consumer<BlockPos> interaction) {
        clientInteraction = interaction;
    }

    public static BlockPos targetPosition(final BlockPos assembler, final BlockState state) {
        return assembler.relative(state.getValue(FACING));
    }

    public static Vec3 worldPosition(final Level level, final BlockPos pos) {
        final Vec3 center = Vec3.atCenterOf(pos);
        final SubLevel subLevel = Sable.HELPER.getContaining(level, pos);
        return subLevel == null ? center : subLevel.logicalPose().transformPosition(center);
    }

    public static boolean isPhysicalAssembly(final Level level, final BlockPos pos) {
        final SubLevel subLevel = Sable.HELPER.getContaining(level, pos);
        if (subLevel == null || subLevel.isRemoved()) {
            return false;
        }
        final BlockState state = level.getBlockState(subLevel.getPlot().getCenterBlock());
        return state.getBlock() instanceof PhysicsAssemblerBlock && state.getValue(ACTIVE);
    }

    @Override
    public MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(final StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, ORIENTATION, ACTIVE);
    }

    @Override
    public BlockState getStateForPlacement(final BlockPlaceContext context) {
        final Direction facing = context.getClickedFace().getOpposite();
        final Direction orientation = facing.getAxis().isVertical()
                ? (context.getPlayer() == null ? Direction.NORTH : context.getPlayer().getDirection())
                : facing;
        return this.defaultBlockState().setValue(FACING, facing).setValue(ORIENTATION, orientation);
    }

    @Override
    public BlockState rotate(final BlockState state, final Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)))
                .setValue(ORIENTATION, rotation.rotate(state.getValue(ORIENTATION)));
    }

    @Override
    public BlockState mirror(final BlockState state, final Mirror mirror) {
        final Direction reference = state.getValue(FACING).getAxis().isVertical()
                ? state.getValue(ORIENTATION) : state.getValue(FACING);
        return state.rotate(mirror.getRotation(reference));
    }

    @Override
    public BlockEntity newBlockEntity(final BlockPos pos, final BlockState state) {
        return new PhysicsAssemblerBlockEntity(pos, state);
    }

    @Override
    protected InteractionResult useWithoutItem(final BlockState state, final Level level, final BlockPos pos,
                                                 final Player player, final BlockHitResult hit) {
        if (level.isClientSide) {
            clientInteraction.accept(pos.immutable());
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected ItemInteractionResult useItemOn(final ItemStack stack, final BlockState state, final Level level,
                                              final BlockPos pos, final Player player, final InteractionHand hand,
                                              final BlockHitResult hit) {
        if (player.isSecondaryUseActive()) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        if (level.isClientSide) {
            clientInteraction.accept(pos.immutable());
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public void onRemove(final BlockState state, final Level level, final BlockPos pos, final BlockState newState,
                         final boolean movedByPiston) {
        // Sable passes true when moving a block between the world and a plot; this is not a player breaking it.
        if (!movedByPiston && !state.is(newState.getBlock()) && level instanceof ServerLevel serverLevel
                && level.getBlockEntity(pos) instanceof PhysicsAssemblerBlockEntity assembler) {
            assembler.onAssemblerBroken(serverLevel);
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }
}
