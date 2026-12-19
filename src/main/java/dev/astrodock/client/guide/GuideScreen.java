package dev.astrodock.client.guide;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/** In game guide screen: a rotating miniature of the block plus a timeline of captions. */
public final class GuideScreen extends Screen {
    private static final int LIST_WIDTH = 108;
    private static final int ENTRY_HEIGHT = 26;

    @Nullable
    private final Screen previous;
    private GuideScene scene;
    private double time;
    private boolean paused;
    private float yaw = 28.0F;
    private float pitch = 33.0F;
    private float zoom = 1.05F;
    private double orbit;

    private boolean dragging;
    private double dragX;
    private double dragY;

    private int panelX0;
    private int panelY0;
    private int panelX1;
    private int panelY1;
    private int listX0;
    private int listX1;
    private int viewX0;
    private int viewY0;
    private int viewX1;
    private int viewY1;

    public GuideScreen(final GuideScene scene, @Nullable final Screen previous) {
        super(Component.translatable("guide.astrodock.title"));
        this.scene = scene;
        this.previous = previous;
    }

    private void layout() {
        final int panelWidth = Math.min(460, Math.max(300, this.width - 40));
        final int panelHeight = Math.min(280, Math.max(200, this.height - 40));
        this.panelX0 = (this.width - panelWidth) / 2;
        this.panelY0 = (this.height - panelHeight) / 2;
        this.panelX1 = this.panelX0 + panelWidth;
        this.panelY1 = this.panelY0 + panelHeight;

        this.listX0 = this.panelX0 + 10;
        this.listX1 = this.listX0 + LIST_WIDTH;
        this.viewX0 = this.listX1 + 10;
        this.viewY0 = this.panelY0 + 26;
        this.viewX1 = this.panelX1 - 10;
        this.viewY1 = this.panelY1 - 84;
    }

    @Override
    public void tick() {
        super.tick();
        if (this.paused) {
            return;
        }
        this.time += 1.0D;
        if (this.scene.duration() > 0.0D && this.time > this.scene.duration()) {
            this.time = 0.0D;
        }
        if (!this.dragging) {
            this.orbit += 0.22D;
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void renderBackground(final GuiGraphics graphics, final int mouseX, final int mouseY, final float partialTick) {
        graphics.fill(0, 0, this.width, this.height, 0xC805070B);
    }

    @Override
    public void render(final GuiGraphics graphics, final int mouseX, final int mouseY, final float partialTick) {
        this.layout();
        this.renderBackground(graphics, mouseX, mouseY, partialTick);

        graphics.fill(this.panelX0, this.panelY0, this.panelX1, this.panelY1, 0xF0121319);
        graphics.fill(this.panelX0, this.panelY0, this.panelX1, this.panelY0 + 1, 0xFF4C8DFF);
        graphics.fill(this.panelX0, this.panelY1 - 1, this.panelX1, this.panelY1, 0xFF243046);
        graphics.drawString(this.font, this.title, this.panelX0 + 10, this.panelY0 + 8, 0xFFFFFFFF, false);

        this.renderSceneList(graphics, mouseX, mouseY);

        graphics.fillGradient(this.viewX0, this.viewY0, this.viewX1, this.viewY1, 0xFF11141C, 0xFF1B2030);
        graphics.fill(this.viewX0, this.viewY0, this.viewX1, this.viewY0 + 1, 0xFF1E2534);

        final double renderTime = this.time + (this.paused ? 0.0D : partialTick);
        GuideRenderer.render(graphics, this.scene, renderTime, (float) (this.yaw + this.orbit), this.pitch,
                this.zoom, this.viewX0, this.viewY0, this.viewX1, this.viewY1);

        this.renderGauge(graphics, renderTime);
        this.renderTimeline(graphics, renderTime);
        this.renderCaption(graphics, renderTime);
        this.renderButtons(graphics, mouseX, mouseY);
    }

    private void renderSceneList(final GuiGraphics graphics, final int mouseX, final int mouseY) {
        int y = this.panelY0 + 26;
        for (final GuideScene candidate : GuideScenes.all()) {
            final boolean selected = candidate == this.scene;
            final boolean hovered = mouseX >= this.listX0 && mouseX < this.listX1
                    && mouseY >= y && mouseY < y + ENTRY_HEIGHT;
            if (selected) {
                graphics.fill(this.listX0, y, this.listX1, y + ENTRY_HEIGHT, 0xFF233250);
            } else if (hovered) {
                graphics.fill(this.listX0, y, this.listX1, y + ENTRY_HEIGHT, 0xFF1B1F2A);
            }
            graphics.renderFakeItem(candidate.icon(), this.listX0 + 4, y + 5);
            graphics.drawString(this.font, Component.translatable(candidate.nameKey()),
                    this.listX0 + 26, y + 9, selected ? 0xFFFFFFFF : 0xFFAAB3C6, false);
            y += ENTRY_HEIGHT;
        }

        graphics.drawString(this.font, Component.translatable("guide.astrodock.hint"),
                this.listX0, this.panelY1 - 20, 0xFF7A8399, false);
    }

    private void renderGauge(final GuiGraphics graphics, final double renderTime) {
        if (!this.scene.hasGauge()) {
            return;
        }
        final int gx = this.viewX1 - 14;
        final int top = this.viewY0 + 8;
        final int bottom = this.viewY1 - 8;
        graphics.fill(gx, top, gx + 8, bottom, 0xFF0A0C10);
        final int fillTop = bottom - (int) ((bottom - top - 2) * GuideMath.clamp(this.scene.gaugeFill(renderTime), 0.0D, 1.0D));
        graphics.fill(gx + 1, fillTop, gx + 7, bottom - 1, 0xFF35D07F);
        graphics.fill(gx + 1, fillTop, gx + 7, fillTop + 2, 0xFFA8F5CE);
        graphics.drawString(this.font, Component.translatable(this.scene.gaugeKey()), gx - 40, top - 1, 0xFF9AA4B8, false);
    }

    private void renderTimeline(final GuiGraphics graphics, final double renderTime) {
        final int barY = this.viewY1 + 8;
        graphics.fill(this.viewX0, barY, this.viewX1, barY + 3, 0xFF2A2E3A);
        final double duration = Math.max(1.0D, this.scene.duration());
        final int filled = (int) ((this.viewX1 - this.viewX0) * GuideMath.clamp(renderTime / duration, 0.0D, 1.0D));
        graphics.fill(this.viewX0, barY, this.viewX0 + filled, barY + 3, 0xFF4C8DFF);
        for (final GuideScene.Caption caption : this.scene.captions()) {
            final int markerX = this.viewX0 + (int) ((this.viewX1 - this.viewX0) * (caption.start() / duration));
            graphics.fill(markerX, barY - 2, markerX + 2, barY + 5, 0xFF9FB0D0);
        }
    }

    private void renderCaption(final GuiGraphics graphics, final double renderTime) {
        final int textTop = this.viewY1 + 16;
        final int width = this.viewX1 - this.viewX0 - 4;
        final GuideScene.Caption caption = this.scene.captionAt(renderTime);
        if (caption == null) {
            return;
        }
        final List<FormattedCharSequence> lines = this.font.split(Component.translatable(caption.key()), width);
        int y = textTop;
        for (int i = 0; i < lines.size() && i < 4; i++) {
            graphics.drawString(this.font, lines.get(i), this.viewX0 + 2, y, 0xFFE6EAF2, false);
            y += 10;
        }
    }

    private void renderButtons(final GuiGraphics graphics, final int mouseX, final int mouseY) {
        final int x0 = this.panelX0 + 10;
        final int x1 = this.listX1;
        final int playY = this.panelY1 - 66;

        graphics.fill(x0, playY, x1, playY + 18,
                mouseX >= x0 && mouseX < x1 && mouseY >= playY && mouseY < playY + 18 ? 0xFF2E3E60 : 0xFF1E2430);
        graphics.drawString(this.font,
                Component.translatable(this.paused ? "guide.astrodock.play" : "guide.astrodock.pause"),
                x0 + 6, playY + 5, 0xFFE6EAF2, false);

        final int restartY = playY + 22;
        graphics.fill(x0, restartY, x1, restartY + 18,
                mouseX >= x0 && mouseX < x1 && mouseY >= restartY && mouseY < restartY + 18 ? 0xFF2E3E60 : 0xFF1E2430);
        graphics.drawString(this.font, Component.translatable("guide.astrodock.restart"),
                x0 + 6, restartY + 5, 0xFFE6EAF2, false);
    }

    private boolean inViewport(final double mouseX, final double mouseY) {
        return mouseX >= this.viewX0 && mouseX < this.viewX1 && mouseY >= this.viewY0 && mouseY < this.viewY1;
    }

    @Override
    public boolean mouseClicked(final double mouseX, final double mouseY, final int button) {
        if (button == 0) {
            if (this.inViewport(mouseX, mouseY)) {
                this.dragging = true;
                this.dragX = mouseX;
                this.dragY = mouseY;
                return true;
            }

            int y = this.panelY0 + 26;
            for (final GuideScene candidate : GuideScenes.all()) {
                if (mouseX >= this.listX0 && mouseX < this.listX1 && mouseY >= y && mouseY < y + ENTRY_HEIGHT) {
                    this.scene = candidate;
                    this.time = 0.0D;
                    this.paused = false;
                    return true;
                }
                y += ENTRY_HEIGHT;
            }

            final int x0 = this.panelX0 + 10;
            final int playY = this.panelY1 - 66;
            if (mouseX >= x0 && mouseX < this.listX1) {
                if (mouseY >= playY && mouseY < playY + 18) {
                    this.paused = !this.paused;
                    return true;
                }
                if (mouseY >= playY + 22 && mouseY < playY + 40) {
                    this.time = 0.0D;
                    this.paused = false;
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(final double mouseX, final double mouseY, final int button, final double dragX, final double dragY) {
        if (this.dragging) {
            this.yaw += (float) (mouseX - this.dragX) * 0.7F;
            this.pitch = (float) GuideMath.clamp(this.pitch + (mouseY - this.dragY) * 0.5D, -15.0D, 70.0D);
            this.dragX = mouseX;
            this.dragY = mouseY;
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(final double mouseX, final double mouseY, final int button) {
        this.dragging = false;
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(final double mouseX, final double mouseY, final double scrollX, final double scrollY) {
        if (this.inViewport(mouseX, mouseY)) {
            this.zoom = (float) GuideMath.clamp(this.zoom + scrollY * 0.12D, 0.5D, 2.5D);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreen(this.previous);
    }
}
