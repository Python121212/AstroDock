package com.python121212.astrodock.block.entity;

import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import com.python121212.astrodock.AstroDock;

public class PhysicsAssemblerBlockEntity extends BlockEntity {
    private UUID subLevelId;
    private BlockPos plotAnchor;
    // Glue area that was physicalized together with this assembler, stored
    // relative to the suction target block (the block that sits at the plot
    // centre) so it can be restored around the blocks at disassembly.
    private boolean hasGlueBox;
    private BlockPos glueMinRel;
    private BlockPos glueMaxRel;

    public PhysicsAssemblerBlockEntity(BlockPos pos, BlockState state) {
        super(AstroDock.PHYSICS_ASSEMBLER_TYPE.get(), pos, state);
    }

    public UUID getSubLevelId() {
        return this.subLevelId;
    }

    public BlockPos getPlotAnchor() {
        return this.plotAnchor;
    }

    public void setSubLevel(UUID subLevelId, BlockPos plotAnchor) {
        this.subLevelId = subLevelId;
        this.plotAnchor = plotAnchor == null ? null : plotAnchor.immutable();
        this.setChanged();
    }

    public void clearSubLevel() {
        this.subLevelId = null;
        this.plotAnchor = null;
        this.hasGlueBox = false;
        this.glueMinRel = null;
        this.glueMaxRel = null;
        this.setChanged();
    }

    public boolean hasGlueBox() {
        return this.hasGlueBox;
    }

    public BlockPos getGlueMinRel() {
        return this.glueMinRel;
    }

    public BlockPos getGlueMaxRel() {
        return this.glueMaxRel;
    }

    public void setGlueBox(BlockPos minRel, BlockPos maxRel) {
        this.hasGlueBox = true;
        this.glueMinRel = minRel.immutable();
        this.glueMaxRel = maxRel.immutable();
        this.setChanged();
    }

    public void clearGlueBox() {
        this.hasGlueBox = false;
        this.glueMinRel = null;
        this.glueMaxRel = null;
        this.setChanged();
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (this.subLevelId != null) {
            tag.putString("SubLevelId", this.subLevelId.toString());
        }
        if (this.plotAnchor != null) {
            tag.putIntArray("PlotAnchor", new int[] {
                    this.plotAnchor.getX(), this.plotAnchor.getY(), this.plotAnchor.getZ() });
        }
        if (this.hasGlueBox && this.glueMinRel != null && this.glueMaxRel != null) {
            tag.putBoolean("HasGlueBox", true);
            tag.putIntArray("GlueMinRel", new int[] {
                    this.glueMinRel.getX(), this.glueMinRel.getY(), this.glueMinRel.getZ() });
            tag.putIntArray("GlueMaxRel", new int[] {
                    this.glueMaxRel.getX(), this.glueMaxRel.getY(), this.glueMaxRel.getZ() });
        }
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        this.subLevelId = null;
        this.plotAnchor = null;
        this.hasGlueBox = false;
        this.glueMinRel = null;
        this.glueMaxRel = null;
        if (tag.contains("SubLevelId")) {
            try {
                this.subLevelId = UUID.fromString(tag.getString("SubLevelId"));
            } catch (IllegalArgumentException ignored) {
                this.subLevelId = null;
            }
        }
        if (tag.contains("PlotAnchor")) {
            int[] anchor = tag.getIntArray("PlotAnchor");
            if (anchor.length == 3) {
                this.plotAnchor = new BlockPos(anchor[0], anchor[1], anchor[2]);
            }
        }
        if (tag.getBoolean("HasGlueBox") && tag.contains("GlueMinRel") && tag.contains("GlueMaxRel")) {
            int[] min = tag.getIntArray("GlueMinRel");
            int[] max = tag.getIntArray("GlueMaxRel");
            if (min.length == 3 && max.length == 3) {
                this.hasGlueBox = true;
                this.glueMinRel = new BlockPos(min[0], min[1], min[2]);
                this.glueMaxRel = new BlockPos(max[0], max[1], max[2]);
            }
        }
    }
}
