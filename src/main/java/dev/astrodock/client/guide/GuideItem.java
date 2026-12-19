package dev.astrodock.client.guide;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/** A loose item shown in a guide scene, for example an iron ingot flying toward a magnet. */
public final class GuideItem {
    private final ItemStack stack;
    private final Vec3 from;
    private final Vec3 to;
    private final double start;
    private final double end;
    private double arc = 1.2D;
    private float scale = 1.0F;

    public GuideItem(final ItemStack stack, final Vec3 from, final Vec3 to, final double start, final double end) {
        this.stack = stack;
        this.from = from;
        this.to = to;
        this.start = start;
        this.end = end;
    }

    public GuideItem arc(final double arc) {
        this.arc = arc;
        return this;
    }

    public GuideItem scale(final float scale) {
        this.scale = scale;
        return this;
    }

    public ItemStack stack() {
        return this.stack;
    }

    /** Items stay where they landed for a while, then fade out. */
    public boolean visible(final double time) {
        return time >= this.start && time < this.end + 60.0D;
    }

    public Vec3 position(final double time) {
        final double progress = GuideMath.progress(this.start, this.end, time);
        final double lift = Math.sin(progress * Math.PI) * this.arc;
        return new Vec3(
                this.from.x + (this.to.x - this.from.x) * progress,
                this.from.y + (this.to.y - this.from.y) * progress + lift,
                this.from.z + (this.to.z - this.from.z) * progress);
    }

    public float scale(final double time) {
        final double fadeIn = GuideMath.clamp((time - this.start) / 5.0D, 0.0D, 1.0D);
        final double fadeOut = GuideMath.clamp((this.end + 60.0D - time) / 20.0D, 0.0D, 1.0D);
        return (float) (this.scale * Math.min(fadeIn, fadeOut));
    }
}
