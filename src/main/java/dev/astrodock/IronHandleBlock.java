package dev.astrodock;

import com.mojang.serialization.MapCodec;
import dev.ryanhcode.sable.Sable;
import java.util.function.BiConsumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/** An iron handhold and a server-authoritative grab point for physical bodies. */
public final class IronHandleBlock extends Block {
    public static final MapCodec<IronHandleBlock> CODEC = simpleCodec(IronHandleBlock::new);
    public static final DirectionProperty FACING = BlockStateProperties.FACING;
    public static final BooleanProperty AXIS_ALONG_FIRST_COORDINATE = BooleanProperty.create("axis_along_first");
    private static BiConsumer<BlockPos, Boolean> clientInteraction = (pos, moving) -> {};

    public IronHandleBlock(final Properties properties) {
        super(properties);
        this.registerDefaultState(this.stateDefinition.any().setValue(FACING, Direction.UP)
                .setValue(AXIS_ALONG_FIRST_COORDINATE, false));
    }

    public static void setClientInteraction(final BiConsumer<BlockPos, Boolean> interaction) {
        clientInteraction = interaction;
    }

    public static boolean canInteract(final Player player) {
        if (player.isSpectator() || !player.isAlive() || SuperGlueItem.activeHand(player) != null) {
            return false;
        }
        final ItemStack main = player.getMainHandItem();
        // Create's Extendo Grip extends the vanilla reach attribute, so a grab stays possible while holding it.
        return main.isEmpty() || CreateCompat.matches(registryId(main), CreateCompat.EXTENDO_GRIP);
    }

    private static String registryId(final ItemStack stack) {
        return String.valueOf(BuiltInRegistries.ITEM.getKey(stack.getItem()));
    }

    public static Vec3 grabCenter(final BlockPos pos, final BlockState state) {
        final Direction facing = state.getValue(FACING);
        return Vec3.atCenterOf(pos).subtract(Vec3.atLowerCornerOf(facing.getNormal()).scale(3.0 / 16.0));
    }

    public static Vec3 worldGrabCenter(final Level level, final BlockPos pos, final BlockState state) {
        return Sable.HELPER.projectOutOfSubLevel(level, grabCenter(pos, state));
    }

    public static Vec3 worldEye(final Player player) {
        return Sable.HELPER.projectOutOfSubLevel(player.level(), player.getEyePosition());
    }

    @Override
    public MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(final StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, AXIS_ALONG_FIRST_COORDINATE);
    }

    @Override
    public BlockState getStateForPlacement(final BlockPlaceContext context) {
        final Direction facing = context.getClickedFace();
        final Direction.Axis axis = facing.getAxis();
        final boolean alongFirst = axis.isVertical()
                ? context.getHorizontalDirection().getAxis() == Direction.Axis.Z : axis == Direction.Axis.Z;
        return this.defaultBlockState().setValue(FACING, facing)
                .setValue(AXIS_ALONG_FIRST_COORDINATE, context.isSecondaryUseActive() != alongFirst);
    }

    @Override
    public BlockState rotate(final BlockState state, final Rotation rotation) {
        final BlockState rotated = rotation.ordinal() % 2 == 1
                ? state.cycle(AXIS_ALONG_FIRST_COORDINATE) : state;
        return rotated.setValue(FACING, rotation.rotate(state.getValue(FACING)));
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
        if (!level.isClientSide && !moving && from.equals(pos.relative(state.getValue(FACING).getOpposite()))
                && !this.canSurvive(state, level, pos)) {
            level.destroyBlock(pos, true);
        }
    }

    @Override
    public VoxelShape getShape(final BlockState state, final BlockGetter level, final BlockPos pos,
                               final CollisionContext context) {
        return IronHandleShape.shape(state.getValue(FACING), state.getValue(AXIS_ALONG_FIRST_COORDINATE));
    }

    @Override
    public VoxelShape getCollisionShape(final BlockState state, final BlockGetter level, final BlockPos pos,
                                        final CollisionContext context) {
        return this.getShape(state, level, pos, context);
    }

    @Override
    protected InteractionResult useWithoutItem(final BlockState state, final Level level, final BlockPos pos,
                                                 final Player player, final BlockHitResult hit) {
        if (CreateCompat.matches(registryId(player.getMainHandItem()), CreateCompat.WRENCH) && player.mayBuild()) {
            return wrench(state, level, pos, player, hit);
        }
        if (!canInteract(player)) {
            return InteractionResult.PASS;
        }
        if (level.isClientSide) {
            clientInteraction.accept(pos.immutable(), player.isSecondaryUseActive());
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected ItemInteractionResult useItemOn(final ItemStack stack, final BlockState state, final Level level,
                                              final BlockPos pos, final Player player, final InteractionHand hand,
                                              final BlockHitResult hit) {
        if (hand != InteractionHand.MAIN_HAND) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        if (CreateCompat.matches(registryId(stack), CreateCompat.WRENCH)) {
            // Funnel into useWithoutItem so every interaction path reaches the wrench behaviour.
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        if (!canInteract(player)) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        if (level.isClientSide) {
            clientInteraction.accept(pos.immutable(), player.isSecondaryUseActive());
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    /** Create's wrench rotates around the clicked face; sneaking removes the handle instead. */
    private static InteractionResult wrench(final BlockState state, final Level level, final BlockPos pos,
                                            final Player player, final BlockHitResult hit) {
        if (player.isSecondaryUseActive()) {
            if (!level.isClientSide) {
                level.destroyBlock(pos, true);
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
        final Direction face = hit.getDirection();
        final Direction facing = state.getValue(FACING);
        final BlockState rotated;
        if (facing.getAxis() == face.getAxis()) {
            rotated = state.cycle(AXIS_ALONG_FIRST_COORDINATE);
        } else {
            final BlockState turned = state.setValue(FACING, facing.getClockWise(face.getAxis()));
            rotated = face.getAxis() == Direction.Axis.Y ? turned.cycle(AXIS_ALONG_FIRST_COORDINATE) : turned;
        }
        if (!rotated.canSurvive(level, pos)) {
            return InteractionResult.PASS;
        }
        if (!level.isClientSide) {
            level.setBlock(pos, rotated, Block.UPDATE_ALL);
            level.playSound(null, pos, SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.BLOCKS, 0.7F, 1.4F);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public boolean hasAnalogOutputSignal(final BlockState state) {
        return true;
    }

    @Override
    public int getAnalogOutputSignal(final BlockState state, final Level level, final BlockPos pos) {
        return IronHandleInteraction.isHeld(level, pos) ? 15 : 0;
    }

    @Override
    public void onRemove(final BlockState state, final Level level, final BlockPos pos, final BlockState newState,
                         final boolean movedByPiston) {
        if (!movedByPiston && !state.is(newState.getBlock()) && !level.isClientSide) {
            IronHandleInteraction.releaseAt(level, pos);
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }
}
