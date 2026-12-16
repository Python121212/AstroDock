package dev.astrodock;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Remembers the redstone state so a physicalized bearing resumes spinning after a reload. */
public final class MechanicalBearingBlockEntity extends BlockEntity {
    private boolean powered;
    /** Game time of the last spin-start attempt; transient back-off for the polling ticker. */
    long lastStartAttempt;

    public MechanicalBearingBlockEntity(final BlockPos pos, final BlockState state) {
        super(AstroDock.MECHANICAL_BEARING_ENTITY.get(), pos, state);
    }

    public boolean isPowered() {
        return this.powered;
    }

    void setPowered(final boolean powered) {
        if (this.powered != powered) {
            this.powered = powered;
            this.setChanged();
        }
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (this.level instanceof ServerLevel serverLevel) {
            MechanicalBearing.onLoad(serverLevel, this.worldPosition);
        }
    }

    /** Game-tick entry point from the block's ticker; see {@link MechanicalBearing#poll}. */
    static void serverTick(final Level level, final BlockPos pos, final MechanicalBearingBlockEntity bearing) {
        if (level instanceof ServerLevel serverLevel) {
            MechanicalBearing.poll(serverLevel, pos, bearing);
        }
    }

    @Override
    protected void saveAdditional(final CompoundTag tag, final HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putBoolean("powered", this.powered);
    }

    @Override
    protected void loadAdditional(final CompoundTag tag, final HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        this.powered = tag.getBoolean("powered");
    }
}
