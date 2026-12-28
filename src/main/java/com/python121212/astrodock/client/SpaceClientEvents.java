package com.python121212.astrodock.client;

import java.util.Random;

import org.joml.Matrix4f;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.python121212.astrodock.Config;
import com.python121212.astrodock.space.SpaceDimension;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;

/**
 * Client-side sky, fog, starfield and Earth sphere rendering for both
 * the upper Overworld atmosphere (Y = 220..384) and the separate
 * {@code astrodock:space} dimension.
 */
public final class SpaceClientEvents {
    private static final int STAR_COUNT = 260;
    private static final float[] STAR_X = new float[STAR_COUNT];
    private static final float[] STAR_Y = new float[STAR_COUNT];
    private static final float[] STAR_Z = new float[STAR_COUNT];
    private static final float[] STAR_SIZE = new float[STAR_COUNT];
    private static final float[] STAR_BRIGHT = new float[STAR_COUNT];

    private static final int SPHERE_LAT = 16;
    private static final int SPHERE_LON = 24;

    static {
        Random rng = new Random(0xA5720D0CL);
        for (int i = 0; i < STAR_COUNT; i++) {
            double u = rng.nextDouble() * 2.0 - 1.0;
            double theta = rng.nextDouble() * Math.PI * 2.0;
            double r = Math.sqrt(Math.max(0.0, 1.0 - u * u));
            STAR_X[i] = (float) (r * Math.cos(theta) * 110.0);
            STAR_Y[i] = (float) (u * 110.0);
            STAR_Z[i] = (float) (r * Math.sin(theta) * 110.0);
            STAR_SIZE[i] = 0.35F + rng.nextFloat() * 0.45F;
            STAR_BRIGHT[i] = 0.70F + rng.nextFloat() * 0.30F;
        }
    }

    private SpaceClientEvents() {
    }

    public static void onComputeFogColor(ViewportEvent.ComputeFogColor event) {
        if (!Config.SPACE_ENABLED.get()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        if (SpaceDimension.isSpace(mc.level)) {
            event.setRed(0.0F);
            event.setGreen(0.0F);
            event.setBlue(0.0F);
            return;
        }
        if (!SpaceDimension.isOverworld(mc.level)) {
            return;
        }
        double y = event.getCamera().getPosition().y;
        float spaceFactor = SpaceDimension.getOverworldSpaceFactor(y);
        if (spaceFactor <= 0.001F) {
            return;
        }
        event.setRed(Mth.lerp(spaceFactor, event.getRed(), 0.0F));
        event.setGreen(Mth.lerp(spaceFactor, event.getGreen(), 0.0F));
        event.setBlue(Mth.lerp(spaceFactor, event.getBlue(), 0.0F));
    }

    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_SKY) {
            return;
        }
        if (!Config.SPACE_ENABLED.get()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        boolean inSpace = SpaceDimension.isSpace(mc.level);
        if (!inSpace && !SpaceDimension.isOverworld(mc.level)) {
            return;
        }

        Vec3 camPos = event.getCamera().getPosition();
        float skyDarkness = inSpace ? 1.0F : SpaceDimension.getOverworldSpaceFactor(camPos.y);
        float starAlpha = inSpace ? 1.0F : Mth.clamp((skyDarkness - 0.25F) / 0.75F, 0.0F, 1.0F);
        if (skyDarkness <= 0.005F && starAlpha <= 0.005F) {
            return;
        }

        // Use the live model-view matrix from the event so world-space directions
        // (like straight down toward Earth) always match the player's camera pitch/yaw.
        Matrix4f baseMat = new Matrix4f(event.getModelViewMatrix());

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);

        // 1. Cover vanilla sky/sunset so upper atmosphere darkens seamlessly to space black.
        renderSkyBackdrop(baseMat, skyDarkness);

        // 2. Procedural starfield.
        if (starAlpha > 0.005F) {
            renderStars(baseMat, starAlpha);
        }

        // 3. Earth sphere directly below inside astrodock:space, scaling up as you descend.
        if (inSpace) {
            renderEarthSphere(baseMat, camPos.y);
        }

        RenderSystem.enableCull();
        RenderSystem.depthMask(true);
        RenderSystem.enableDepthTest();
        RenderSystem.disableBlend();
    }

    private static void renderSkyBackdrop(Matrix4f mat, float alpha) {
        float s = 150.0F;
        BufferBuilder buffer = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        // -Y (bottom)
        buffer.addVertex(mat, -s, -s, -s).setColor(0.0F, 0.0F, 0.0F, alpha);
        buffer.addVertex(mat, s, -s, -s).setColor(0.0F, 0.0F, 0.0F, alpha);
        buffer.addVertex(mat, s, -s, s).setColor(0.0F, 0.0F, 0.0F, alpha);
        buffer.addVertex(mat, -s, -s, s).setColor(0.0F, 0.0F, 0.0F, alpha);
        // +Y (top)
        buffer.addVertex(mat, -s, s, s).setColor(0.0F, 0.0F, 0.0F, alpha);
        buffer.addVertex(mat, s, s, s).setColor(0.0F, 0.0F, 0.0F, alpha);
        buffer.addVertex(mat, s, s, -s).setColor(0.0F, 0.0F, 0.0F, alpha);
        buffer.addVertex(mat, -s, s, -s).setColor(0.0F, 0.0F, 0.0F, alpha);
        // -Z
        buffer.addVertex(mat, -s, -s, -s).setColor(0.0F, 0.0F, 0.0F, alpha);
        buffer.addVertex(mat, -s, s, -s).setColor(0.0F, 0.0F, 0.0F, alpha);
        buffer.addVertex(mat, s, s, -s).setColor(0.0F, 0.0F, 0.0F, alpha);
        buffer.addVertex(mat, s, -s, -s).setColor(0.0F, 0.0F, 0.0F, alpha);
        // +Z
        buffer.addVertex(mat, s, -s, s).setColor(0.0F, 0.0F, 0.0F, alpha);
        buffer.addVertex(mat, s, s, s).setColor(0.0F, 0.0F, 0.0F, alpha);
        buffer.addVertex(mat, -s, s, s).setColor(0.0F, 0.0F, 0.0F, alpha);
        buffer.addVertex(mat, -s, -s, s).setColor(0.0F, 0.0F, 0.0F, alpha);
        // -X
        buffer.addVertex(mat, -s, -s, s).setColor(0.0F, 0.0F, 0.0F, alpha);
        buffer.addVertex(mat, -s, s, s).setColor(0.0F, 0.0F, 0.0F, alpha);
        buffer.addVertex(mat, -s, s, -s).setColor(0.0F, 0.0F, 0.0F, alpha);
        buffer.addVertex(mat, -s, -s, -s).setColor(0.0F, 0.0F, 0.0F, alpha);
        // +X
        buffer.addVertex(mat, s, -s, -s).setColor(0.0F, 0.0F, 0.0F, alpha);
        buffer.addVertex(mat, s, s, -s).setColor(0.0F, 0.0F, 0.0F, alpha);
        buffer.addVertex(mat, s, s, s).setColor(0.0F, 0.0F, 0.0F, alpha);
        buffer.addVertex(mat, s, -s, s).setColor(0.0F, 0.0F, 0.0F, alpha);

        var mesh = buffer.build();
        if (mesh != null) {
            BufferUploader.drawWithShader(mesh);
        }
    }

    private static void renderStars(Matrix4f mat, float alpha) {
        BufferBuilder buffer = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        for (int i = 0; i < STAR_COUNT; i++) {
            float x = STAR_X[i];
            float y = STAR_Y[i];
            float z = STAR_Z[i];
            float s = STAR_SIZE[i];
            float b = STAR_BRIGHT[i];
            float a = alpha * b;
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
     * Draws Earth as a glowing blue sphere directly below the player in space.
     * As the player descends toward {@link SpaceDimension#SPACE_ENTRY_Y}, the
     * sphere grows larger to visually connect into the Overworld atmosphere.
     */
    private static void renderEarthSphere(Matrix4f baseMat, double playerY) {
        float altitude = (float) Math.max(0.0, playerY - SpaceDimension.SPACE_ENTRY_Y);
        float radius = Mth.clamp(46.0F - altitude * 0.10F, 14.0F, 48.0F);
        float skyDist = 72.0F;

        Matrix4f earthMat = new Matrix4f(baseMat).translate(0.0F, -skyDist, 0.0F);
        // Atmospheric blue halo
        drawColoredSphere(earthMat, radius * 1.12F, 0.38F, 0.72F, 1.0F, 0.38F);
        // Planet core
        drawColoredSphere(earthMat, radius, 0.10F, 0.40F, 0.88F, 1.0F);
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
