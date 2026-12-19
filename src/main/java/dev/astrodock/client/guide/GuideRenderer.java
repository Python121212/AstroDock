package dev.astrodock.client.guide;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.lwjgl.opengl.GL11;

/**
 * Draws a guide scene as a small 3D miniature inside a GUI rectangle.
 * <p>
 * The whole scene sits under one orthographic camera transform (yaw plus pitch), so blocks are
 * seen from above and from the side instead of only face on. No world is involved: blocks are
 * tesselated straight into the GUI buffer with a cleared depth buffer, so they draw in front of
 * the world regardless of where the player is standing.
 */
public final class GuideRenderer {
    private GuideRenderer() {
    }

    public static void render(final GuiGraphics graphics, final GuideScene scene, final double time,
                              final float yaw, final float pitch, final float zoom,
                              final int x0, final int y0, final int x1, final int y1) {
        final Minecraft minecraft = Minecraft.getInstance();
        final PoseStack pose = graphics.pose();

        final float scale = (float) (Math.min(x1 - x0, y1 - y0) / 7.2D) * zoom;
        final float centerX = (x0 + x1) / 2.0F;
        final float centerY = (y0 + y1) / 2.0F + (y1 - y0) * 0.08F;
        final Vec3 target = scene.target();

        graphics.flush();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(true);
        RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
        RenderSystem.enableCull();
        graphics.enableScissor(x0, y0, x1, y1);

        // One camera for the whole scene: pixels per block, Y flipped for the GUI, then yaw and pitch.
        pose.pushPose();
        pose.translate(centerX, centerY, 200.0D);
        pose.scale(scale, -scale, scale);
        pose.mulPose(Axis.XP.rotationDegrees(pitch));
        pose.mulPose(Axis.YP.rotationDegrees(yaw));
        pose.translate(-target.x, -target.y, -target.z);

        for (final GuideBlock block : scene.blocks()) {
            if (!block.visible(time)) {
                continue;
            }
            final float appear = block.appearScale(time);
            if (appear <= 0.01F) {
                continue;
            }

            final Vec3 offset = block.offset(time);
            pose.pushPose();
            pose.translate(
                    block.pos().getX() + 0.5D + offset.x,
                    block.pos().getY() + 0.5D + offset.y + block.appearRise(time),
                    block.pos().getZ() + 0.5D + offset.z);
            if (appear < 1.0F) {
                pose.scale(appear, appear, appear);
            }
            final float spin = block.spin(time);
            if (spin != 0.0F) {
                pose.mulPose(Axis.YP.rotationDegrees(spin));
            }
            pose.translate(-0.5D, -0.5D, -0.5D);

            minecraft.getBlockRenderer().renderSingleBlock(block.state(time), pose, graphics.bufferSource(),
                    LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, ModelData.EMPTY, null);
            pose.popPose();
        }

        pose.popPose();

        graphics.flush();
        graphics.disableScissor();
        RenderSystem.depthMask(false);
        RenderSystem.disableDepthTest();

        // Loose items are billboarded sprites projected with the same camera, drawn on top of the blocks.
        final float itemUnit = scale / 12.0F;
        final double yawRad = Math.toRadians(yaw);
        final double pitchRad = Math.toRadians(pitch);
        final double cosYaw = Math.cos(yawRad);
        final double sinYaw = Math.sin(yawRad);
        final double cosPitch = Math.cos(pitchRad);
        final double sinPitch = Math.sin(pitchRad);

        for (final GuideItem item : scene.items()) {
            if (!item.visible(time)) {
                continue;
            }
            final float itemScale = item.scale(time) * itemUnit;
            if (itemScale <= 0.01F) {
                continue;
            }

            final Vec3 world = item.position(time);
            final double dx = world.x - target.x;
            final double dy = world.y - target.y;
            final double dz = world.z - target.z;
            final double yawedX = dx * cosYaw + dz * sinYaw;
            final double yawedZ = -dx * sinYaw + dz * cosYaw;
            final double screenY = dy * cosPitch - yawedZ * sinPitch;
            final double depth = dy * sinPitch + yawedZ * cosPitch;

            pose.pushPose();
            pose.translate(centerX + yawedX * scale, centerY - screenY * scale, 260.0D + depth * scale * 0.25D);
            pose.scale(itemScale, itemScale, 1.0F);
            graphics.renderFakeItem(item.stack(), -8, -8);
            pose.popPose();
        }
    }
}
