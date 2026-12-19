package dev.astrodock.block;

import dev.astrodock.glue.GlueData;
import dev.astrodock.glue.GlueRegion;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.BlockHitResult;

import java.util.ArrayList;
import java.util.List;

/** Physics Assembler that turns itself and its single supporting block into a Sable sub-level. */
public class PhysicsAssemblerBlock extends Block {
    public static final DirectionProperty FACING = BlockStateProperties.FACING;
    public static final BooleanProperty LEVER_RAISED = BooleanProperty.create("raised");
    /** Ceiling for one glued body, matching the largest selection the super adhesive accepts. */
    private static final int MAX_GLUED_BLOCKS = 1024;

    public PhysicsAssemblerBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState()
                .setValue(FACING, Direction.UP)
                .setValue(LEVER_RAISED, true));
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState()
                .setValue(FACING, context.getClickedFace())
                .setValue(LEVER_RAISED, true);
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, LEVER_RAISED);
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
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                                Player player, BlockHitResult hit) {
        boolean raised = !state.getValue(LEVER_RAISED);
        if (!level.isClientSide) {
            level.setBlock(pos, state.setValue(LEVER_RAISED, raised), Block.UPDATE_ALL);
            level.playSound(null, pos, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS,
                    0.3F, raised ? 0.65F : 0.55F);

            // Lowering the lever is the activation action. Move the mounted block and the
            // assembler together; other adjacent blocks are deliberately not gathered.
            if (!raised && level instanceof ServerLevel serverLevel) {
                physicalizeMountedBlock(serverLevel, pos, state.getValue(FACING), player);
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    private static void physicalizeMountedBlock(ServerLevel level, BlockPos assemblerPos, Direction facing,
                                                final Player player) {
        BlockPos targetPos = assemblerPos.relative(facing.getOpposite());
        if (!level.hasChunkAt(targetPos)) {
            return;
        }

        BlockState targetState = level.getBlockState(targetPos);
        if (targetState.isAir() || targetState.getDestroySpeed(level, targetPos) < 0.0F
                || Sable.HELPER.getContaining(level, targetPos) != null
                || Sable.HELPER.getContaining(level, assemblerPos) != null) {
            return;
        }

        // A bearing needs its facing block in the same body before it can split that
        // block off into a rotary joint. Other mounted blocks remain single-block.
        List<BlockPos> blocks = new ArrayList<>(List.of(targetPos.immutable(), assemblerPos.immutable()));
        boolean startBearing = false;
        if (targetState.getBlock() instanceof MechanicalBearingBlock) {
            BlockPos bearingTarget = targetPos.relative(targetState.getValue(MechanicalBearingBlock.FACING));
            if (!bearingTarget.equals(assemblerPos) && level.hasChunkAt(bearingTarget)) {
                BlockState attached = level.getBlockState(bearingTarget);
                if (!attached.isAir() && attached.getDestroySpeed(level, bearingTarget) >= 0.0F
                        && Sable.HELPER.getContaining(level, bearingTarget) == null) {
                    blocks.add(bearingTarget.immutable());
                    startBearing = true;
                }
            }
        }

        // Everything inside a glued box joins the same body, which is what keeps a build in one
        // piece instead of physicalizing only the block under the assembler.
        final GlueRegion glued = GlueData.get(level).regionContaining(targetPos);
        if (glued != null) {
            for (final BlockPos pos : glued.blocks()) {
                if (blocks.size() >= MAX_GLUED_BLOCKS) {
                    break;
                }
                if (pos.equals(assemblerPos) || !level.hasChunkAt(pos)) {
                    continue;
                }
                final BlockState state = level.getBlockState(pos);
                if (state.isAir() || state.getDestroySpeed(level, pos) < 0.0F
                        || Sable.HELPER.getContaining(level, pos) != null) {
                    continue;
                }
                blocks.add(pos.immutable());
            }
        }

        // Sable uses inclusive bounds; keep a one-block margin for tracking points.
        int minX = Math.min(targetPos.getX(), assemblerPos.getX()) - 1;
        int minY = Math.min(targetPos.getY(), assemblerPos.getY()) - 1;
        int minZ = Math.min(targetPos.getZ(), assemblerPos.getZ()) - 1;
        int maxX = Math.max(targetPos.getX(), assemblerPos.getX()) + 1;
        int maxY = Math.max(targetPos.getY(), assemblerPos.getY()) + 1;
        int maxZ = Math.max(targetPos.getZ(), assemblerPos.getZ()) + 1;
        for (BlockPos block : blocks) {
            minX = Math.min(minX, block.getX() - 1);
            minY = Math.min(minY, block.getY() - 1);
            minZ = Math.min(minZ, block.getZ() - 1);
            maxX = Math.max(maxX, block.getX() + 1);
            maxY = Math.max(maxY, block.getY() + 1);
            maxZ = Math.max(maxZ, block.getZ() + 1);
        }
        BoundingBox3i bounds = new BoundingBox3i(minX, minY, minZ, maxX, maxY, maxZ);

        try {
            var subLevel = SubLevelAssemblyHelper.assembleBlocks(level, targetPos, blocks, bounds);
            if (glued != null) {
                player.displayClientMessage(Component.translatable("message.astrodock.assemble_glued",
                        blocks.size()), true);
            }
            if (startBearing && level.getBlockEntity(subLevel.getPlot().getCenterBlock())
                    instanceof MechanicalBearingBlockEntity bearing) {
                bearing.toggleAssembly(level, targetState.getValue(MechanicalBearingBlock.FACING));
            }
        } catch (RuntimeException exception) {
            player.displayClientMessage(Component.translatable("message.astrodock.assemble_failed"), true);
            // A block with unsupported Sable physics data should not crash the server.
            dev.astrodock.AstroDock.LOGGER.error(
                    "Could not physicalize assembler and mounted block at {} and {}", assemblerPos, targetPos, exception);
        }
    }
}
