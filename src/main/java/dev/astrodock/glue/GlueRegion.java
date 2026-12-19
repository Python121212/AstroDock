package dev.astrodock.glue;

import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.phys.AABB;

/**
 * One glued box, stored as two inclusive corners.
 * <p>
 * Everything inside the box is treated as a single object when a physics assembler pulls the
 * lever, which is how the super adhesive keeps a build from falling apart into single blocks.
 */
public record GlueRegion(BlockPos min, BlockPos max) {
    public static final StreamCodec<ByteBuf, GlueRegion> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, GlueRegion::min,
            BlockPos.STREAM_CODEC, GlueRegion::max,
            GlueRegion::new);

    /** Builds a region from any two corners, in any order. */
    public static GlueRegion of(final BlockPos first, final BlockPos second) {
        return new GlueRegion(
                new BlockPos(Math.min(first.getX(), second.getX()),
                        Math.min(first.getY(), second.getY()),
                        Math.min(first.getZ(), second.getZ())),
                new BlockPos(Math.max(first.getX(), second.getX()),
                        Math.max(first.getY(), second.getY()),
                        Math.max(first.getZ(), second.getZ())));
    }

    public boolean contains(final BlockPos pos) {
        return pos.getX() >= min.getX() && pos.getX() <= max.getX()
                && pos.getY() >= min.getY() && pos.getY() <= max.getY()
                && pos.getZ() >= min.getZ() && pos.getZ() <= max.getZ();
    }

    public boolean intersects(final GlueRegion other) {
        return min.getX() <= other.max.getX() && max.getX() >= other.min.getX()
                && min.getY() <= other.max.getY() && max.getY() >= other.min.getY()
                && min.getZ() <= other.max.getZ() && max.getZ() >= other.min.getZ();
    }

    /** Smallest box that holds both regions; used when two glued areas overlap. */
    public GlueRegion union(final GlueRegion other) {
        return of(new BlockPos(Math.min(min.getX(), other.min.getX()),
                        Math.min(min.getY(), other.min.getY()),
                        Math.min(min.getZ(), other.min.getZ())),
                new BlockPos(Math.max(max.getX(), other.max.getX()),
                        Math.max(max.getY(), other.max.getY()),
                        Math.max(max.getZ(), other.max.getZ())));
    }

    /** Amount of block positions inside the box. */
    public long volume() {
        return (long) (max.getX() - min.getX() + 1)
                * (max.getY() - min.getY() + 1)
                * (max.getZ() - min.getZ() + 1);
    }

    /** Box used for the green outline; inflated a hair so it does not fight with block edges. */
    public AABB outline() {
        return new AABB(min.getX() - 0.002, min.getY() - 0.002, min.getZ() - 0.002,
                max.getX() + 1.002, max.getY() + 1.002, max.getZ() + 1.002);
    }

    public Iterable<BlockPos> blocks() {
        return BlockPos.betweenClosed(min, max);
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putLong("Min", min.asLong());
        tag.putLong("Max", max.asLong());
        return tag;
    }

    public static GlueRegion load(final CompoundTag tag) {
        return new GlueRegion(BlockPos.of(tag.getLong("Min")), BlockPos.of(tag.getLong("Max")));
    }
}
