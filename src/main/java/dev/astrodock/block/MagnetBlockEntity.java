package dev.astrodock.block;

import dev.astrodock.AstroDock;
import dev.astrodock.util.ConnectedBlocks;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.block.BlockEntitySubLevelActor;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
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
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;

/**
 * Pulls dropped iron items towards the poles of its {@link MagnetBlock}.
 * <p>
 * Magnet blocks that share a face form one magnet: every extra block widens the reach and
 * strengthens the pull. The magnet also works while it is part of a Sable sub-level, so a
 * physicalized magnet keeps attracting items while it moves or spins.
 */
public final class MagnetBlockEntity extends BlockEntity implements BlockEntitySubLevelActor {
    /** Items in this tag are attracted even when their registry name does not contain "iron". */
    private static final TagKey<Item> ATTRACTABLE = TagKey.create(Registries.ITEM,
            ResourceLocation.fromNamespaceAndPath(AstroDock.MODID, "magnet_attractable"));
    private static final double BASE_RANGE = 6.0;
    private static final double RANGE_PER_EXTRA_BLOCK = 2.0;
    /** Spring constant of the pull, per tick. */
    private static final double SPRING = 0.09;
    /** Velocities above this are damped so items glide in instead of overshooting. */
    private static final double DAMPING = 0.16;
    private static final double SETTLE_DISTANCE = 0.85;
    private static final double MAX_SPEED = 1.8;
    private static final int MAX_STRENGTH = 16;
    private static final int STRENGTH_INTERVAL = 10;
    private static final String STRENGTH_KEY = "MagnetStrength";

    private int strength = 1;
    /** Last strength the goggles were told about. */
    private int syncedStrength = -1;
    private long strengthCheckedAt = Long.MIN_VALUE;

    public MagnetBlockEntity(BlockPos pos, BlockState state) {
        super(AstroDock.MAGNET_BLOCK_ENTITY.get(), pos, state);
    }

    @Override
    public void setLevel(Level level) {
        super.setLevel(level);
        if (level instanceof ServerLevel) {
            MagnetRegistry.add(this);
        }
    }

    @Override
    public void setRemoved() {
        MagnetRegistry.remove(this);
        super.setRemoved();
    }

    /** Centre of the magnet in world space, also correct while it sits on a moving sub-level. */
    public Vector3d worldCenter() {
        Vector3d center = new Vector3d(worldPosition.getX() + 0.5, worldPosition.getY() + 0.5,
                worldPosition.getZ() + 0.5);
        SubLevel body = containingBody();
        if (body != null) {
            body.logicalPose().transformPosition(center);
        }
        return center;
    }

    /** Direction the north pole points at, in world space. */
    public Vector3d worldAxis() {
        Direction facing = getBlockState().getValue(MagnetBlock.FACING);
        Vector3d axis = new Vector3d(facing.getStepX(), facing.getStepY(), facing.getStepZ());
        SubLevel body = containingBody();
        if (body != null) {
            body.logicalPose().orientation().transform(axis);
            axis.normalize();
        }
        return axis;
    }

    private SubLevel containingBody() {
        Level currentLevel = getLevel();
        return currentLevel == null ? null : Sable.HELPER.getContaining(currentLevel, worldPosition);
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

    /** Amount of magnet blocks in this connected group, including this one. */
    public int getStrength() {
        return strength;
    }

    private void tickServer(ServerLevel level) {
        int magnetStrength = refreshStrength(level);
        double range = BASE_RANGE + RANGE_PER_EXTRA_BLOCK * (magnetStrength - 1);

        Vector3d center = worldCenter();
        Vector3d axis = worldAxis();

        AABB area = new AABB(center.x - range, center.y - range, center.z - range,
                center.x + range, center.y + range, center.z + range);
        for (ItemEntity item : level.getEntitiesOfClass(ItemEntity.class, area)) {
            if (!isAttractable(item.getItem())) {
                continue;
            }
            pull(item, center, axis, range, magnetStrength);
        }
    }

    private int refreshStrength(ServerLevel level) {
        long now = level.getGameTime();
        if (strengthCheckedAt == Long.MIN_VALUE || now < strengthCheckedAt
                || now - strengthCheckedAt >= STRENGTH_INTERVAL) {
            strengthCheckedAt = now;
            strength = Math.max(1, ConnectedBlocks.count(level, worldPosition,
                    state -> state.getBlock() instanceof MagnetBlock, MAX_STRENGTH));
            if (strength != syncedStrength) {
                syncedStrength = strength;
                level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
            }
        }
        return strength;
    }

    /**
     * Pulls one item towards the closest pole with a spring-damper.
     * <p>
     * The target point slides smoothly between the two pole faces instead of jumping from one pole
     * to the other, and the item keeps its own velocity (only damped), which is what stopped the
     * stutter while a magnet moved or rotated.
     */
    private static void pull(ItemEntity item, Vector3d center, Vector3d axis, double range, int strength) {
        Vec3 position = item.position();
        double offsetX = position.x - center.x;
        double offsetY = position.y - center.y;
        double offsetZ = position.z - center.z;
        double along = offsetX * axis.x + offsetY * axis.y + offsetZ * axis.z;

        // tanh blends the target from the centre towards a pole face without a discontinuity.
        double poleBlend = Math.tanh(along * 3.0) * 0.5;
        double targetX = center.x + axis.x * poleBlend;
        double targetY = center.y + axis.y * poleBlend;
        double targetZ = center.z + axis.z * poleBlend;

        double distance = Math.sqrt(square(targetX - position.x) + square(targetY - position.y)
                + square(targetZ - position.z));
        if (distance < 1.0E-4) {
            return;
        }
        if (distance < SETTLE_DISTANCE) {
            // Stop the item from buzzing where it touches the magnet.
            item.setDeltaMovement(item.getDeltaMovement().scale(0.85));
            return;
        }

        double gain = SPRING * (1.0 + 0.35 * (strength - 1))
                * (0.4 + 0.6 * (1.0 - Math.min(1.0, distance / range)));
        Vec3 direction = new Vec3(targetX - position.x, targetY - position.y, targetZ - position.z)
                .scale(gain / distance);
        Vec3 velocity = item.getDeltaMovement().add(direction).scale(1.0 - DAMPING * 0.5);
        double speed = velocity.length();
        if (speed > MAX_SPEED) {
            velocity = velocity.scale(MAX_SPEED / speed);
        }
        item.setDeltaMovement(velocity);
        item.hurtMarked = true;
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        tag.putInt(STRENGTH_KEY, strength);
        return tag;
    }

    @Override
    public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt(STRENGTH_KEY, strength);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains(STRENGTH_KEY)) {
            strength = Math.max(1, tag.getInt(STRENGTH_KEY));
        }
    }

    private static double square(double value) {
        return value * value;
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
