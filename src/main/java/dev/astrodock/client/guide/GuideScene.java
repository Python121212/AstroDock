package dev.astrodock.client.guide;

import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** A scripted miniature scene that explains one block, played back inside the guide screen. */
public final class GuideScene {
    /** A caption shown between two ticks of the timeline. */
    public record Caption(double start, double end, String key) {
    }

    /** A charge gauge, used by the coil scene. */
    public record Gauge(double start, double end, double from, double to, String key) {
    }

    private final String id;
    private final ItemStack icon;
    private final Vec3 target;
    private final double duration;
    private final List<GuideBlock> blocks = new ArrayList<>();
    private final List<GuideItem> items = new ArrayList<>();
    private final List<Caption> captions = new ArrayList<>();
    private final List<Gauge> gauges = new ArrayList<>();

    public GuideScene(final String id, final ItemStack icon, final Vec3 target, final double duration) {
        this.id = id;
        this.icon = icon;
        this.target = target;
        this.duration = duration;
    }

    public String id() {
        return this.id;
    }

    public ItemStack icon() {
        return this.icon;
    }

    public Vec3 target() {
        return this.target;
    }

    public double duration() {
        return this.duration;
    }

    public List<GuideBlock> blocks() {
        return Collections.unmodifiableList(this.blocks);
    }

    public List<GuideItem> items() {
        return Collections.unmodifiableList(this.items);
    }

    public List<Caption> captions() {
        return Collections.unmodifiableList(this.captions);
    }

    public boolean hasGauge() {
        return !this.gauges.isEmpty();
    }

    public String gaugeKey() {
        return "guide.astrodock.energy";
    }

    public String nameKey() {
        return "guide.astrodock.scene." + this.id;
    }

    public GuideBlock block(final BlockPos pos, final BlockState state) {
        final GuideBlock block = new GuideBlock(pos, state);
        this.blocks.add(block);
        return block;
    }

    public GuideItem item(final ItemStack stack, final Vec3 from, final Vec3 to, final double start, final double end) {
        final GuideItem item = new GuideItem(stack, from, to, start, end);
        this.items.add(item);
        return item;
    }

    /** Adds a caption; the translation key is derived from the scene id and the caption order. */
    public GuideScene caption(final double start, final double end) {
        final String key = "guide.astrodock." + this.id + "." + (this.captions.size() + 1);
        this.captions.add(new Caption(start, end, key));
        return this;
    }

    /** Adds a charge segment; later segments continue where the previous one stopped. */
    public GuideScene gauge(final double start, final double end, final double from, final double to) {
        this.gauges.add(new Gauge(start, end, from, to, "guide.astrodock.energy"));
        return this;
    }

    /** The caption visible at the given time, or null when the scene shows no text. */
    public Caption captionAt(final double time) {
        for (final Caption caption : this.captions) {
            if (time >= caption.start() && time < caption.end()) {
                return caption;
            }
        }
        return null;
    }

    /** Charge level 0..1 at the given time; zero for scenes without a gauge. */
    public double gaugeFill(final double time) {
        double fill = 0.0D;
        for (final Gauge gauge : this.gauges) {
            if (time < gauge.start()) {
                break;
            }
            fill = time >= gauge.end() ? gauge.to()
                    : GuideMath.lerp(gauge.start(), gauge.end(), gauge.from(), gauge.to(), time);
        }
        return fill;
    }
}
