package com.python121212.astrodock.client;

import java.util.Random;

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
 * Client-side rendering of celestial bodies: a slowly rotating Earth and
 * a fading starfield.
 *
 * <p>The Earth is a simple disc drawn at a fixed world position
 * ({@code earthX/earthY/earthZ}). Because it is placed in world space
 * along the camera-to-planet direction, it shrinks naturally as the
 * player climbs away from it, and it moves with parallax as the player
 * flies around. It fades in between {@code mesosphereHeight} and
 * {@code spaceHeight} via {@link SpaceSkyClientEvents#celestialFactor()}.
 *
 * <p>The stars are camera-facing quads on a sphere shell around the
 * camera, slowly rotating around world Y, fading in over the same range
 * as the Earth.
 *
 * <p>Both are drawn after the level with the depth test bypassed, fog
 * disabled and the pose shifted by the camera position, so they are
 * visible over the black fogged-out world below. The disc is drawn at a
 * short fixed distance along the true direction with its radius scaled
 * by the same ratio - the angular size is identical to drawing it at
 * the real distance, but nothing can be clipped by the far plane.</p>
 */
public final class CelestialRenderer {
    private static final ResourceLocation EARTH_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(AstroDock.MODID, "textures/celestial/earth.png");
    /** Seconds for one full Earth turn - deliberately very slow. */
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

    // --- Starfield -----------------------------------------------------
    private static final int STAR_COUNT = 220;
    /** Stars sit on a shell at this distance around the camera. */
    private static final float STAR_DISTANCE = 40.0F;
    /** Seconds for one full turn of the starfield (vanilla-like pace). */
    private static final double STAR_ROTATION_PERIOD_SECONDS = 1200.0;
    private static final float[][] STAR_DIRECTIONS = new float[STAR_COUNT][3];
    private static final float[] STAR_SIZE = new float[STAR_COUNT];
    private static final float[] STAR_BRIGHTNESS = new float[STAR_COUNT];

    static {
        // Deterministic layout so the sky looks the same every session.
        Random random = new Random(20261225L);
        for (int i = 0; i < STAR_COUNT; i++) {
            double z = random.nextDouble() * 2.0 - 1.0;
            double theta = random.nextDouble() * Math.PI * 2.0;
            double r = Math.sqrt(Math.max(0.0, 1.0 - z * z));
            STAR_DIRECTIONS[i][0] = (float) (r * Math.cos(theta));
            STAR_DIRECTIONS[i][1] = (float) z;
            STAR_DIRECTIONS[i][2] = (float) (r * Math.sin(theta));
            STAR_SIZE[i] = 0.20F + random.nextFloat() * 0.35F;
            STAR_BRIGHTNESS[i] = 0.35F + random.nextFloat() * 0.65F;
        }
    }

    private CelestialRenderer() {
    }

    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_WEATHER) {
            return;
        }
        if (!Config.SPACE_ENABLED.get()) {
            return;
        }
        float alpha = SpaceSkyClientEvents.celestialFactor();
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

        PoseStack poseStack = event.getPoseStack();
        poseStack.pushPose();
        poseStack.translate(-camX, -camY, -camZ);
        Matrix4f matrix = poseStack.last().pose();

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        // Celestials must ignore the (black, close-in) space fog.
        RenderSystem.setShaderFogStart(0.0F);
        RenderSystem.setShaderFogEnd(1.0E9F);
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);

        drawStars(matrix, camX, camY, camZ, alpha);
        drawEarth(matrix, camX, camY, camZ, alpha);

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

    /** Starfield: small camera-facing quads on a shell, slowly rotating around world Y. */
    private static void drawStars(Matrix4f matrix, double camX, double camY, double camZ, float alpha) {
        double angle = (System.nanoTime() * 1.0e-9) * (Math.PI * 2.0 / STAR_ROTATION_PERIOD_SECONDS);
        double rotCos = Math.cos(angle);
        double rotSin = Math.sin(angle);

        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        BufferBuilder buffer = Tesselator.getInstance()
                .begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);
        for (int i = 0; i < STAR_COUNT; i++) {
            float[] dir = STAR_DIRECTIONS[i];
            // Rotate the base direction around world Y.
            double x = dir[0] * rotCos + dir[2] * rotSin;
            double y = dir[1];
            double z = -dir[0] * rotSin + dir[2] * rotCos;

            double px = camX + x * STAR_DISTANCE;
            double py = camY + y * STAR_DISTANCE;
            double pz = camZ + z * STAR_DISTANCE;

            // Camera-facing basis for this star.
            double refUpX = 0.0;
            double refUpY = 1.0;
            double refUpZ = 0.0;
            if (Math.abs(y) > 0.99) {
                refUpY = 0.0;
                refUpZ = 1.0;
            }
            double rightX = refUpY * z - refUpZ * y;
            double rightY = refUpZ * x - refUpX * z;
            double rightZ = refUpX * y - refUpY * x;
            double rightLength = Math.sqrt(rightX * rightX + rightY * rightY + rightZ * rightZ);
            rightX /= rightLength;
            rightY /= rightLength;
            rightZ /= rightLength;
            double upX = y * rightZ - z * rightY;
            double upY = z * rightX - x * rightZ;
            double upZ = x * rightY - y * rightX;

            float size = STAR_SIZE[i];
            float brightness = STAR_BRIGHTNESS[i] * alpha;

            double c0x = px + (rightX + upX) * size;
            double c0y = py + (rightY + upY) * size;
            double c0z = pz + (rightZ + upZ) * size;
            double c1x = px + (-rightX + upX) * size;
            double c1y = py + (-rightY + upY) * size;
            double c1z = pz + (-rightZ + upZ) * size;
            double c2x = px + (-rightX - upX) * size;
            double c2y = py + (-rightY - upY) * size;
            double c2z = pz + (-rightZ - upZ) * size;
            double c3x = px + (rightX - upX) * size;
            double c3y = py + (rightY - upY) * size;
            double c3z = pz + (rightZ - upZ) * size;

            buffer.addVertex(matrix, (float) px, (float) py, (float) pz)
                    .setColor(1.0F, 1.0F, 1.0F, brightness);
            buffer.addVertex(matrix, (float) c0x, (float) c0y, (float) c0z)
                    .setColor(1.0F, 1.0F, 1.0F, brightness);
            buffer.addVertex(matrix, (float) c1x, (float) c1y, (float) c1z)
                    .setColor(1.0F, 1.0F, 1.0F, brightness);

            buffer.addVertex(matrix, (float) px, (float) py, (float) pz)
                    .setColor(1.0F, 1.0F, 1.0F, brightness);
            buffer.addVertex(matrix, (float) c1x, (float) c1y, (float) c1z)
                    .setColor(1.0F, 1.0F, 1.0F, brightness);
            buffer.addVertex(matrix, (float) c2x, (float) c2y, (float) c2z)
                    .setColor(1.0F, 1.0F, 1.0F, brightness);

            buffer.addVertex(matrix, (float) px, (float) py, (float) pz)
                    .setColor(1.0F, 1.0F, 1.0F, brightness);
            buffer.addVertex(matrix, (float) c2x, (float) c2y, (float) c2z)
                    .setColor(1.0F, 1.0F, 1.0F, brightness);
            buffer.addVertex(matrix, (float) c3x, (float) c3y, (float) c3z)
                    .setColor(1.0F, 1.0F, 1.0F, brightness);

            buffer.addVertex(matrix, (float) px, (float) py, (float) pz)
                    .setColor(1.0F, 1.0F, 1.0F, brightness);
            buffer.addVertex(matrix, (float) c3x, (float) c3y, (float) c3z)
                    .setColor(1.0F, 1.0F, 1.0F, brightness);
            buffer.addVertex(matrix, (float) c0x, (float) c0y, (float) c0z)
                    .setColor(1.0F, 1.0F, 1.0F, brightness);
        }
        MeshData mesh = buffer.build();
        if (mesh != null) {
            BufferUploader.drawWithShader(mesh);
        }
    }

    /** The Earth: a slowly spinning textured disc at a fixed world position. */
    private static void drawEarth(Matrix4f matrix, double camX, double camY, double camZ, float alpha) {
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

        // Billboard basis with a fallback reference up for looking
        // straight down at the planet.
        double refUpX = 0.0;
        double refUpY = 1.0;
        double refUpZ = 0.0;
        if (Math.abs(dirY) > 0.99) {
            refUpY = 0.0;
            refUpZ = 1.0;
        }
        double rightX = refUpY * dirZ - refUpZ * dirY;
        double rightY = refUpZ * dirX - refUpX * dirZ;
        double rightZ = refUpX * dirY - refUpY * dirX;
        double rightLength = Math.sqrt(rightX * rightX + rightY * rightY + rightZ * rightZ);
        rightX /= rightLength;
        rightY /= rightLength;
        rightZ /= rightLength;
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
    }
}
