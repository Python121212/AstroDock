package dev.astrodock.block;

import dev.astrodock.AstroDock;
import dev.astrodock.util.ConnectedBlocks;
import dev.ryanhcode.sable.api.block.BlockEntitySubLevelActor;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Collects charge from the magnetic field of nearby magnets.
 * <p>
 * Turns grow with the amount of connected coil blocks, so stacking coils makes the same field
 * produce more charge. The stored energy is exposed through {@link #getEnergy()} for the coming
 * electricity system.
 */
public final class CoilBlockEntity extends BlockEntity implements BlockEntitySubLevelActor {
    private static final String ENERGY_KEY = "CoilEnergy";
    private static final int MAX_TURNS = 32;
    /** Magnets within this many blocks contribute to the field. */
    private static final int FIELD_RANGE = 4;
    private static final float CHARGE_PER_FIELD_TURN = 0.02F;
    private static final int UPDATE_INTERVAL = 10;

    private int turns = 1;
    private int field;
    private float energy;
    private long updatedAt = Long.MIN_VALUE;

    public CoilBlockEntity(BlockPos pos, BlockState state) {
        super(AstroDock.COIL_BLOCK_ENTITY.get(), pos, state);
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, CoilBlockEntity coil) {
        if (level instanceof ServerLevel serverLevel) {
            coil.tickServer(serverLevel);
        }
    }

    /** Coils inside a sub-level are not chunk-ticked, so Sable ticks them here. */
    @Override
    public void sable$tick(ServerSubLevel subLevel) {
        tickServer(subLevel.getLevel());
    }

    /** Amount of coil blocks in this connected group, including this one. */
    public int getTurns() {
        return turns;
    }

    /** Combined strength of the magnet blocks around this coil. */
    public int getField() {
        return field;
    }

    public float getEnergy() {
        return energy;
    }

    public float capacity() {
        return Math.max(1, field) * turns * 100.0F;
    }

    private void tickServer(ServerLevel level) {
        long now = level.getGameTime();
        if (updatedAt == Long.MIN_VALUE || now < updatedAt || now - updatedAt >= UPDATE_INTERVAL) {
            updatedAt = now;
            turns = Math.max(1, ConnectedBlocks.count(level, worldPosition,
                    state -> state.getBlock() instanceof CoilBlock, MAX_TURNS));
            field = measureField(level);
            setChanged();
        }

        if (field > 0) {
            float capacity = capacity();
            if (energy < capacity) {
                energy = Math.min(capacity, energy + CHARGE_PER_FIELD_TURN * field * turns);
                setChanged();
            }
        }
    }

    private int measureField(ServerLevel level) {
        int total = 0;
        int range = FIELD_RANGE;
        for (BlockPos pos : BlockPos.betweenClosed(worldPosition.offset(-range, -range, -range),
                worldPosition.offset(range, range, range))) {
            if (!(level.getBlockState(pos).getBlock() instanceof MagnetBlock)) {
                continue;
            }
            if (level.getBlockEntity(pos) instanceof MagnetBlockEntity magnet) {
                total += magnet.getStrength();
            }
        }
        return total;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putFloat(ENERGY_KEY, energy);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        energy = tag.getFloat(ENERGY_KEY);
    }
}
