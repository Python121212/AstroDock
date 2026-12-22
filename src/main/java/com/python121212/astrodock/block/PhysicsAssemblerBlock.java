package com.python121212.astrodock.block;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.joml.Vector3d;

import com.python121212.astrodock.AstroDock;
import com.python121212.astrodock.block.entity.PhysicsAssemblerBlockEntity;
import com.python121212.astrodock.glue.GlueData;

import dev.ryanhcode.sable.Sable;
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
import net.minecraft.world.level.ChunkPos;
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
 * A machine with a suction cup. It can be placed against any face of a block;
 * right-clicking turns the single block stuck to its suction face (in the
 * FACING direction, which may be down, up, or any horizontal direction)
 * <b>together with the assembler itself</b> into a physics sub-level (via
 * Sable), and right-clicking the (now physicalized) assembler again puts
 * both back into the world. Physicalized blocks can be punched to move them
 * and broken by holding left-click (see the client hit events).
 */
public class PhysicsAssemblerBlock extends Block implements EntityBlock {
    public static final EnumProperty<net.minecraft.core.Direction> FACING = BlockStateProperties.FACING;
    public static final BooleanProperty POWERED = BlockStateProperties.POWERED;

    private static final double MAX_DISASSEMBLY_VELOCITY_SQUARED = 25.0; // 5 m/s

    public PhysicsAssemblerBlock(Properties properties) {
        super(properties);
        this.registerDefaultState(this.stateDefinition.any()
                .setValue(FACING, net.minecraft.core.Direction.DOWN)
                .setValue(POWERED, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, POWERED);
    }


    // Collision boxes matching the model in its placed orientation: low base plate, two side
    // chassis rails, the cross piece and the centre joint (the lever/knob are non-colliding).
    // FACING is the suction direction; the model is built with suction facing down, so the
    // boxes are rotated in 3D to match each of the six facings.
    private static final double[][] SHAPE_BOXES = {
            {0, 0, 0, 16, 4, 16},
            {11, 4, 2, 14, 13, 14},
            {2, 4, 2, 5, 13, 14},
            {5, 4, 2, 11, 6, 14},
            {5, 6, 5, 11, 10, 11},
    };
    private static final VoxelShape SHAPE_DOWN = makeShape(Direction.DOWN);
    private static final VoxelShape SHAPE_UP = makeShape(Direction.UP);
    private static final VoxelShape SHAPE_NORTH = makeShape(Direction.NORTH);
    private static final VoxelShape SHAPE_SOUTH = makeShape(Direction.SOUTH);
    private static final VoxelShape SHAPE_EAST = makeShape(Direction.EAST);
    private static final VoxelShape SHAPE_WEST = makeShape(Direction.WEST);

    private static VoxelShape makeShape(Direction facing) {
        VoxelShape shape = Shapes.empty();
        for (double[] b : SHAPE_BOXES) {
            double[] a = transformPoint(b[0], b[1], b[2], facing);
            double[] c = transformPoint(b[3], b[4], b[5], facing);
            shape = Shapes.or(shape, Shapes.box(
                    Math.min(a[0], c[0]) / 16.0, Math.min(a[1], c[1]) / 16.0, Math.min(a[2], c[2]) / 16.0,
                    Math.max(a[0], c[0]) / 16.0, Math.max(a[1], c[1]) / 16.0, Math.max(a[2], c[2]) / 16.0));
        }
        return shape;
    }

    // Rotates a model-space point (0..16 cube) so the model's down (suction) side points along FACING.
    private static double[] transformPoint(double x, double y, double z, Direction facing) {
        return switch (facing) {
            case DOWN -> new double[] {x, y, z};
            case UP -> new double[] {x, 16.0 - y, 16.0 - z};
            case SOUTH -> new double[] {x, z, 16.0 - y};
            case NORTH -> new double[] {x, 16.0 - z, y};
            case WEST -> new double[] {y, z, x};
            case EAST -> new double[] {16.0 - y, z, 16.0 - x};
        };
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return switch (state.getValue(FACING)) {
            case UP -> SHAPE_UP;
            case NORTH -> SHAPE_NORTH;
            case SOUTH -> SHAPE_SOUTH;
            case EAST -> SHAPE_EAST;
            case WEST -> SHAPE_WEST;
            default -> SHAPE_DOWN;
        };
    }

    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return this.getShape(state, level, pos, context);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        // Suction face points toward the block that was clicked (any of the six directions).
        return this.defaultBlockState()
                .setValue(FACING, context.getClickedFace().getOpposite())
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
        // Only the one block stuck to the suction cup (in the FACING direction) is physicalized.
        BlockPos target = pos.relative(state.getValue(FACING)).immutable();
        var targetState = level.getBlockState(target);
        if (targetState.isAir() || targetState.is(AstroDock.PHYSICS_ASSEMBLER.get()) || targetState.is(Blocks.BEDROCK)) {
            this.message(player, "astrodock.message.physics_assembler.no_target");
            return;
        }

        // Blocks glued together with Super Glue are physicalized as one piece.
        GlueData glueData = GlueData.get(level);
        List<GlueData.Area> glueAreas = glueData.collectMergedAreas(target);
        List<BlockPos> groupBlocks = glueData.collectGroupBlocks(level, target);

        // The assembler itself is physicalized together with the target group.
        List<BlockPos> blocks = new ArrayList<>(groupBlocks);
        blocks.add(pos.immutable());
        int minX = pos.getX(), minY = pos.getY(), minZ = pos.getZ();
        int maxX = pos.getX(), maxY = pos.getY(), maxZ = pos.getZ();
        for (BlockPos block : blocks) {
            minX = Math.min(minX, block.getX());
            minY = Math.min(minY, block.getY());
            minZ = Math.min(minZ, block.getZ());
            maxX = Math.max(maxX, block.getX());
            maxY = Math.max(maxY, block.getY());
            maxZ = Math.max(maxZ, block.getZ());
        }
        BoundingBox3i bounds = new BoundingBox3i(minX - 1, minY - 1, minZ - 1, maxX + 2, maxY + 2, maxZ + 2);

        ServerSubLevel subLevel = SubLevelAssemblyHelper.assembleBlocks(level, target, blocks, bounds);
        if (subLevel == null || subLevel.getMassTracker().isInvalid()) {
            this.message(player, "astrodock.message.physics_assembler.failed");
            return;
        }

        // The anchor was the target block, so the assembler now sits in the
        // plot at the plot anchor plus the same offset it had in the world.
        // Its block entity also moved into the plot; store the link there
        // and switch the lever on inside the plot.
        BlockPos plotAnchor = subLevel.getPlot().getCenterBlock();
        BlockPos plotAssemblerPos = plotAnchor.offset(pos.subtract(target));
        if (level.getBlockEntity(plotAssemblerPos) instanceof PhysicsAssemblerBlockEntity plotAssembler) {
            plotAssembler.setSubLevel(subLevel.getUniqueId(), plotAnchor);
            if (!glueAreas.isEmpty()) {
                GlueData.Area union = GlueData.unionBox(glueAreas);
                if (union != null) {
                    // Store the glue box relative to the suction target (the
                    // anchor that lands at the plot centre), NOT relative to
                    // the plot anchor: the union is in world coordinates, so
                    // subtracting the plot anchor mixed the two spaces and
                    // restored the area far away from the blocks. Relative to
                    // the target it matches the plot offset exactly, and on
                    // disassembly it is added to the goal (where the target
                    // block is restored).
                    plotAssembler.setGlueBox(union.min().subtract(target), union.max().subtract(target));
                    AstroDock.LOGGER.debug("[astrodock-glue] stored glue box {}..{} relative to target {}",
                            union.min(), union.max(), target);
                }
                glueData.removeAreas(glueAreas);
            }
        }
        level.setBlock(plotAssemblerPos, state.setValue(POWERED, true), Block.UPDATE_ALL);
        level.playSound(null, pos, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 1.0F, 1.0F);
        this.message(player, "astrodock.message.physics_assembler.assembled", groupBlocks.size());
    }

    private void disassemble(ServerLevel level, BlockState state, BlockPos pos, Player player, PhysicsAssemblerBlockEntity assembler) {
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) {
            this.message(player, "astrodock.message.physics_assembler.failed");
            return;
        }

        UUID subLevelId = assembler.getSubLevelId();
        BlockPos plotAnchor = assembler.getPlotAnchor();
        SubLevel subLevel = subLevelId != null ? container.getSubLevel(subLevelId) : null;
        ServerSubLevel serverSubLevel;
        if (subLevel instanceof ServerSubLevel found) {
            serverSubLevel = found;
            if (plotAnchor == null) {
                plotAnchor = found.getPlot().getCenterBlock();
            }
        } else {
            // The assembler's stored link can be missing or stale (for
            // example after several physicalize/disassemble cycles with the
            // same assembler, or when the assembler was broken off and
            // placed against the body again). Recover from the sub-level
            // containing the clicked block: for bodies assembled by this
            // block, the anchor block sits at the plot centre.
            SubLevel containing = Sable.HELPER.getContaining(level, pos);
            if (containing instanceof ServerSubLevel containingServer) {
                serverSubLevel = containingServer;
                subLevelId = containingServer.getUniqueId();
                plotAnchor = containingServer.getPlot().getCenterBlock();
                AstroDock.LOGGER.warn("[astrodock-disassemble] assembler link missing/stale at {}, recovered sub-level {} via containing sub-level",
                        pos, subLevelId);
            } else {
                boolean hadLink = assembler.getSubLevelId() != null;
                assembler.clearSubLevel();
                level.setBlock(pos, state.setValue(POWERED, false), Block.UPDATE_ALL);
                this.message(player, hadLink
                        ? "astrodock.message.physics_assembler.sub_level_not_found"
                        : "astrodock.message.physics_assembler.no_sub_level");
                return;
            }
        }

        RigidBodyHandle handle = RigidBodyHandle.of(serverSubLevel);
        if (handle != null && handle.getLinearVelocity(new Vector3d()).lengthSquared() > MAX_DISASSEMBLY_VELOCITY_SQUARED) {
            this.message(player, "astrodock.message.physics_assembler.too_fast");
            return;
        }

        LevelPlot plot = serverSubLevel.getPlot();
        List<BlockPos> blocks = collectPlotBlocks(level, plot);

        if (blocks.isEmpty()) {
            this.message(player, "astrodock.message.physics_assembler.no_blocks");
            return;
        }

        BlockPos glueMinRel = assembler.hasGlueBox() ? assembler.getGlueMinRel() : null;
        BlockPos glueMaxRel = assembler.hasGlueBox() ? assembler.getGlueMaxRel() : null;
        BlockPos goal = BlockPos.containing(serverSubLevel.logicalPose().transformPosition(Vec3.atCenterOf(plotAnchor)));
        SubLevelAssemblyHelper.AssemblyTransform transform =
                new SubLevelAssemblyHelper.AssemblyTransform(plotAnchor, goal, 0, Rotation.NONE, level);

        // The assembler was physicalized together with the block, so after the
        // move it reappears in the world at the goal plus its offset inside
        // the plot. (Assemblers linked from the world, from older saves,
        // never left the clicked position.)
        BlockPos assemblerWorldPos = Sable.HELPER.getContaining(level, pos) == serverSubLevel
                ? goal.offset(pos.subtract(plotAnchor))
                : pos;

        SubLevelAssemblyHelper.moveBlocks(level, transform, blocks);
        SubLevelAssemblyHelper.moveTrackingPoints(level, plot.getBoundingBox(), null, transform);
        try {
            container.removeSubLevel(serverSubLevel, SubLevelRemovalReason.REMOVED);
        } catch (Exception e) {
            // The sub-level may already have been removed by the move; only
            // report it if it is actually still around afterwards (below).
            AstroDock.LOGGER.error("[astrodock-disassemble] removeSubLevel failed for {}: {}",
                    subLevelId, e.toString());
        }
        if (subLevelId != null && container.getSubLevel(subLevelId) != null) {
            List<BlockPos> remaining = collectPlotBlocks(level, plot);
            AstroDock.LOGGER.error(
                    "[astrodock-disassemble] sub-level {} still exists after disassembly with {} block(s) left in the plot: {}",
                    subLevelId, remaining.size(), remaining);
        }
        AstroDock.LOGGER.info("[astrodock-disassemble] moved {} block(s) out of sub-level {}",
                blocks.size(), subLevelId);

        assembler.clearSubLevel();
        BlockState worldAssemblerState = level.getBlockState(assemblerWorldPos);
        if (worldAssemblerState.is(AstroDock.PHYSICS_ASSEMBLER.get())) {
            if (level.getBlockEntity(assemblerWorldPos) instanceof PhysicsAssemblerBlockEntity worldAssembler) {
                worldAssembler.clearSubLevel();
            }
            level.setBlock(assemblerWorldPos, worldAssemblerState.setValue(POWERED, false), Block.UPDATE_ALL);
        }
        if (glueMinRel != null && glueMaxRel != null) {
            GlueData.Area restored = new GlueData.Area(goal.offset(glueMinRel), goal.offset(glueMaxRel));
            GlueData.get(level).addArea(restored);
            AstroDock.LOGGER.debug("[astrodock-glue] restored glue box {} at goal {}", restored, goal);
        }
        level.playSound(null, assemblerWorldPos, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 1.0F, 1.0F);
        this.message(player, "astrodock.message.physics_assembler.disassembled", blocks.size());
    }

    /**
     * Every non-air block in the sub-level's plot. Scans the full height of
     * every loaded plot chunk (plus the centre chunk) instead of trusting
     * the per-chunk bounding boxes, which can be stale: a missed block would
     * stay behind in the plot and remain physicalized after disassembly.
     */
    private static List<BlockPos> collectPlotBlocks(ServerLevel level, LevelPlot plot) {
        Map<ChunkPos, PlotChunkHolder> holders = new LinkedHashMap<>();
        for (PlotChunkHolder holder : plot.getLoadedChunks()) {
            if (holder != null && holder.getPos() != null) {
                holders.put(holder.getPos(), holder);
            }
        }
        PlotChunkHolder center = plot.getChunkHolder(plot.toLocal(plot.getCenterChunk()));
        if (center != null && center.getPos() != null) {
            holders.put(center.getPos(), center);
        }
        List<BlockPos> blocks = new ArrayList<>();
        int minY = level.getMinBuildHeight();
        int maxY = level.getMaxBuildHeight();
        for (PlotChunkHolder holder : holders.values()) {
            int baseX = holder.getPos().getMinBlockX();
            int baseZ = holder.getPos().getMinBlockZ();
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    for (int y = minY; y < maxY; y++) {
                        BlockPos plotPos = new BlockPos(baseX + x, y, baseZ + z);
                        if (!level.getBlockState(plotPos).isAir()) {
                            blocks.add(plotPos);
                        }
                    }
                }
            }
        }
        return blocks;
    }

    private void message(Player player, String key, Object... args) {
        player.displayClientMessage(Component.translatable(key, args), true);
    }
}
