package dev.astrodock.block;

import dev.astrodock.AstroDock;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.block.BlockEntitySubLevelActor;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;

/**
 * Pulls dropped iron items towards the poles of its {@link MagnetBlock}.
 * <p>
 * The magnet works both as a normal world block and while it is part of a Sable sub-level, so a
 * physicalized magnet keeps attracting items while it moves.
 */
public final class MagnetBlockEntity extends BlockEntity implements BlockEntitySubLevelActor {
    /** Items in this tag are attracted even when their registry name does not contain "iron". */
    private static final TagKey<Item> ATTRACTABLE = TagKey.create(Registries.ITEM,
            ResourceLocation.fromNamespaceAndPath(AstroDock.MODID, "magnet_attractable"));
    private static final double RANGE = 6.0;
    private static final double PULL_ACCELERATION = 0.085;
    /** Items closer than this are only slowed down, so they settle against the magnet. */
    private static final double SETTLE_DISTANCE = 0.75;
    private static final int SCAN_INTERVAL = 2;

    public MagnetBlockEntity(BlockPos pos, BlockState state) {
        super(AstroDock.MAGNET_BLOCK_ENTITY.get(), pos, state);
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, MagnetBlockEntity magnet) {
        if (level instanceof ServerLevel serverLevel) {
            magnet.tickServer(serverLevel);
        }
    }

    /** Magnets inside a sub-level are not chunk-ticked, so Sable ticks them here. */
    @Override
    public void sable$tick(ServerSubLevel subLevel) {
        tickServer(subLevel.getLevel());
    }

    private void tickServer(ServerLevel level) {
        if (level.getGameTime() % SCAN_INTERVAL != 0L) {
            return;
        }

        Direction facing = getBlockState().getValue(MagnetBlock.FACING);
        SubLevel containing = Sable.HELPER.getContaining(level, worldPosition);
        ServerSubLevel body = containing instanceof ServerSubLevel serverSubLevel ? serverSubLevel : null;

        Vector3d center = new Vector3d(worldPosition.getX() + 0.5, worldPosition.getY() + 0.5,
                worldPosition.getZ() + 0.5);
        Vector3d north = new Vector3d(center).add(facing.getStepX() * 0.5, facing.getStepY() * 0.5,
                facing.getStepZ() * 0.5);
        Vector3d south = new Vector3d(center).sub(facing.getStepX() * 0.5, facing.getStepY() * 0.5,
                facing.getStepZ() * 0.5);
        if (body != null) {
            // The block position is a plot coordinate, so lift everything into world space.
            body.logicalPose().transformPosition(center);
            body.logicalPose().transformPosition(north);
            body.logicalPose().transformPosition(south);
        }

        AABB area = new AABB(center.x - RANGE, center.y - RANGE, center.z - RANGE,
                center.x + RANGE, center.y + RANGE, center.z + RANGE);
        for (ItemEntity item : level.getEntitiesOfClass(ItemEntity.class, area)) {
            if (!isAttractable(item.getItem())) {
                continue;
            }
            pull(item, north, south);
        }
    }

    private static void pull(ItemEntity item, Vector3d north, Vector3d south) {
        Vec3 position = item.position();
        boolean towardsNorth = position.distanceToSqr(north.x, north.y, north.z)
                <= position.distanceToSqr(south.x, south.y, south.z);
        Vector3d target = towardsNorth ? north : south;

        Vec3 delta = new Vec3(target.x - position.x, target.y - position.y, target.z - position.z);
        double distance = delta.length();
        if (distance < 1.0E-4) {
            return;
        }
        if (distance < SETTLE_DISTANCE) {
            // Stop the item from buzzing inside the pole face.
            item.setDeltaMovement(item.getDeltaMovement().scale(0.4));
            return;
        }

        double strength = PULL_ACCELERATION * (1.0 - Math.min(1.0, distance / RANGE)) + 0.02;
        Vec3 acceleration = delta.scale(1.0 / distance).scale(strength);
        item.setDeltaMovement(item.getDeltaMovement().scale(0.82).add(acceleration));
        item.hurtMarked = true;
    }

    private static boolean isAttractable(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        if (stack.is(ATTRACTABLE)) {
            return true;
        }
        // Fallback for modded iron that is not covered by the common tags, e.g. "steel_iron_gear".
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return id.getPath().contains("iron");
    }
}
