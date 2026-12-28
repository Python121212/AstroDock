package com.python121212.astrodock.client;

import java.util.Random;

import org.joml.Matrix4f;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.python121212.astrodock.Config;
import com.python121212.astrodock.space.AtmosphereZone;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;

/**
 * Client-side sky, fog, starfield and distant Earth sphere rendering for
 * the seamless Overworld-to-space transition (Y = 640 .. 10,000+).
 *
 * <p>Uses lightweight procedural vertex geometry (no particles, no extra
 * textures, no server cost) so it stays fast even on modest hardware.</p>
 */
public final class SpaceClientEvents {
    private static final int STAR_COUNT = 260;
    private static final float[] STAR_X = new float[STAR_COUNT];
    private static final float[] STAR_Y = new float[STAR_COUNT];
    private static final float[] STAR_Z = new float[STAR_COUNT];
    private static final float[] STAR_SIZE = new float[STAR_COUNT];
    private static final float[] STAR_BRIGHT = new float[STAR_COUNT];

    private static final int SPHERE_LAT = 14;
    private static final int SPHERE_LON = 24;

    static {
        Random rng = new Random(0xA5720D0CL);
        for (int i = 0; i < STAR_COUNT; i++) {
            double u = rng.nextDouble() * 2.0 - 1.0;
            double theta = rng.nextDouble() * Math.PI * 2.0;
            double r = Math.sqrt(Math.max(0.0, 1.0 - u * u));
            STAR_X[i] = (float) (r * Math.cos(theta) * 140.0);
            STAR_Y[i] = (float) (u * 140.0);
            STAR_Z[i] = (float) (r * Math.sin(theta) * 140.0);
            STAR_SIZE[i] = 0.28F + rng.nextFloat() * 0.42F;
            STAR_BRIGHT[i] = 0.65F + rng.nextFloat() * 0.35F;
        }
    }

    private SpaceClientEvents() {
    }

    public static void onComputeFogColor(ViewportEvent.ComputeFogColor event) {
        if (!Config.SPACE_ENABLED.get()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !mc.level.dimension().equals(Level.OVERWORLD)) {
            return;
        }
        double y = event.getCamera().getPosition().y;
        float darkness = AtmosphereZone.getSkyDarkness(y);
        if (darkness <= 0.001F) {
            return;
        }

        // Blend: normal sky -> deep blue/indigo (mid atmosphere) -> near black (space).
        float baseR = event.getRed();
        float baseG = event.getGreen();
        float baseB = event.getBlue();

        float targetR;
        float targetG;
        float targetB;
        float blend;

        if (y < AtmosphereZone.STRATOSPHERE_START) {
            // Troposphere: sky deepens to rich blue
            blend = (float) AtmosphereZone.smooth01(y, AtmosphereZone.TROPOSPHERE_START, AtmosphereZone.STRATOSPHERE_START);
            targetR = 0.08F;
            targetG = 0.16F;
            targetB = 0.45F;
            event.setRed(Mth.lerp(blend * 0.7F, baseR, targetR));
            event.setGreen(Mth.lerp(blend * 0.7F, baseG, targetG));
            event.setBlue(Mth.lerp(blend * 0.7F, baseB, targetB));
        } else if (y < AtmosphereZone.MESOSPHERE_START) {
            // Stratosphere: ultramarine to deep indigo
            blend = (float) AtmosphereZone.smooth01(y, AtmosphereZone.STRATOSPHERE_START, AtmosphereZone.MESOSPHERE_START);
            targetR = Mth.lerp(blend, 0.08F, 0.02F);
            targetG = Mth.lerp(blend, 0.16F, 0.04F);
            targetB = Mth.lerp(blend, 0.45F, 0.16F);
            event.setRed(Mth.lerp(0.85F, baseR, targetR));
            event.setGreen(Mth.lerp(0.85F, baseG, targetG));
            event.setBlue(Mth.lerp(0.85F, baseB, targetB));
        } else {
            // Mesosphere -> Exosphere -> Space: fade cleanly to black
            blend = (float) AtmosphereZone.smooth01(y, AtmosphereZone.MESOSPHERE_START, AtmosphereZone.SPACE_START);
            targetR = Mth.lerp(blend, 0.02F, 0.0F);
            targetG = Mth.lerp(blend, 0.04F, 0.0F);
            targetB = Mth.lerp(blend, 0.16F, 0.0F);
            event.setRed(Mth.lerp(0.95F, baseR * (1.0F - blend), targetR));
            event.setGreen(Mth.lerp(0.95F, baseG * (1.0F - blend), targetG));
            event.setBlue(Mth.lerp(0.95F, baseB * (1.0F - blend), targetB));
        }
    }

    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_SKY) {
            return;
        }
        if (!Config.SPACE_ENABLED.get()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !mc.level.dimension().equals(Level.OVERWORLD)) {
            return;
        }
        Vec3 camPos = event.getCamera().getPosition();
        double y = camPos.y;
        float starAlpha = AtmosphereZone.getStarVisibility(y);
        float earthAlpha = AtmosphereZone.getEarthSphereVisibility(y);
        if (starAlpha <= 0.005F && earthAlpha <= 0.005F) {
            return;
        }

        PoseStack poseStack = event.getPoseStack();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);

        if (starAlpha > 0.005F) {
            renderStars(poseStack, starAlpha);
        }
        if (earthAlpha > 0.005F) {
            renderEarthSphere(poseStack, camPos, earthAlpha);
        }

        RenderSystem.enableCull();
        RenderSystem.depthMask(true);
        RenderSystem.disableBlend();
    }

    private static void renderStars(PoseStack poseStack, float alpha) {
        Matrix4f mat = poseStack.last().pose();
        BufferBuilder buffer = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        for (int i = 0; i < STAR_COUNT; i++) {
            float x = STAR_X[i];
            float y = STAR_Y[i];
            float z = STAR_Z[i];
            float s = STAR_SIZE[i];
            float b = STAR_BRIGHT[i];
            float a = alpha * b;
            // Simple axis-aligned billboard quad facing origin
            buffer.addVertex(mat, x - s, y - s, z).setColor(b, b, 1.0F, a);
            buffer.addVertex(mat, x + s, y - s, z).setColor(b, b, 1.0F, a);
            buffer.addVertex(mat, x + s, y + s, z).setColor(b, b, 1.0F, a);
            buffer.addVertex(mat, x - s, y + s, z).setColor(b, b, 1.0F, a);
        }
        var mesh = buffer.build();
        if (mesh != null) {
            BufferUploader.drawWithShader(mesh);
        }
    }

    /**
     * Draws Earth as a lightweight blue sphere with a subtle atmospheric halo
     * in the direction of the Overworld origin below the player.
     */
    private static void renderEarthSphere(PoseStack poseStack, Vec3 camPos, float alpha) {
        // Direction from the player toward Earth's center (origin at Y = -2000 for visual curvature).
        double dx = -camPos.x;
        double dy = -2000.0 - camPos.y;
        double dz = -camPos.z;
        double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (dist < 1.0) {
            return;
        }
        double dirX = dx / dist;
        double dirY = dy / dist;
        double dirZ = dz / dist;

        // Place the sphere at a comfortable sky distance and scale smoothly with altitude.
        float skyDist = 90.0F;
        float radius = (float) Mth.clamp(28.0 * (12000.0 / Math.max(dist, 4000.0)), 6.0, 42.0);

        poseStack.pushPose();
        poseStack.translate(dirX * skyDist, dirY * skyDist, dirZ * skyDist);
        Matrix4f mat = poseStack.last().pose();

        // Core planet sphere (ocean blue + subtle green/white variation)
        drawColoredSphere(mat, radius, 0.14F, 0.36F, 0.78F, alpha);
        // Atmospheric rim halo
        drawColoredSphere(mat, radius * 1.07F, 0.45F, 0.72F, 1.0F, alpha * 0.28F);

        poseStack.popPose();
    }

    private static void drawColoredSphere(Matrix4f mat, float radius, float r, float g, float b, float a) {
        BufferBuilder buffer = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        for (int i = 0; i < SPHERE_LAT; i++) {
            double theta0 = Math.PI * ((double) i / SPHERE_LAT - 0.5);
            double theta1 = Math.PI * ((double) (i + 1) / SPHERE_LAT - 0.5);
            float y0 = (float) Math.sin(theta0) * radius;
            float y1 = (float) Math.sin(theta1) * radius;
            float r0 = (float) Math.cos(theta0) * radius;
            float r1 = (float) Math.cos(theta1) * radius;

            // Simple vertical lighting gradient so the sphere reads as 3D.
            float shade0 = 0.65F + 0.35F * (float) Math.sin(theta0);
            float shade1 = 0.65F + 0.35F * (float) Math.sin(theta1);

            for (int j = 0; j < SPHERE_LON; j++) {
                double phi0 = 2.0 * Math.PI * ((double) j / SPHERE_LON);
                double phi1 = 2.0 * Math.PI * ((double) (j + 1) / SPHERE_LON);
                float c0 = (float) Math.cos(phi0);
                float s0 = (float) Math.sin(phi0);
                float c1 = (float) Math.cos(phi1);
                float s1 = (float) Math.sin(phi1);

                buffer.addVertex(mat, r0 * c0, y0, r0 * s0).setColor(r * shade0, g * shade0, b * shade0, a);
                buffer.addVertex(mat, r0 * c1, y0, r0 * s1).setColor(r * shade0, g * shade0, b * shade0, a);
                buffer.addVertex(mat, r1 * c1, y1, r1 * s1).setColor(r * shade1, g * shade1, b * shade1, a);
                buffer.addVertex(mat, r1 * c0, y1, r1 * s0).setColor(r * shade1, g * shade1, b * shade1, a);
            }
        }
        var mesh = buffer.build();
        if (mesh != null) {
            BufferUploader.drawWithShader(mesh);
        }
    }
}
