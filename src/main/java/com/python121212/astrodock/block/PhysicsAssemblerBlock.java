package com.python121212.astrodock.block;

import java.util.ArrayList;
import java.util.List;

import org.joml.Vector3d;

import com.python121212.astrodock.AstroDock;
import com.python121212.astrodock.block.entity.PhysicsAssemblerBlockEntity;

import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.companion.math.BoundingBox3ic;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.plot.LevelPlot;
import dev.ryanhcode.sable.sublevel.plot.PlotChunkHolder;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.phys.Vec3;

/**
 * A machine with a suction face. The single block placed right at its suction
 * face (in the FACING direction) is turned into a physics sub-level (via Sable)
 * when right-clicked, and put back into the world on the next right-click.
 */
public class PhysicsAssemblerBlock extends Block implements EntityBlock {
    public static final EnumProperty<net.minecraft.core.Direction> FACING = BlockStateProperties.HORIZONTAL_FACING;
    public static final BooleanProperty POWERED = BlockStateProperties.POWERED;

    private static final double MAX_DISASSEMBLY_VELOCITY_SQUARED = 25.0; // 5 m/s

    public PhysicsAssemblerBlock(Properties properties) {
        super(properties);
        this.registerDefaultState(this.stateDefinition.any()
                .setValue(FACING, net.minecraft.core.Direction.NORTH)
                .setValue(POWERED, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, POWERED);
    }


    // Collision boxes matching the model: low base plate, two side chassis rails,
    // the cross piece and the centre joint (the lever/knob above are non-colliding).
    private static final double[][] SHAPE_BOXES = {
            {0, 0, 0, 16, 4, 16},
            {11, 4, 2, 14, 13, 14},
            {2, 4, 2, 5, 13, 14},
            {5, 4, 2, 11, 6, 14},
            {5, 6, 5, 11, 10, 11},
    };
    private static final VoxelShape SHAPE_NORTH = makeShape(Direction.NORTH);
    private static final VoxelShape SHAPE_EAST = makeShape(Direction.EAST);
    private static final VoxelShape SHAPE_SOUTH = makeShape(Direction.SOUTH);
    private static final VoxelShape SHAPE_WEST = makeShape(Direction.WEST);

    private static VoxelShape makeShape(Direction facing) {
        VoxelShape shape = Shapes.empty();
        for (double[] b : SHAPE_BOXES) {
            double[] a = rotateXZ(b[0], b[2], facing);
            double[] c = rotateXZ(b[3], b[5], facing);
            double minX = Math.min(a[0], c[0]);
            double maxX = Math.max(a[0], c[0]);
            double minZ = Math.min(a[1], c[1]);
            double maxZ = Math.max(a[1], c[1]);
            shape = Shapes.or(shape, Shapes.box(
                    minX / 16.0, b[1] / 16.0, minZ / 16.0,
                    maxX / 16.0, b[4] / 16.0, maxZ / 16.0));
        }
        return shape;
    }

    private static double[] rotateXZ(double x, double z, Direction facing) {
        return switch (facing) {
            case NORTH -> new double[] {x, z};
            case EAST -> new double[] {16.0 - z, x};
            case SOUTH -> new double[] {16.0 - x, 16.0 - z};
            case WEST -> new double[] {z, 16.0 - x};
            default -> new double[] {x, z};
        };
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return switch (state.getValue(FACING)) {
            case EAST -> SHAPE_EAST;
            case SOUTH -> SHAPE_SOUTH;
            case WEST -> SHAPE_WEST;
            default -> SHAPE_NORTH;
        };
    }

    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return this.getShape(state, level, pos, context);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return this.defaultBlockState()
                .setValue(FACING, context.getHorizontalDirection())
                .setValue(POWERED, false);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new PhysicsAssemblerBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return null;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hitResult) {
        if (level.isClientSide()) {
            return InteractionResult.SUCCESS;
        }
        if (!(level instanceof ServerLevel serverLevel)) {
            return InteractionResult.PASS;
        }
        if (!(level.getBlockEntity(pos) instanceof PhysicsAssemblerBlockEntity assembler)) {
            return InteractionResult.PASS;
        }

        if (!state.getValue(POWERED)) {
            this.assemble(serverLevel, state, pos, player, assembler);
        } else {
            this.disassemble(serverLevel, state, pos, player, assembler);
        }
        return InteractionResult.SUCCESS;
    }

    private void assemble(ServerLevel level, BlockState state, BlockPos pos, Player player, PhysicsAssemblerBlockEntity assembler) {
        // Only the one block sitting at the suction face (directly in front) is physicalized.
        BlockPos target = pos.relative(state.getValue(FACING)).immutable();
        var targetState = level.getBlockState(target);
        if (targetState.isAir() || targetState.is(AstroDock.PHYSICS_ASSEMBLER.get()) || targetState.is(Blocks.BEDROCK)) {
            this.message(player, "astrodock.message.physics_assembler.no_target");
            return;
        }

        BoundingBox3i bounds = new BoundingBox3i(
                target.getX(), target.getY(), target.getZ(),
                target.getX() + 1, target.getY() + 1, target.getZ() + 1);
        bounds.set(
                bounds.minX - 1,
                bounds.minY - 1,
                bounds.minZ - 1,
                bounds.maxX + 1,
                bounds.maxY + 1,
                bounds.maxZ + 1);

        ServerSubLevel subLevel = SubLevelAssemblyHelper.assembleBlocks(level, target, List.of(target), bounds);
        if (subLevel == null || subLevel.getMassTracker().isInvalid()) {
            this.message(player, "astrodock.message.physics_assembler.failed");
            return;
        }

        assembler.setSubLevel(subLevel.getUniqueId(), subLevel.getPlot().getCenterBlock());
        level.setBlock(pos, state.setValue(POWERED, true), Block.UPDATE_ALL);
        level.playSound(null, pos, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 1.0F, 1.0F);
        this.message(player, "astrodock.message.physics_assembler.assembled", 1);
    }

    private void disassemble(ServerLevel level, BlockState state, BlockPos pos, Player player, PhysicsAssemblerBlockEntity assembler) {
        if (assembler.getSubLevelId() == null || assembler.getPlotAnchor() == null) {
            level.setBlock(pos, state.setValue(POWERED, false), Block.UPDATE_ALL);
            this.message(player, "astrodock.message.physics_assembler.no_sub_level");
            return;
        }

        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) {
            this.message(player, "astrodock.message.physics_assembler.failed");
            return;
        }

        SubLevel subLevel = container.getSubLevel(assembler.getSubLevelId());
        if (!(subLevel instanceof ServerSubLevel serverSubLevel)) {
            assembler.clearSubLevel();
            level.setBlock(pos, state.setValue(POWERED, false), Block.UPDATE_ALL);
            this.message(player, "astrodock.message.physics_assembler.sub_level_not_found");
            return;
        }

        RigidBodyHandle handle = RigidBodyHandle.of(serverSubLevel);
        if (handle != null && handle.getLinearVelocity(new Vector3d()).lengthSquared() > MAX_DISASSEMBLY_VELOCITY_SQUARED) {
            this.message(player, "astrodock.message.physics_assembler.too_fast");
            return;
        }

        List<BlockPos> blocks = new ArrayList<>();
        LevelPlot plot = serverSubLevel.getPlot();
        for (PlotChunkHolder chunk : plot.getLoadedChunks()) {
            BoundingBox3ic chunkBounds = chunk.getBoundingBox();
            if (chunkBounds == null || chunkBounds == BoundingBox3i.EMPTY) {
                continue;
            }
            for (int x = chunkBounds.minX(); x <= chunkBounds.maxX(); x++) {
                for (int y = chunkBounds.minY(); y <= chunkBounds.maxY(); y++) {
                    for (int z = chunkBounds.minZ(); z <= chunkBounds.maxZ(); z++) {
                        BlockPos plotPos = new BlockPos(
                                x + chunk.getPos().getMinBlockX(),
                                y,
                                z + chunk.getPos().getMinBlockZ());
                        if (!level.getBlockState(plotPos).isAir()) {
                            blocks.add(plotPos);
                        }
                    }
                }
            }
        }

        if (blocks.isEmpty()) {
            this.message(player, "astrodock.message.physics_assembler.no_blocks");
            return;
        }

        BlockPos plotAnchor = assembler.getPlotAnchor();
        BlockPos goal = BlockPos.containing(serverSubLevel.logicalPose().transformPosition(Vec3.atCenterOf(plotAnchor)));
        SubLevelAssemblyHelper.AssemblyTransform transform =
                new SubLevelAssemblyHelper.AssemblyTransform(plotAnchor, goal, 0, Rotation.NONE, level);

        SubLevelAssemblyHelper.moveBlocks(level, transform, blocks);
        SubLevelAssemblyHelper.moveTrackingPoints(level, plot.getBoundingBox(), null, transform);
        try {
            container.removeSubLevel(serverSubLevel, SubLevelRemovalReason.REMOVED);
        } catch (Exception ignored) {
            // The sub-level may already have been removed by the move; nothing else to do.
        }

        assembler.clearSubLevel();
        level.setBlock(pos, state.setValue(POWERED, false), Block.UPDATE_ALL);
        level.playSound(null, pos, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 1.0F, 1.0F);
        this.message(player, "astrodock.message.physics_assembler.disassembled", blocks.size());
    }

    private void message(Player player, String key, Object... args) {
        player.displayClientMessage(Component.translatable(key, args), true);
    }
}
