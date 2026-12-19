package dev.astrodock.block;

import dev.astrodock.AstroDock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Electric motor: spends the charge stored in touching coils to rotate the block on its face.
 * <p>
 * One full rotation costs one unit of electricity, and one unit is the capacity of a single coil,
 * so a coil group's stored units and the motor's consumption use the same scale. The rotation
 * itself is the mechanical bearing mechanism, only with an angular velocity that drops to zero
 * when no electricity could be drawn.
 */
public final class ElectricMotorBlockEntity extends MechanicalBearingBlockEntity {
    /** One rotation of the shaft costs one unit, i.e. the capacity of one coil. */
    private static final float CHARGE_PER_ROTATION = CoilBlockEntity.CHARGE_PER_UNIT;
    private static final double ROTATIONS_PER_MINUTE = 4.0D;
    private static final double TARGET_ANGULAR_VELOCITY = Math.PI * 2.0D * ROTATIONS_PER_MINUTE / 60.0D;
    private static final double CHARGE_PER_TICK = CHARGE_PER_ROTATION * ROTATIONS_PER_MINUTE / 60.0D / 20.0D;

    private boolean powered;
    private float availableUnits;
    private long drawnAt = Long.MIN_VALUE;

    public ElectricMotorBlockEntity(final BlockPos pos, final BlockState state) {
        super(AstroDock.ELECTRIC_MOTOR_BLOCK_ENTITY.get(), pos, state);
    }

    public boolean isPowered() {
        return powered;
    }

    /** Charge left in the coils around the motor, in units. */
    public float getAvailableUnits() {
        return availableUnits;
    }

    public static void serverTick(final net.minecraft.world.level.Level level, final BlockPos pos,
                                  final BlockState state, final ElectricMotorBlockEntity motor) {
        // The bearing base class does the work; this only keeps the block entity ticker registered.
        if (level instanceof ServerLevel) {
            motor.updatePower((ServerLevel) level);
        }
    }

    @Override
    protected double targetAngularVelocity(final ServerLevel level) {
        updatePower(level);
        return powered ? TARGET_ANGULAR_VELOCITY : 0.0D;
    }

    /** Draws this tick's charge from the coils touching the motor; called at most once per tick. */
    private void updatePower(final ServerLevel level) {
        final long now = level.getGameTime();
        if (drawnAt == now) {
            return;
        }
        drawnAt = now;

        availableUnits = 0.0F;
        if (!hasAssembly()) {
            powered = false;
            return;
        }

        float remaining = (float) CHARGE_PER_TICK;
        for (final Direction direction : Direction.values()) {
            if (!(level.getBlockEntity(worldPosition.relative(direction)) instanceof CoilBlockEntity coil)) {
                continue;
            }
            final float stored = coil.getEnergy();
            availableUnits += coil.getEnergyUnits();
            if (remaining > 0.0F) {
                remaining -= coil.extractEnergy(remaining);
            }
            if (stored <= 0.0F && remaining > 0.0F) {
                continue;
            }
        }

        powered = remaining <= 1.0E-4F;
    }
}
