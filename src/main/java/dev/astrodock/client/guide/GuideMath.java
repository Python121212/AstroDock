package dev.astrodock.client.guide;

import net.minecraft.world.phys.Vec3;

/** Small easing helpers shared by the guide animation classes. */
public final class GuideMath {
    private GuideMath() {
    }

    /** 0..1 progress with a smooth start and stop. */
    public static double progress(final double start, final double end, final double time) {
        if (end <= start) {
            return time >= end ? 1.0D : 0.0D;
        }
        final double linear = Math.min(1.0D, Math.max(0.0D, (time - start) / (end - start)));
        return linear * linear * (3.0D - 2.0D * linear);
    }

    public static double lerp(final double start, final double end, final double from, final double to, final double time) {
        return from + (to - from) * progress(start, end, time);
    }

    public static Vec3 lerp(final double start, final double end, final Vec3 from, final Vec3 to, final double time) {
        final double progress = progress(start, end, time);
        return new Vec3(
                from.x + (to.x - from.x) * progress,
                from.y + (to.y - from.y) * progress,
                from.z + (to.z - from.z) * progress);
    }

    public static double clamp(final double value, final double min, final double max) {
        return Math.min(max, Math.max(min, value));
    }
}
