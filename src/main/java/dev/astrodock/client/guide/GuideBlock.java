package dev.astrodock.client.guide;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;

/**
 * One block inside a guide scene, plus the animation it plays on the scene timeline.
 * All times are in ticks from the start of the scene.
 */
public final class GuideBlock {
    private final BlockPos pos;
    private final BlockState initialState;
    private final NavigableMap<Double, BlockState> stateSwaps = new TreeMap<>();
    private final NavigableMap<Double, Spin> spins = new TreeMap<>();

    private double appearAt = -1.0D;
    private double vanishAt = Double.MAX_VALUE;
    private Vec3 moveFrom = Vec3.ZERO;
    private Vec3 moveTo = Vec3.ZERO;
    private double moveStart = 0.0D;
    private double moveEnd = 0.0D;
    private double bobStart = Double.MAX_VALUE;
    private double bobHeight = 0.0D;
    private double bobPeriod = 40.0D;

    public GuideBlock(final BlockPos pos, final BlockState initialState) {
        this.pos = pos;
        this.initialState = initialState;
    }

    private record Spin(double start, double end, float from, float to) {
    }

    public GuideBlock appearAt(final double tick) {
        this.appearAt = tick;
        return this;
    }

    public GuideBlock vanishAt(final double tick) {
        this.vanishAt = tick;
        return this;
    }

    /** Replaces the displayed block state from the given tick onwards. */
    public GuideBlock stateAt(final double tick, final BlockState state) {
        this.stateSwaps.put(tick, state);
        return this;
    }

    /** Slides the block by the given offset between two ticks. */
    public GuideBlock move(final double start, final double end, final Vec3 from, final Vec3 to) {
        this.moveStart = start;
        this.moveEnd = end;
        this.moveFrom = from;
        this.moveTo = to;
        return this;
    }

    /** Spins the block around its own vertical axis between two ticks. */
    public GuideBlock spin(final double start, final double end, final float from, final float to) {
        this.spins.put(start, new Spin(start, end, from, to));
        return this;
    }

    /** Permanently shifts the block by the given offset, without animating it. */
    public GuideBlock offsetAt(final Vec3 constant) {
        this.moveStart = 0.0D;
        this.moveEnd = 0.0D;
        this.moveFrom = constant;
        this.moveTo = constant;
        return this;
    }

    /** Adds a soft up and down floating motion, used for physicalized blocks. */
    public GuideBlock bob(final double start, final double height, final double period) {
        this.bobStart = start;
        this.bobHeight = height;
        this.bobPeriod = Math.max(8.0D, period);
        return this;
    }

    public BlockPos pos() {
        return this.pos;
    }

    public BlockState state(final double time) {
        final Map.Entry<Double, BlockState> swap = this.stateSwaps.floorEntry(time);
        return swap == null ? this.initialState : swap.getValue();
    }

    public boolean visible(final double time) {
        return time >= this.appearAt && time < this.vanishAt;
    }

    /** Grows new blocks in over a few ticks so appearances do not pop. */
    public float appearScale(final double time) {
        if (this.appearAt < 0.0D) {
            return 1.0F;
        }
        if (time < this.appearAt) {
            return 0.0F;
        }
        return (float) GuideMath.progress(this.appearAt, this.appearAt + 8.0D, time);
    }

    /** Blocks rise into place while they grow in, instead of scaling out of nothing. */
    public double appearRise(final double time) {
        return -(1.0D - this.appearScale(time)) * 0.5D;
    }

    public Vec3 offset(final double time) {
        Vec3 result = GuideMath.lerp(this.moveStart, this.moveEnd, this.moveFrom, this.moveTo, time);
        if (time >= this.bobStart) {
            final double phase = (time - this.bobStart) / this.bobPeriod * Math.PI * 2.0D;
            result = result.add(0.0D, Math.sin(phase) * this.bobHeight, 0.0D);
        }
        return result;
    }

    public float spin(final double time) {
        float result = 0.0F;
        for (final Spin spin : this.spins.values()) {
            if (time < spin.start()) {
                break;
            }
            if (time >= spin.end()) {
                result = spin.to();
            } else {
                final float progress = (float) GuideMath.progress(spin.start(), spin.end(), time);
                result = spin.from() + (spin.to() - spin.from()) * progress;
            }
        }
        return result;
    }
}
