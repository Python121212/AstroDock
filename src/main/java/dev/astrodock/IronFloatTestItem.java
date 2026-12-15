package dev.astrodock;

import com.mojang.logging.LogUtils;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import dev.ryanhcode.sable.companion.math.Pose3d;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3dc;
import org.slf4j.Logger;

/** Reusable deployer for iron hulls and a solid control; it never duplicates vanilla iron. */
public final class IronFloatTestItem extends Item {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String SMALL_MODE_KEY = "astrodock_iron_float_small";
    private static final int COOLDOWN = 20;
    private static final int MODE_COOLDOWN = 8;

    public IronFloatTestItem(final Properties properties) {
        super(properties.stacksTo(1));
    }

    @Override
    public void appendHoverText(final ItemStack stack, final TooltipContext context, final List<Component> tooltip,
                                final TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.astrodock.iron_float_test.use").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("tooltip.astrodock.iron_float_test.small").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("tooltip.astrodock.iron_float_test.solid").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("tooltip.astrodock.iron_float_test.physics").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("tooltip.astrodock.iron_float_test.water").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable(smallMode(stack)
                ? "tooltip.astrodock.iron_float_test.current_small" : "tooltip.astrodock.iron_float_test.current_large")
                .withStyle(ChatFormatting.AQUA));
    }

    @Override
    public InteractionResultHolder<ItemStack> use(final Level level, final Player player, final InteractionHand hand) {
        final ItemStack stack = player.getItemInHand(hand);
        if (player.isSpectator() || player.getCooldowns().isOnCooldown(this)) {
            return InteractionResultHolder.pass(stack);
        }
        final BlockHitResult hit = getPlayerPOVHitResult(level, player, ClipContext.Fluid.ANY);
        if (hit.getType() == HitResult.Type.MISS && player.isSecondaryUseActive()) {
            if (player instanceof ServerPlayer serverPlayer) {
                final boolean small = toggleSize(stack);
                player.getCooldowns().addCooldown(this, MODE_COOLDOWN);
                serverPlayer.getInventory().setChanged();
                serverPlayer.containerMenu.broadcastChanges();
                message(serverPlayer, small ? "mode_small" : "mode_large");
            }
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
        }
        if (hit.getType() != HitResult.Type.BLOCK || !isWater(level, hit.getBlockPos())) {
            if (player instanceof ServerPlayer serverPlayer) {
                message(serverPlayer, "water");
            }
            return InteractionResultHolder.pass(stack);
        }
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return InteractionResultHolder.sidedSuccess(stack, true);
        }
        if (!player.getAbilities().mayBuild) {
            message(serverPlayer, "blocked");
            return InteractionResultHolder.fail(stack);
        }
        final ServerLevel serverLevel = serverPlayer.serverLevel();
        if (SubLevelContainer.getContainer(serverLevel) == null) {
            message(serverPlayer, "unavailable");
            return InteractionResultHolder.fail(stack);
        }
        final IronFloatTestShape.Mode mode = IronFloatTestShape.selection(smallMode(stack), player.isSecondaryUseActive());
        final BlockPos surface = surface(serverLevel, hit.getBlockPos());
        if (mode.large() && !hasWaterDepth(serverLevel, surface, mode)) {
            message(serverPlayer, "shallow");
            return InteractionResultHolder.fail(stack);
        }
        final BlockPos anchor = anchor(serverLevel, serverPlayer, surface, mode);
        if (anchor == null) {
            message(serverPlayer, mode.large() ? "blocked_large" : "blocked");
            return InteractionResultHolder.fail(stack);
        }
        if (!spawn(serverLevel, anchor, mode)) {
            message(serverPlayer, "unavailable");
            return InteractionResultHolder.fail(stack);
        }
        player.getCooldowns().addCooldown(this, COOLDOWN);
        level.playSound(null, surface, SoundEvents.BUCKET_EMPTY, SoundSource.PLAYERS, 0.65F, 0.8F);
        message(serverPlayer, mode.large() ? "spawned_large" : mode.solid() ? "spawned_solid" : "spawned_hollow");
        return InteractionResultHolder.sidedSuccess(stack, false);
    }

    private static boolean smallMode(final ItemStack stack) {
        return stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).contains(SMALL_MODE_KEY);
    }

    private static boolean toggleSize(final ItemStack stack) {
        final boolean nextSmall = !smallMode(stack);
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> {
            if (nextSmall) {
                tag.putBoolean(SMALL_MODE_KEY, true);
            } else {
                tag.remove(SMALL_MODE_KEY);
            }
        });
        return nextSmall;
    }

    private static BlockPos surface(final ServerLevel level, final BlockPos hit) {
        BlockPos pos = hit.immutable();
        while (pos.getY() < level.getMaxBuildHeight() - 1) {
            final BlockPos above = pos.above();
            if (!isWater(level, above)) {
                break;
            }
            pos = above;
        }
        return pos;
    }

    private static BlockPos anchor(final ServerLevel level, final ServerPlayer player, final BlockPos surface,
                                   final IronFloatTestShape.Mode mode) {
        if (Sable.HELPER.getContaining(level, surface) != null) {
            return null;
        }
        if (mode.large()) {
            final BlockPos candidate = surface.below(mode.initialDepth());
            return isWaterFootprint(level, candidate, mode) && clear(level, player, candidate, mode) ? candidate : null;
        }
        final BlockPos deeper = surface.below();
        if (isWaterFootprint(level, deeper, mode) && clear(level, player, deeper, mode)) {
            return deeper;
        }
        if (isWaterFootprint(level, surface, mode) && clear(level, player, surface, mode)) {
            return surface;
        }
        return null;
    }

    private static boolean hasWaterDepth(final ServerLevel level, final BlockPos surface,
                                         final IronFloatTestShape.Mode mode) {
        final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int y = 0; y < mode.minimumWaterDepth(); y++) {
            for (int z = -mode.depth() / 2; z <= mode.depth() / 2; z++) {
                for (int x = -mode.width() / 2; x <= mode.width() / 2; x++) {
                    pos.set(surface.getX() + x, surface.getY() - y, surface.getZ() + z);
                    if (!isWater(level, pos)) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    private static boolean isWaterFootprint(final ServerLevel level, final BlockPos anchor,
                                            final IronFloatTestShape.Mode mode) {
        final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int z = -mode.depth() / 2; z <= mode.depth() / 2; z++) {
            for (int x = -mode.width() / 2; x <= mode.width() / 2; x++) {
                pos.set(anchor.getX() + x, anchor.getY(), anchor.getZ() + z);
                if (!isWater(level, pos)) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean clear(final ServerLevel level, final ServerPlayer player, final BlockPos anchor,
                                 final IronFloatTestShape.Mode mode) {
        final double x = anchor.getX();
        final double y = anchor.getY();
        final double z = anchor.getZ();
        final double halfWidth = mode.width() / 2.0;
        final double halfDepth = mode.depth() / 2.0;
        final BoundingBox3d bounds = new BoundingBox3d(x - halfWidth + 0.5, y, z - halfDepth + 0.5,
                x + halfWidth + 0.5, y + mode.height() + 1, z + halfDepth + 0.5);
        for (final var ignored : Sable.HELPER.getAllIntersecting(level, bounds)) {
            return false;
        }
        final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int dy = 0; dy <= mode.height(); dy++) {
            for (int dz = -mode.depth() / 2; dz <= mode.depth() / 2; dz++) {
                for (int dx = -mode.width() / 2; dx <= mode.width() / 2; dx++) {
                    pos.set(anchor.getX() + dx, anchor.getY() + dy, anchor.getZ() + dz);
                    if (!canOccupy(level, player, pos)) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    private static boolean canOccupy(final ServerLevel level, final ServerPlayer player, final BlockPos pos) {
        return pos.getY() >= level.getMinBuildHeight() && pos.getY() < level.getMaxBuildHeight()
                && level.isLoaded(pos) && level.getWorldBorder().isWithinBounds(pos) && level.mayInteract(player, pos)
                && Sable.HELPER.getContaining(level, pos) == null
                && (level.getBlockState(pos).isAir() || isWater(level, pos));
    }

    private static boolean isWater(final Level level, final BlockPos pos) {
        if (pos.getY() < level.getMinBuildHeight() || pos.getY() >= level.getMaxBuildHeight() || !level.isLoaded(pos)) {
            return false;
        }
        final BlockState state = level.getBlockState(pos);
        return state.getBlock() instanceof LiquidBlock && state.getFluidState().is(FluidTags.WATER);
    }

    private static boolean spawn(final ServerLevel level, final BlockPos anchor, final IronFloatTestShape.Mode mode) {
        final ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) {
            return false;
        }
        final Vec3 worldAnchor = Vec3.atCenterOf(anchor);
        final Pose3d pose = new Pose3d();
        pose.position().set(worldAnchor.x, worldAnchor.y, worldAnchor.z);
        final ServerSubLevel body;
        try {
            body = (ServerSubLevel) container.allocateNewSubLevel(pose);
        } catch (final RuntimeException exception) {
            LOGGER.warn("Cannot allocate a Sable plot for the iron float test", exception);
            return false;
        }
        try {
            final var plot = body.getPlot();
            final BlockPos center = plot.getCenterBlock();
            if (center.getY() + mode.height() - 1 >= level.getMaxBuildHeight()) {
                cleanup(container, body);
                return false;
            }
            plot.newEmptyChunk(plot.getCenterChunk());
            final var accessor = plot.getEmbeddedLevelAccessor();
            for (final IronFloatTestShape.Cell cell : IronFloatTestShape.blocks(mode)) {
                final BlockPos pos = new BlockPos(cell.x(), cell.y(), cell.z());
                final ChunkPos chunk = new ChunkPos(center.offset(pos));
                if (plot.getChunkHolder(plot.toLocal(chunk)) == null) {
                    plot.newEmptyChunk(chunk);
                }
                if (!accessor.setBlock(pos, AstroDock.IRON_FLOAT_TEST_BLOCK.get().defaultBlockState(), Block.UPDATE_ALL)) {
                    cleanup(container, body);
                    return false;
                }
            }
            final Vector3dc massCenter = body.getSelfMassTracker().getCenterOfMass();
            if (body.isRemoved() || massCenter == null || body.getSelfMassTracker().isInvalid()) {
                cleanup(container, body);
                return false;
            }
            body.updateMergedMassData(1.0f);
            final Pose3d logical = body.logicalPose();
            logical.rotationPoint().set(massCenter);
            logical.position().set(worldAnchor.x + massCenter.x() - center.getX() - 0.5,
                    worldAnchor.y + massCenter.y() - center.getY() - 0.5,
                    worldAnchor.z + massCenter.z() - center.getZ() - 0.5);
            container.physicsSystem().getPipeline().teleport(body, logical.position(), logical.orientation());
            container.physicsSystem().getPipeline().onStatsChanged(body);
            body.updateLastPose();
            body.updateBoundingBox();
            IronFloatTestWater.mark(body, mode);
            PhysicsAssemblerBodies.markManaged(container, body);
            return true;
        } catch (final RuntimeException exception) {
            cleanup(container, body);
            LOGGER.warn("Cannot spawn the iron float test", exception);
            return false;
        }
    }

    private static void cleanup(final ServerSubLevelContainer container, final ServerSubLevel body) {
        if (container.getSubLevel(body.getUniqueId()) != body) {
            return;
        }
        try {
            PhysicsAssemblerBodies.release(container, body);
        } catch (final RuntimeException exception) {
            LOGGER.warn("Cannot release the failed iron float test", exception);
        }
        try {
            container.removeSubLevel(body, SubLevelRemovalReason.REMOVED);
        } catch (final RuntimeException exception) {
            body.markRemoved();
            LOGGER.warn("Cannot remove the failed iron float test", exception);
        }
    }

    private static void message(final ServerPlayer player, final String suffix) {
        player.displayClientMessage(Component.translatable("message.astrodock.iron_float_test." + suffix), true);
    }
}
