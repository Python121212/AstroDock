package dev.astrodock.block;

import dev.astrodock.AstroDock;
import dev.astrodock.util.ConnectedBlocks;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.block.BlockEntitySubLevelActor;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.List;

/**
 * Turns the changing magnetic field of nearby magnets into charge.
 * <p>
 * The coil measures the magnetic flux through itself and converts the flux <em>change</em> into
 * energy, so a magnet has to move or spin: a magnet that stands still produces nothing. Connected
 * coils add turns, which multiplies the induced energy, and the stored charge can be read with a
 * comparator or with the mechanical goggles.
 */
public final class CoilBlockEntity extends BlockEntity implements BlockEntitySubLevelActor {
    private static final String ENERGY_KEY = "CoilEnergy";
    private static final String TURNS_KEY = "CoilTurns";
    private static final String FIELD_KEY = "CoilField";
    private static final String FLUX_KEY = "CoilFlux";
    private static final String RATE_KEY = "CoilRate";
    private static final int MAX_TURNS = 32;
    /** Magnets within this many blocks contribute to the flux. */
    private static final double FIELD_RANGE = 4.0;
    /** Induced energy per (flux change * turn). */
    private static final double INDUCTION_GAIN = 200.0;
    private static final float CAPACITY_PER_TURN = 1000.0F;
    /**
     * One unit of electricity. A single coil stores one unit, so a coil group's capacity in units
     * is exactly the number of coils in it, while the induction maths stays unchanged.
     */
    public static final float CHARGE_PER_UNIT = CAPACITY_PER_TURN;
    private static final int REFRESH_INTERVAL = 10;
    private static final int SAVE_INTERVAL = 20;
    /** The generation rate is averaged over this many ticks, which is one second. */
    private static final int RATE_WINDOW = 20;

    private int turns = 1;
    private int field;
    private float energy;
    private float savedEnergy;

    private final List<MagnetBlockEntity> magnets = new ArrayList<>();
    private double flux;
    private double lastFlux;
    private boolean fluxKnown;

    /** Charge accepted since {@link #windowStart}, used to measure the generation rate. */
    private double generatedThisWindow;
    /** Charge produced per tick, averaged over the last second (FE/t). */
    private double generationRate;
    private long windowStart = Long.MIN_VALUE;

    // Last values the client was told about, so the goggles only get packets when something moved.
    private int syncedTurns = -1;
    private int syncedField = -1;
    private float syncedEnergy = -1.0F;
    private double syncedRate = Double.NaN;

    private long turnsCheckedAt = Long.MIN_VALUE;
    private long fieldCheckedAt = Long.MIN_VALUE;
    private long savedAt = Long.MIN_VALUE;
    private long lastSyncedAt = Long.MIN_VALUE;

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

    /** Current magnetic flux through this coil. */
    public double getFlux() {
        return flux;
    }

    /** Charge produced per tick, averaged over the last second (FE/t). */
    public double getGenerationRate() {
        return generationRate;
    }

    public float getEnergy() {
        return energy;
    }

    public float capacity() {
        return turns * CAPACITY_PER_TURN;
    }

    /** Stored electricity in units, where one coil holds one unit when full. */
    public float getEnergyUnits() {
        return energy / CHARGE_PER_UNIT;
    }

    /** Adds up to {@code amount} charge and returns how much was accepted. */
    public float addEnergy(final float amount) {
        if (amount <= 0.0F) {
            return 0.0F;
        }
        final float accepted = Math.min(amount, capacity() - energy);
        if (accepted <= 0.0F) {
            return 0.0F;
        }
        energy += accepted;
        setChanged();
        syncNow();
        return accepted;
    }

    /** Capacity in units, which equals the number of connected coils. */
    public int getCapacityUnits() {
        return turns;
    }


    private void tickServer(ServerLevel level) {
        long now = level.getGameTime();
        if (turnsCheckedAt == Long.MIN_VALUE || now < turnsCheckedAt || now - turnsCheckedAt >= REFRESH_INTERVAL) {
            turnsCheckedAt = now;
            turns = Math.max(1, ConnectedBlocks.count(level, worldPosition,
                    state -> state.getBlock() instanceof CoilBlock, MAX_TURNS));
        }

        if (fieldCheckedAt == Long.MIN_VALUE || now < fieldCheckedAt || now - fieldCheckedAt >= REFRESH_INTERVAL) {
            fieldCheckedAt = now;
            magnets.clear();
            magnets.addAll(MagnetRegistry.near(level, worldCenter(), FIELD_RANGE));
            field = 0;
            for (MagnetBlockEntity magnet : magnets) {
                field += magnet.getStrength();
            }
        }

        updateFlux();

        if (now - savedAt >= SAVE_INTERVAL && Math.abs(energy - savedEnergy) > 0.5F) {
            savedAt = now;
            savedEnergy = energy;
            setChanged();
        }

        if (windowStart == Long.MIN_VALUE || now < windowStart) {
            windowStart = now;
            generatedThisWindow = 0.0;
        } else if (now - windowStart >= RATE_WINDOW) {
            generationRate = generatedThisWindow / (now - windowStart);
            generatedThisWindow = 0.0;
            windowStart = now;
        }

        syncIfChanged(level, now);
    }

    /** Sends the synced values to nearby clients when they changed, so the goggles stay live. */
    private void syncIfChanged(final ServerLevel level, final long now) {
        if (lastSyncedAt != Long.MIN_VALUE && now - lastSyncedAt < REFRESH_INTERVAL) {
            return;
        }
        lastSyncedAt = now;
        final boolean changed = turns != syncedTurns
                || field != syncedField
                || Math.abs(energy - syncedEnergy) >= 0.5F
                || Double.isNaN(syncedRate)
                || Math.abs(generationRate - syncedRate) >= 0.5;
        if (changed) {
            syncNow();
        }
    }

    /** Pushes the synced values immediately; called when a crank adds charge. */
    private void syncNow() {
        if (!(getLevel() instanceof ServerLevel serverLevel)) {
            return;
        }
        syncedTurns = turns;
        syncedField = field;
        syncedEnergy = energy;
        syncedRate = generationRate;
        serverLevel.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
    }

    private void updateFlux() {
        if (magnets.isEmpty()) {
            flux = 0.0;
            lastFlux = 0.0;
            return;
        }

        Vector3d center = worldCenter();
        Vector3d axis = worldAxis();
        double total = 0.0;
        for (MagnetBlockEntity magnet : magnets) {
            if (magnet.isRemoved()) {
                continue;
            }
            Vector3d toCoil = new Vector3d(center).sub(magnet.worldCenter());
            double distance = Math.max(0.5, toCoil.length());
            toCoil.div(distance);

            // A magnet aligned with the direction to the coil pushes more flux through it, and a
            // coil that faces the magnet catches more of it.
            double alignment = magnet.worldAxis().dot(toCoil);
            double coupling = 0.5 + 0.5 * Math.abs(axis.dot(toCoil));
            total += magnet.getStrength() * alignment * coupling / (distance * distance);
        }
        flux = total;

        if (!fluxKnown) {
            // The first sample after loading is only a reference point, not a flux change.
            fluxKnown = true;
            lastFlux = flux;
            return;
        }

        double induced = Math.abs(flux - lastFlux) * turns * INDUCTION_GAIN;
        lastFlux = flux;
        if (induced > 0.0) {
            // The rate shows what the coil generates, even once it is too full to keep the charge.
            generatedThisWindow += induced;
            energy = Math.min(capacity(), (float) (energy + induced));
        }
    }

    /** Centre of the coil in world space, also correct while it sits on a moving sub-level. */
    private Vector3d worldCenter() {
        Vector3d center = new Vector3d(worldPosition.getX() + 0.5, worldPosition.getY() + 0.5,
                worldPosition.getZ() + 0.5);
        SubLevel body = containingBody();
        if (body != null) {
            body.logicalPose().transformPosition(center);
        }
        return center;
    }

    /** Winding axis of the coil in world space. */
    private Vector3d worldAxis() {
        Direction facing = getBlockState().getValue(CoilBlock.FACING);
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

    /** Values the client needs for the goggles; small enough to live in every update packet. */
    private void writeSync(final CompoundTag tag) {
        tag.putFloat(ENERGY_KEY, energy);
        tag.putInt(TURNS_KEY, turns);
        tag.putInt(FIELD_KEY, field);
        tag.putDouble(FLUX_KEY, flux);
        tag.putDouble(RATE_KEY, generationRate);
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        writeSync(tag);
        return tag;
    }

    @Override
    public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        writeSync(tag);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        energy = tag.getFloat(ENERGY_KEY);
        if (tag.contains(TURNS_KEY)) {
            turns = Math.max(1, tag.getInt(TURNS_KEY));
        }
        if (tag.contains(FIELD_KEY)) {
            field = tag.getInt(FIELD_KEY);
        }
        if (tag.contains(FLUX_KEY)) {
            flux = tag.getDouble(FLUX_KEY);
        }
        if (tag.contains(RATE_KEY)) {
            generationRate = tag.getDouble(RATE_KEY);
        }
        fluxKnown = false;
    }
}
