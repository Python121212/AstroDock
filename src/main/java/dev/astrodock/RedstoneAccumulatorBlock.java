package dev.astrodock;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * Ported from Create Simulated's redstone_accumulator (MIT, Simulated Team):
 * analog memory block. Signals at the back increase the stored output strength,
 * signals from the sides decrease it, at a configurable rate. Create's kinetic
 * and scroll-value APIs are replaced by plain redstone interaction: use to
 * invert, sneak-use to cycle the change interval.
 */
public class RedstoneAccumulatorBlock extends HorizontalDirectionalBlock implements EntityBlock {
    public static final MapCodec<RedstoneAccumulatorBlock> CODEC = simpleCodec(RedstoneAccumulatorBlock::new);
    public static final BooleanProperty POWERING = BooleanProperty.create("powering");
    public static final BooleanProperty SIDE_POWERED = BooleanProperty.create("side_powered");
    public static final BooleanProperty POWERED = BlockStateProperties.POWERED;
    public static final BooleanProperty INVERTED = BlockStateProperties.INVERTED;

    private static final VoxelShape SHAPE = Shapes.or(
            Block.box(0, 0, 0, 16, 2, 16),
            Block.box(4, 2, 4, 12, 7, 12));

    public RedstoneAccumulatorBlock(final Properties properties) {
        super(properties);
        this.registerDefaultState(this.defaultBlockState()
                .setValue(FACING, Direction.NORTH)
                .setValue(POWERED, false)
                .setValue(SIDE_POWERED, false)
                .setValue(POWERING, false)
                .setValue(INVERTED, false));
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(final StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, POWERED, SIDE_POWERED, POWERING, INVERTED);
    }

    public BlockState getUpdatedBlockstate(final BlockPos pos, final BlockState state, final Level level) {
        final Direction facing = state.getValue(FACING).getOpposite();
        final BlockPos offset = pos.relative(facing.getOpposite());

        final BlockPos leftSide = pos.offset(facing.getCounterClockWise().getNormal());
        final BlockPos rightSide = pos.offset(facing.getClockWise().getNormal());

        final boolean leftSignal = level.getSignal(leftSide, facing.getClockWise().getOpposite()) > 0;
        final boolean rightSignal = level.getSignal(rightSide, facing.getCounterClockWise().getOpposite()) > 0;

        final boolean backSignal = level.getSignal(offset, facing.getOpposite()) > 0;
        final boolean sideSignal = leftSignal || rightSignal;

        final boolean frontSignal = this.getOutputSignal(level, pos, state) > 0;

        return state
                .setValue(SIDE_POWERED, sideSignal)
                .setValue(POWERED, backSignal)
                .setValue(POWERING, frontSignal);
    }

    @Override
    protected void neighborChanged(final BlockState state, final Level level, final BlockPos pos,
                                   final Block sourceBlock, final BlockPos sourcePos, final boolean movedByPiston) {
        super.neighborChanged(state, level, pos, sourceBlock, sourcePos, movedByPiston);
        final BlockState updated = this.getUpdatedBlockstate(pos, state, level);
        if (updated != state) {
            level.setBlock(pos, updated, 2);
        }
    }

    @Override
    protected void onPlace(final BlockState state, final Level level, final BlockPos pos,
                           final BlockState oldState, final boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        if (!oldState.is(this)) {
            level.setBlock(pos, this.getUpdatedBlockstate(pos, state, level), 2);
        }
    }

    @Override
    public int getSignal(final BlockState state, final BlockGetter level, final BlockPos pos, final Direction direction) {
        return state.getValue(FACING) == direction ? this.getOutputSignal(level, pos, state) : 0;
    }

    @Override
    public int getDirectSignal(final BlockState state, final BlockGetter level, final BlockPos pos, final Direction direction) {
        return direction == state.getValue(FACING) ? this.getSignal(state, level, pos, direction) : 0;
    }

    @Override
    public boolean isSignalSource(final BlockState state) {
        return true;
    }

    protected int getOutputSignal(final BlockGetter level, final BlockPos pos, final BlockState state) {
        if (level.getBlockEntity(pos) instanceof final RedstoneAccumulatorBlockEntity be) {
            return state.getValue(INVERTED) ? 15 - be.outputSignal : be.outputSignal;
        }
        return 0;
    }

    @Override
    protected ItemInteractionResult useItemOn(final ItemStack itemStack, final BlockState blockState, final Level level,
                                              final BlockPos blockPos, final Player player, final InteractionHand interactionHand,
                                              final BlockHitResult blockHitResult) {
        if (player.isShiftKeyDown()) {
            if (!level.isClientSide && level.getBlockEntity(blockPos) instanceof final RedstoneAccumulatorBlockEntity be) {
                be.cycleDelay(player);
            }
            return ItemInteractionResult.SUCCESS;
        }

        level.setBlock(blockPos, this.getUpdatedBlockstate(blockPos, blockState.cycle(INVERTED), level), 2);
        level.updateNeighborsAt(blockPos, blockState.getBlock());

        final float f = !blockState.getValue(INVERTED) ? 0.6F : 0.5F;
        level.playSound(null, blockPos, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.3F, f);

        return ItemInteractionResult.SUCCESS;
    }

    @Override
    protected void tick(final BlockState state, final ServerLevel level, final BlockPos pos, final RandomSource random) {
    }

    @Override
    public void animateTick(final BlockState state, final Level level, final BlockPos pos, final RandomSource random) {
        if (level.getBlockEntity(pos) instanceof final RedstoneAccumulatorBlockEntity be) {
            if (state.getValue(POWERED) || be.outputSignal > 0) {
                if (random.nextFloat() < 0.25f) {
                    addParticles(level, pos, 1f);
                }
            }
        }
    }

    private static void addParticles(final LevelAccessor level, final BlockPos pos, final float alpha) {
        level.addParticle(new DustParticleOptions(new Vector3f(1.0F, 0.0F, 0.0F), alpha),
                pos.getX() + 0.5f, pos.getY() + 0.5f, pos.getZ() + 0.5f, 0.0D, 0.0D, 0.0D);
    }

    @Override
    protected VoxelShape getShape(final BlockState state, final BlockGetter level, final BlockPos pos, final CollisionContext context) {
        return SHAPE;
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(final BlockPos pos, final BlockState state) {
        return new RedstoneAccumulatorBlockEntity(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(final Level level, final BlockState state, final BlockEntityType<T> type) {
        if (level.isClientSide || type != AstroDock.REDSTONE_ACCUMULATOR_ENTITY.get()) {
            return null;
        }
        return (lvl, pos, st, be) -> ((RedstoneAccumulatorBlockEntity) be).serverTick();
    }
}
