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
 * Draws a guide scene as a small orthographic 3D miniature inside a GUI rectangle.
 * No world is involved: blocks are tesselated straight into the GUI buffer with a
 * cleared depth buffer, so they are drawn in front of the world regardless of where
 * the player is standing.
 */
public final class GuideRenderer {
    private GuideRenderer() {
    }

    private record Camera(float centerX, float centerY, float scale,
                          double cosYaw, double sinYaw, double cosPitch, double sinPitch,
                          Vec3 target) {
        Vec3 project(final Vec3 world) {
            final double dx = world.x - this.target.x;
            final double dy = world.y - this.target.y;
            final double dz = world.z - this.target.z;
            final double rotatedX = dx * this.cosYaw - dz * this.sinYaw;
            final double rotatedZ = dx * this.sinYaw + dz * this.cosYaw;
            final double screenX = rotatedX;
            final double screenY = dy * this.cosPitch - rotatedZ * this.sinPitch;
            final double depth = dy * this.sinPitch + rotatedZ * this.cosPitch;
            return new Vec3(this.centerX + screenX * this.scale, this.centerY - screenY * this.scale, depth);
        }
    }

    public static void render(final GuiGraphics graphics, final GuideScene scene, final double time,
                              final float yaw, final float pitch, final float zoom,
                              final int x0, final int y0, final int x1, final int y1) {
        final Minecraft minecraft = Minecraft.getInstance();
        final PoseStack pose = graphics.pose();

        final float scale = (float) (Math.min(x1 - x0, y1 - y0) / 8.0D) * zoom;
        final float centerX = (x0 + x1) / 2.0F;
        final float centerY = (y0 + y1) / 2.0F + (y1 - y0) * 0.10F;

        final double yawRad = Math.toRadians(yaw);
        final double pitchRad = Math.toRadians(pitch);
        final Camera camera = new Camera(centerX, centerY, scale,
                Math.cos(yawRad), Math.sin(yawRad), Math.cos(pitchRad), Math.sin(pitchRad),
                scene.target());

        graphics.flush();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(true);
        RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
        RenderSystem.enableCull();
        graphics.enableScissor(x0, y0, x1, y1);

        for (final GuideBlock block : scene.blocks()) {
            if (!block.visible(time)) {
                continue;
            }
            final float blockScale = block.appearScale(time) * scale;
            if (blockScale <= 0.01F) {
                continue;
            }

            final Vec3 offset = block.offset(time);
            final Vec3 world = new Vec3(
                    block.pos().getX() + 0.5D + offset.x,
                    block.pos().getY() + 0.5D + offset.y + block.appearRise(time),
                    block.pos().getZ() + 0.5D + offset.z);
            final Vec3 point = camera.project(world);

            pose.pushPose();
            pose.translate(point.x, point.y, 150.0D + point.z * 3.0D);
            pose.scale(blockScale, -blockScale, blockScale);
            pose.translate(-0.5D, -0.5D, -0.5D);

            final float spin = block.spin(time);
            if (spin != 0.0F) {
                pose.mulPose(Axis.YP.rotationDegrees(spin));
            }

            minecraft.getBlockRenderer().renderSingleBlock(block.state(time), pose, graphics.bufferSource(),
                    LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, ModelData.EMPTY, null);
            pose.popPose();
        }

        graphics.flush();
        graphics.disableScissor();
        RenderSystem.depthMask(false);
        RenderSystem.disableDepthTest();

        // Loose items are drawn as sprites on top of the miniature.
        final float itemUnit = scale / 11.0F;
        for (final GuideItem item : scene.items()) {
            if (!item.visible(time)) {
                continue;
            }
            final float itemScale = item.scale(time) * itemUnit;
            if (itemScale <= 0.01F) {
                continue;
            }
            final Vec3 point = camera.project(item.position(time));
            pose.pushPose();
            pose.translate(point.x, point.y, 250.0D + point.z * 3.0D);
            pose.scale(itemScale, itemScale, 1.0F);
            graphics.renderFakeItem(item.stack(), -8, -8);
            pose.popPose();
        }
    }
}
