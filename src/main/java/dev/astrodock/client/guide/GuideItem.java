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

    public boolean visible(final double time) {
        return time >= this.start && time < this.end;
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
        final double age = time - this.start;
        final double fade = Math.min(1.0D, Math.max(0.0D, age / 5.0D));
        return (float) (this.scale * fade);
    }
}
