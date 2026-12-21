package com.python121212.astrodock.block.entity;

import java.util.UUID;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

public class PhysicsAssemblerBlockEntity extends BlockEntity {
    @Nullable
    private UUID subLevelId;
    @Nullable
    private BlockPos plotAnchor;

    public PhysicsAssemblerBlockEntity(BlockEntityType<PhysicsAssemblerBlockEntity> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    @Nullable
    public UUID getSubLevelId() {
        return this.subLevelId;
    }

    @Nullable
    public BlockPos getPlotAnchor() {
        return this.plotAnchor;
    }

    public void setSubLevel(@Nullable UUID subLevelId, @Nullable BlockPos plotAnchor) {
        this.subLevelId = subLevelId;
        this.plotAnchor = plotAnchor == null ? null : plotAnchor.immutable();
        this.setChanged();
    }

    public void clearSubLevel() {
        this.subLevelId = null;
        this.plotAnchor = null;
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
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        this.subLevelId = null;
        this.plotAnchor = null;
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
    }
}
