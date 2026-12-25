package com.python121212.astrodock.client;

import java.util.Random;

import org.joml.Matrix4f;
import org.joml.Vector3f;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;

import com.python121212.astrodock.AstroDock;
import com.python121212.astrodock.Config;
import com.python121212.astrodock.space.PlanetPositions;
import com.python121212.astrodock.space.SpaceZones;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/**
 * Draws Earth, the Moon and the starfield as large textured spheres
 * in the world (no fog shader, so they are not fogged out at their
 * real distance). Each planet sits at a fixed world position (see
 * {@link PlanetPositions}); for rendering it is placed at a clamped
 * distance from the camera with its radius scaled by the same
 * factor, which preserves its exact angular size: close up the
 * planet fills the view, far away it shrinks to a round disc. That
 * gives the realistic leave/return view - Earth grows from a small
 * round planet to a screen-filling surface as you descend (with
 * {@link SpaceZones#earthAlpha} fading the sphere out so the real
 * terrain takes over for landing), and the Moon grows the same way
 * as you fly toward it through space.
 *
 * <p>Lighting is baked per vertex from the sun direction, giving a
 * day side and a night side; Earth also gets a translucent blue
 * atmosphere rim at its limb. Stars are small quads on a shell
 * around the camera, fading in with altitude.</p>
 */
public final class PlanetRenderer {
    private static final ResourceLocation EARTH_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(AstroDock.MODID, "textures/planet/earth.png");
    private static final ResourceLocation MOON_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(AstroDock.MODID, "textures/planet/moon.png");

    // Render planets at most this far from the camera (radius scaled
    // to match), so they always stay inside the far plane.
    private static final double RENDER_DISTANCE = 150.0;
    private static final double STAR_SHELL_RADIUS = 140.0;
    private static final int LAT_STEPS = 36;
    private static final int LON_STEPS = 48;
    // One full Earth rotation per Minecraft day.
    private static final double EARTH_ROTATION_PER_TICK = Math.PI * 2.0 / 24000.0;

    // Deterministic star directions (unit vectors) + brightness/size.
    private static final double[][] STARS = makeStars();

    private PlanetRenderer() {
    }

    private static double[][] makeStars() {
        Random random = new Random(4242L);
        double[][] stars = new double[800][5];
        for (int i = 0; i < stars.length; i++) {
            double x;
            double y;
            double z;
            double length;
            do {
                x = random.nextGaussian();
                y = random.nextGaussian();
                z = random.nextGaussian();
                length = Math.sqrt(x * x + y * y + z * z);
            } while (length < 1.0E-4 || length > 100.0);
            stars[i][0] = x / length;
            stars[i][1] = y / length;
            stars[i][2] = z / length;
            stars[i][3] = 0.35 + random.nextDouble() * 0.65; // brightness
            stars[i][4] = 0.5 + random.nextDouble() * 0.9;   // quad size
        }
        return stars;
    }

    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) {
            return;
        }
        if (!Config.SPACE_ENABLED.get()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            return;
        }
        if (mc.level.dimension() != Level.OVERWORLD) {
            return;
        }

        float partial = event.getPartialTick().getRealtimeDeltaTicks();
        Vec3 cameraPos = mc.gameRenderer.getMainCamera().getPosition();
        double playerY = mc.player.getY();

        // Sun direction in the world: up at noon, east/west at the
        // horizon at dawn/dusk, with vanilla's slight z tilt.
        float timeOfDay = mc.level.getTimeOfDay(partial);
        double sunAngle = (timeOfDay - 0.25) * Math.PI * 2.0;
        Vector3f sunDir = new Vector3f(
                (float) -Math.sin(sunAngle),
                (float) Math.cos(sunAngle),
                0.35F).normalize();

        PoseStack pose = event.getPoseStack();
        pose.pushPose();
        pose.translate(-cameraPos.x, -cameraPos.y, -cameraPos.z);
        Matrix4f matrix = pose.last().pose();

        double starAlpha = SpaceZones.starFactor(playerY);
        if (starAlpha > 0.01) {
            drawStars(matrix, cameraPos, starAlpha);
        }

        double earthAlpha = SpaceZones.earthAlpha(playerY);
        if (earthAlpha > 0.0) {
            double rotation = (mc.level.getGameTime() + partial) * EARTH_ROTATION_PER_TICK;
            drawPlanet(matrix, EARTH_TEXTURE, PlanetPositions.EARTH_CENTER,
                    PlanetPositions.EARTH_RADIUS, earthAlpha, rotation, sunDir, cameraPos, false);
            // Atmosphere limb glow.
            drawPlanet(matrix, EARTH_TEXTURE, PlanetPositions.EARTH_CENTER,
                    PlanetPositions.EARTH_RADIUS * 1.03, earthAlpha, rotation, sunDir, cameraPos, true);
        }

        drawPlanet(matrix, MOON_TEXTURE, PlanetPositions.MOON_CENTER,
                PlanetPositions.MOON_RADIUS, 1.0, 0.7, sunDir, cameraPos, false);

        pose.popPose();
    }

    private static void drawPlanet(Matrix4f matrix, ResourceLocation texture, Vec3 trueCenter,
                                   double trueRadius, double alpha, double rotationY,
                                   Vector3f sunDir, Vec3 cameraPos, boolean atmosphere) {
        Vec3 toCenter = trueCenter.subtract(cameraPos);
        double distance = toCenter.length();
        if (distance < 1.0E-4) {
            return;
        }
        double scale = Math.min(distance, RENDER_DISTANCE) / distance;
        Vec3 center = cameraPos.add(toCenter.scale(scale));
        double radius = trueRadius * scale;

        BufferBuilder builder = new BufferBuilder(new ByteBufferBuilder(1 << 15),
                VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        VertexConsumer consumer = builder;

        double cosRot = Math.cos(rotationY);
        double sinRot = Math.sin(rotationY);

        for (int lat = 0; lat < LAT_STEPS; lat++) {
            double phi0 = -Math.PI / 2.0 + (double) lat / LAT_STEPS * Math.PI;
            double phi1 = -Math.PI / 2.0 + (double) (lat + 1) / LAT_STEPS * Math.PI;
            for (int lon = 0; lon < LON_STEPS; lon++) {
                double theta0 = (double) lon / LON_STEPS * Math.PI * 2.0;
                double theta1 = (double) (lon + 1) / LON_STEPS * Math.PI * 2.0;
                float u0 = (float) lon / LON_STEPS;
                float u1 = (float) (lon + 1) / LON_STEPS;
                float v0 = (float) (1.0 - (phi0 + Math.PI / 2.0) / Math.PI);
                float v1 = (float) (1.0 - (phi1 + Math.PI / 2.0) / Math.PI);
                emitSphereVertex(consumer, matrix, center, radius, phi0, theta0, u0, v0,
                        cosRot, sinRot, sunDir, cameraPos, alpha, atmosphere);
                emitSphereVertex(consumer, matrix, center, radius, phi0, theta1, u1, v0,
                        cosRot, sinRot, sunDir, cameraPos, alpha, atmosphere);
                emitSphereVertex(consumer, matrix, center, radius, phi1, theta1, u1, v1,
                        cosRot, sinRot, sunDir, cameraPos, alpha, atmosphere);
                emitSphereVertex(consumer, matrix, center, radius, phi1, theta0, u0, v1,
                        cosRot, sinRot, sunDir, cameraPos, alpha, atmosphere);
            }
        }

        drawWithShader(builder, texture, true);
    }

    private static void emitSphereVertex(VertexConsumer consumer, Matrix4f matrix, Vec3 center,
                                         double radius, double phi, double theta, float u, float v,
                                         double cosRot, double sinRot, Vector3f sunDir,
                                         Vec3 cameraPos, double alpha, boolean atmosphere) {
        double nx = Math.cos(phi) * Math.cos(theta);
        double ny = Math.sin(phi);
        double nz = Math.cos(phi) * Math.sin(theta);
        // Rotate the surface point around the Y axis.
        double rx = nx * cosRot + nz * sinRot;
        double rz = -nx * sinRot + nz * cosRot;
        double x = center.x + rx * radius;
        double y = center.y + ny * radius;
        double z = center.z + rz * radius;

        int red;
        int green;
        int blue;
        int alphaByte;
        if (atmosphere) {
            // Fresnel-ish rim: strongest where the surface turns
            // away from the camera (the limb), transparent facing us.
            double vx = cameraPos.x - x;
            double vy = cameraPos.y - y;
            double vz = cameraPos.z - z;
            double vLen = Math.sqrt(vx * vx + vy * vy + vz * vz);
            double facing = vLen > 1.0E-4
                    ? Math.abs((rx * vx + ny * vy + rz * vz) / vLen)
                    : 1.0;
            double rim = Math.pow(1.0 - facing, 2.5);
            red = 90;
            green = 150;
            blue = 255;
            alphaByte = (int) Math.max(0.0, Math.min(255.0, 255.0 * alpha * rim * 0.55));
        } else {
            double dot = rx * sunDir.x + ny * sunDir.y + rz * sunDir.z;
            double shade = 0.25 + 0.75 * Math.max(0.0, dot);
            int brightness = (int) Math.max(0.0, Math.min(255.0, 255.0 * shade));
            red = brightness;
            green = brightness;
            blue = brightness;
            alphaByte = (int) Math.max(0.0, Math.min(255.0, 255.0 * alpha));
        }

        consumer.addVertex(matrix, (float) x, (float) y, (float) z)
                .setUv(u, v)
                .setColor(red, green, blue, alphaByte);
    }

    private static void drawStars(Matrix4f matrix, Vec3 cameraPos, double alpha) {
        BufferBuilder builder = new BufferBuilder(new ByteBufferBuilder(1 << 15),
                VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        VertexConsumer consumer = builder;

        for (double[] star : STARS) {
            Vec3 dir = new Vec3(star[0], star[1], star[2]);
            Vec3 ref = Math.abs(dir.y) > 0.9 ? new Vec3(1.0, 0.0, 0.0) : new Vec3(0.0, 1.0, 0.0);
            Vec3 tangent1 = dir.cross(ref).normalize();
            Vec3 tangent2 = dir.cross(tangent1).normalize();
            double size = star[4];
            Vec3 center = cameraPos.add(dir.scale(STAR_SHELL_RADIUS));
            int brightness = (int) Math.max(0.0, Math.min(255.0, 255.0 * alpha * star[3]));
            Vec3[] corners = {
                    center.subtract(tangent1.scale(size)).subtract(tangent2.scale(size)),
                    center.add(tangent1.scale(size)).subtract(tangent2.scale(size)),
                    center.add(tangent1.scale(size)).add(tangent2.scale(size)),
                    center.subtract(tangent1.scale(size)).add(tangent2.scale(size))
            };
            for (Vec3 corner : corners) {
                consumer.addVertex(matrix, (float) corner.x, (float) corner.y, (float) corner.z)
                        .setUv(0.5F, 0.5F)
                        .setColor(255, 255, 255, brightness);
            }
        }

        drawWithShader(builder, MOON_TEXTURE, true);
    }

    private static void drawWithShader(BufferBuilder builder, ResourceLocation texture, boolean blend) {
        RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
        RenderSystem.setShaderTexture(0, texture);
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(true);
        RenderSystem.disableCull();
        if (blend) {
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
        }
        BufferUploader.drawWithShader(builder.buildOrThrow());
        RenderSystem.enableCull();
        if (blend) {
            RenderSystem.disableBlend();
        }
    }
}
