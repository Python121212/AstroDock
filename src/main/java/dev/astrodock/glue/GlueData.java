package dev.astrodock.glue;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.List;

/** Per-level list of glued boxes, saved with the world. */
public class GlueData extends SavedData {
    private static final String NAME = "astrodock_glue";
    private static final String REGIONS_KEY = "Regions";

    private final List<GlueRegion> regions = new ArrayList<>();

    public static GlueData get(final ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(
                new SavedData.Factory<>(GlueData::new, GlueData::load, null), NAME);
    }

    private static GlueData load(final CompoundTag tag, final HolderLookup.Provider registries) {
        GlueData data = new GlueData();
        ListTag list = tag.getList(REGIONS_KEY, Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            data.regions.add(GlueRegion.load(list.getCompound(i)));
        }
        return data;
    }

    @Override
    public CompoundTag save(final CompoundTag tag, final HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (final GlueRegion region : this.regions) {
            list.add(region.save());
        }
        tag.put(REGIONS_KEY, list);
        return tag;
    }

    public List<GlueRegion> regions() {
        return List.copyOf(this.regions);
    }

    /** The region the given block belongs to, or {@code null} when the block is not glued. */
    public GlueRegion regionContaining(final BlockPos pos) {
        for (final GlueRegion region : this.regions) {
            if (region.contains(pos)) {
                return region;
            }
        }
        return null;
    }

    /**
     * Glues a new box. Boxes that overlap are merged into one, so a build made of several
     * overlapping selections still assembles as a single object.
     */
    public GlueRegion add(final GlueRegion region) {
        GlueRegion merged = region;
        boolean absorb = true;
        while (absorb) {
            absorb = false;
            for (final GlueRegion existing : List.copyOf(this.regions)) {
                if (merged.intersects(existing)) {
                    merged = merged.union(existing);
                    this.regions.remove(existing);
                    absorb = true;
                    break;
                }
            }
        }
        this.regions.add(merged);
        setDirty();
        return merged;
    }

    /** Removes the box that holds {@code pos}; returns {@code false} when nothing was glued there. */
    public boolean removeContaining(final BlockPos pos) {
        final GlueRegion region = regionContaining(pos);
        if (region == null) {
            return false;
        }
        this.regions.remove(region);
        setDirty();
        return true;
    }

    /** Drops every glued box in the level. */
    public void clear() {
        if (!this.regions.isEmpty()) {
            this.regions.clear();
            setDirty();
        }
    }

    /** Drops every box whose centre is within {@code radius} blocks of {@code centre}. */
    public int removeWithin(final BlockPos centre, final int radius) {
        int removed = 0;
        final double limit = (double) radius * radius;
        for (final GlueRegion region : List.copyOf(this.regions)) {
            final BlockPos middle = new BlockPos(
                    (region.min().getX() + region.max().getX()) / 2,
                    (region.min().getY() + region.max().getY()) / 2,
                    (region.min().getZ() + region.max().getZ()) / 2);
            if (middle.distSqr(centre) <= limit) {
                this.regions.remove(region);
                removed++;
            }
        }
        if (removed > 0) {
            setDirty();
        }
        return removed;
    }

    /** Regions whose faces are within {@code radius} blocks, for the green outline near the player. */
    public List<GlueRegion> near(final BlockPos pos, final int radius) {
        final List<GlueRegion> result = new ArrayList<>();
        for (final GlueRegion region : this.regions) {
            if (region.min().getX() - radius <= pos.getX() && region.max().getX() + radius >= pos.getX()
                    && region.min().getY() - radius <= pos.getY() && region.max().getY() + radius >= pos.getY()
                    && region.min().getZ() - radius <= pos.getZ() && region.max().getZ() + radius >= pos.getZ()) {
                result.add(region);
            }
        }
        return result;
    }
}
