package com.python121212.astrodock.client;

import org.joml.Matrix4f;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.python121212.astrodock.AstroDock;
import com.python121212.astrodock.Config;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/**
 * Client-side rendering of celestial bodies (currently only Earth).
 *
 * <p>The planet is a simple rotating disc drawn at a fixed world position
 * ({@code earthX/earthY/earthZ}). Because it is placed in world space
 * along the camera-to-planet direction, it shrinks naturally as the
 * player climbs away from it - up close it fills a huge part of the sky,
 * and it gets smaller the higher you go. The disc fades in between
 * {@code spaceHeight} and {@code vacuumHeight}, reusing
 * {@link SpaceSkyClientEvents#spaceFactor()}.
 *
 * <p>To keep the code small and to survive the space fog (which is pulled
 * in to a few blocks at full vacuum) and the projection far plane, the
 * disc is always drawn at a short fixed distance along the true
 * direction, with its radius scaled by the same ratio - the angular size
 * is identical to drawing it at the real distance, but nothing can be
 * clipped away. Fog is disabled and the depth test is bypassed for the
 * draw so the planet is visible over the black fogged-out world below.
 *
 * <p>Bodies live in a small data-driven list so the rest of the solar
 * system (sun, planets, Pluto) can be added later as texture + entry.</p>
 */
public final class CelestialRenderer {
    private static final ResourceLocation EARTH_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(AstroDock.MODID, "textures/celestial/earth.png");
    /** Seconds for one full turn - deliberately very slow. */
    private static final double ROTATION_PERIOD_SECONDS = 600.0;
    /** Circle segments; 64 looks perfectly round. */
    private static final int SEGMENTS = 64;
    /**
     * UV radius of the drawn circle, kept inside the painted globe of the
     * texture so the quad never samples the background outside it.
     */
    private static final double UV_RADIUS = 0.47;
    /**
     * Fixed draw distance in blocks. The disc is placed here along the
     * true direction with the radius scaled by {@code drawDistance /
     * realDistance}, which preserves the exact angular size while
     * keeping geometry safely inside the projection far plane.
     */
    private static final double DRAW_DISTANCE = 50.0;
    /** Never draw closer than this (player practically at the planet). */
    private static final double MIN_DISTANCE = 1000.0;
    /** Cap for the radius scale so a too-close planet can't explode the frustum. */
    private static final double MAX_SCALE = 0.05;

    private CelestialRenderer() {
    }

    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_WEATHER) {
            return;
        }
        if (!Config.SPACE_ENABLED.get()) {
            return;
        }
        float alpha = SpaceSkyClientEvents.spaceFactor();
        if (alpha <= 0.0F) {
            return;
        }
        var player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }

        var camera = event.getCamera();
        double camX = camera.getPosition().x;
        double camY = camera.getPosition().y;
        double camZ = camera.getPosition().z;

        // Direction from the camera to the planet's fixed world position.
        double dirX = Config.EARTH_X.get() - camX;
        double dirY = Config.EARTH_Y.get() - camY;
        double dirZ = Config.EARTH_Z.get() - camZ;
        double distance = Math.sqrt(dirX * dirX + dirY * dirY + dirZ * dirZ);
        if (distance < MIN_DISTANCE) {
            return;
        }
        dirX /= distance;
        dirY /= distance;
        dirZ /= distance;

        // Billboard basis: any reference up that is not parallel to the
        // view direction (looking straight down at the planet is the
        // normal case up there).
        double refUpX = 0.0;
        double refUpY = 1.0;
        double refUpZ = 0.0;
        if (Math.abs(dirY) > 0.99) {
            refUpY = 0.0;
            refUpZ = 1.0;
        }
        // right = normalize(refUp x forward)
        double rightX = refUpY * dirZ - refUpZ * dirY;
        double rightY = refUpZ * dirX - refUpX * dirZ;
        double rightZ = refUpX * dirY - refUpY * dirX;
        double rightLength = Math.sqrt(rightX * rightX + rightY * rightY + rightZ * rightZ);
        rightX /= rightLength;
        rightY /= rightLength;
        rightZ /= rightLength;
        // up = forward x right
        double upX = dirY * rightZ - dirZ * rightY;
        double upY = dirZ * rightX - dirX * rightZ;
        double upZ = dirX * rightY - dirY * rightX;

        // Very slow spin around the view axis (one turn per 10 minutes).
        double angle = (System.nanoTime() * 1.0e-9) * (Math.PI * 2.0 / ROTATION_PERIOD_SECONDS);
        double cos = Math.cos(angle);
        double sin = Math.sin(angle);
        double spinRightX = rightX * cos + upX * sin;
        double spinRightY = rightY * cos + upY * sin;
        double spinRightZ = rightZ * cos + upZ * sin;
        double spinUpX = upX * cos - rightX * sin;
        double spinUpY = upY * cos - rightY * sin;
        double spinUpZ = upZ * cos - rightZ * sin;

        // Draw at a short fixed distance along the same direction; scale
        // the radius by the same ratio so the angular size is unchanged.
        double scale = Math.min(DRAW_DISTANCE / distance, MAX_SCALE);
        double radius = Config.EARTH_RADIUS.get() * scale;
        double centreX = camX + dirX * DRAW_DISTANCE;
        double centreY = camY + dirY * DRAW_DISTANCE;
        double centreZ = camZ + dirZ * DRAW_DISTANCE;

        float[] ringX = new float[SEGMENTS + 1];
        float[] ringY = new float[SEGMENTS + 1];
        float[] ringZ = new float[SEGMENTS + 1];
        float[] ringU = new float[SEGMENTS + 1];
        float[] ringV = new float[SEGMENTS + 1];
        for (int i = 0; i <= SEGMENTS; i++) {
            double theta = i * Math.PI * 2.0 / SEGMENTS;
            double c = Math.cos(theta);
            double s = Math.sin(theta);
            ringX[i] = (float) (centreX + radius * (spinRightX * c + spinUpX * s));
            ringY[i] = (float) (centreY + radius * (spinRightY * c + spinUpY * s));
            ringZ[i] = (float) (centreZ + radius * (spinRightZ * c + spinUpZ * s));
            ringU[i] = (float) (0.5 + UV_RADIUS * c);
            ringV[i] = (float) (0.5 + UV_RADIUS * s);
        }

        PoseStack poseStack = event.getPoseStack();
        poseStack.pushPose();
        poseStack.translate(-camX, -camY, -camZ);
        Matrix4f matrix = poseStack.last().pose();

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        // The planet must ignore the black, close-in space fog.
        RenderSystem.setShaderFogStart(0.0F);
        RenderSystem.setShaderFogEnd(1.0E9F);
        RenderSystem.setShader(GameRenderer::getPositionTexShader);
        RenderSystem.setShaderTexture(0, EARTH_TEXTURE);
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, alpha);

        BufferBuilder buffer = Tesselator.getInstance()
                .begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX);
        for (int i = 0; i < SEGMENTS; i++) {
            buffer.addVertex(matrix, (float) centreX, (float) centreY, (float) centreZ)
                    .setUv(0.5F, 0.5F);
            buffer.addVertex(matrix, ringX[i], ringY[i], ringZ[i]).setUv(ringU[i], ringV[i]);
            buffer.addVertex(matrix, ringX[i + 1], ringY[i + 1], ringZ[i + 1])
                    .setUv(ringU[i + 1], ringV[i + 1]);
        }
        MeshData mesh = buffer.build();
        if (mesh != null) {
            BufferUploader.drawWithShader(mesh);
        }

        // Restore global state for everything drawn afterwards.
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        RenderSystem.setShaderFogStart(0.0F);
        RenderSystem.setShaderFogEnd(1024.0F);
        RenderSystem.enableCull();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(true);
        RenderSystem.disableBlend();
        poseStack.popPose();
    }
}
