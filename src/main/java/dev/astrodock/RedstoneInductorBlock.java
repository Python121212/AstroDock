package dev.astrodock;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.DustParticleOptions;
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
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.RedStoneWireBlock;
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
 * Ported from Create Simulated's redstone_inductor (MIT, Simulated Team):
 * outputs an analog signal that slews toward its input over a configurable
 * interval. Create's diode base class and scroll panel are replaced with plain
 * redstone: use to invert, sneak-use to cycle the interval (0 = instant copy).
 */
public class RedstoneInductorBlock extends HorizontalDirectionalBlock implements EntityBlock {
    public static final MapCodec<RedstoneInductorBlock> CODEC = simpleCodec(RedstoneInductorBlock::new);
    public static final BooleanProperty INVERTED = BooleanProperty.create("inverted");
    public static final BooleanProperty POWERED = BlockStateProperties.POWERED;

    private static final VoxelShape SHAPE = Shapes.or(
            Block.box(0, 0, 0, 16, 2, 16),
            Block.box(4, 2, 5, 12, 6, 11));

    public RedstoneInductorBlock(final Properties properties) {
        super(properties);
        this.registerDefaultState(this.defaultBlockState()
                .setValue(FACING, Direction.NORTH)
                .setValue(POWERED, false)
                .setValue(INVERTED, false));
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(final StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, POWERED, INVERTED);
    }

    public int getBackSignal(final Level level, final BlockPos pos, final BlockState state) {
        final Direction direction = state.getValue(FACING);
        final BlockPos target = pos.relative(direction);
        final BlockState targetState = level.getBlockState(target);
        return Math.max(level.getSignal(target, direction),
                targetState.is(Blocks.REDSTONE_WIRE) ? targetState.getValue(RedStoneWireBlock.POWER) : 0);
    }

    @Override
    protected void neighborChanged(final BlockState state, final Level level, final BlockPos pos,
                                   final Block sourceBlock, final BlockPos sourcePos, final boolean movedByPiston) {
        super.neighborChanged(state, level, pos, sourceBlock, sourcePos, movedByPiston);
        final boolean powered = this.getBackSignal(level, pos, state) > 0;
        if (powered != state.getValue(POWERED)) {
            level.setBlock(pos, state.setValue(POWERED, powered), 2);
        }
    }

    @Override
    protected void onPlace(final BlockState state, final Level level, final BlockPos pos,
                           final BlockState oldState, final boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        if (!oldState.is(this)) {
            final boolean powered = this.getBackSignal(level, pos, state) > 0;
            if (powered != state.getValue(POWERED)) {
                level.setBlock(pos, state.setValue(POWERED, powered), 2);
            }
        }
    }

    protected int getOutputSignal(final BlockGetter level, final BlockPos pos, final BlockState state) {
        if (level.getBlockEntity(pos) instanceof final RedstoneInductorBlockEntity be) {
            return state.getValue(INVERTED) ? 15 - be.outputSignal : be.outputSignal;
        }
        return 0;
    }

    @Override
    public int getSignal(final BlockState state, final BlockGetter level, final BlockPos pos, final Direction side) {
        return state.getValue(FACING) == side ? this.getOutputSignal(level, pos, state) : 0;
    }

    @Override
    public int getDirectSignal(final BlockState state, final BlockGetter level, final BlockPos pos, final Direction direction) {
        return direction == state.getValue(FACING) ? this.getSignal(state, level, pos, direction) : 0;
    }

    @Override
    public boolean isSignalSource(final BlockState state) {
        return true;
    }

    @Override
    protected ItemInteractionResult useItemOn(final ItemStack itemStack, final BlockState blockState, final Level level,
                                              final BlockPos blockPos, final Player player, final InteractionHand interactionHand,
                                              final BlockHitResult blockHitResult) {
        if (!player.mayBuild()) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        if (player.isShiftKeyDown()) {
            if (!level.isClientSide && level.getBlockEntity(blockPos) instanceof final RedstoneInductorBlockEntity be) {
                be.cycleDelay(player);
            }
            return ItemInteractionResult.SUCCESS;
        }

        if (level.isClientSide) {
            addParticles(level, blockPos, 1f);
            return ItemInteractionResult.SUCCESS;
        }

        level.setBlock(blockPos, blockState.cycle(INVERTED), 3);
        if (level.getBlockEntity(blockPos) instanceof final RedstoneInductorBlockEntity be) {
            be.updateSignal();
        }

        final float f = !blockState.getValue(INVERTED) ? 0.6F : 0.5F;
        level.playSound(null, blockPos, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.3F, f);

        return ItemInteractionResult.SUCCESS;
    }

    @Override
    public void animateTick(final BlockState state, final Level level, final BlockPos pos, final RandomSource random) {
        if (level.getBlockEntity(pos) instanceof final RedstoneInductorBlockEntity be) {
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
        return new RedstoneInductorBlockEntity(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(final Level level, final BlockState state, final BlockEntityType<T> type) {
        if (level.isClientSide || type != AstroDock.REDSTONE_INDUCTOR_ENTITY.get()) {
            return null;
        }
        return (lvl, pos, st, be) -> ((RedstoneInductorBlockEntity) be).serverTick();
    }
}
