package com.python121212.astrodock.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.python121212.astrodock.AstroDock;
import com.python121212.astrodock.glue.GlueAreaCache;
import com.python121212.astrodock.glue.GlueData;
import com.python121212.astrodock.network.SubLevelHitPackets;

import dev.ryanhcode.sable.Sable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/**
 * Client-side Super Glue handling:
 *
 * <ul>
 *   <li>Right-click selects the first corner, right-clicking the opposite
 *       corner completes the area (green preview box while selecting).</li>
 *   <li>Holding Super Glue shows the synced glue areas as green outlines.</li>
 *   <li>Left-clicking a glued block while holding Super Glue removes the
 *       glue there.</li>
 * </ul>
 *
 * Physical mouse presses (not the repeated use events) drive the corner
 * selection, so holding the button does not complete the selection by
 * itself.
 */
public final class GlueClientEvents {
    private static BlockPos firstCorner;
    private static int syncTimer;
    private static int hintTimer;

    private GlueClientEvents() {
    }

    public static void onMouseButtonPre(InputEvent.MouseButton.Pre event) {
        if (event.getButton() != GLFW.GLFW_MOUSE_BUTTON_RIGHT || event.getAction() != GLFW.GLFW_PRESS) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen != null || mc.player == null || mc.level == null
                || !(mc.hitResult instanceof BlockHitResult hit)) {
            return;
        }
        InteractionHand hand = glueHand(mc);
        if (hand == null) {
            return;
        }
        BlockPos pos = hit.getBlockPos();
        if (Sable.HELPER.getContainingClient(pos) != null) {
            return;
        }
        if (mc.player.isShiftKeyDown() && firstCorner != null) {
            firstCorner = null;
            event.setCanceled(true);
            return;
        }
        event.setCanceled(true);
        if (firstCorner == null) {
            firstCorner = pos.immutable();
            hintTimer = 40;
            mc.player.displayClientMessage(
                    Component.translatable("astrodock.message.super_glue.click_again"), true);
            mc.player.swing(hand);
            return;
        }
        GlueData.Area area = GlueData.Area.of(firstCorner, pos);
        firstCorner = null;
        if (!GlueData.isValidSize(area)) {
            int dx = area.max().getX() - area.min().getX();
            int dy = area.max().getY() - area.min().getY();
            int dz = area.max().getZ() - area.min().getZ();
            String key = Math.max(dx, Math.max(dy, dz)) > GlueData.MAX_CORNER_DISTANCE
                    ? "astrodock.message.super_glue.too_far"
                    : "astrodock.message.super_glue.too_big";
            mc.player.displayClientMessage(Component.translatable(key), true);
            return;
        }
        PacketDistributor.sendToServer(new SubLevelHitPackets.GlueAreaPayload(
                area.min(), area.max(), hand == InteractionHand.OFF_HAND ? 1 : 0));
        mc.player.swing(hand);
    }

    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (!event.getLevel().isClientSide() || event.getEntity().isSpectator()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || glueHand(mc) == null) {
            return;
        }
        BlockPos pos = event.getPos();
        if (Sable.HELPER.getContainingClient(pos) != null) {
            return;
        }
        boolean glued = GlueAreaCache.get(mc.level.dimension().location()).stream()
                .anyMatch(area -> area.contains(pos));
        if (!glued) {
            return;
        }
        event.setCanceled(true);
        PacketDistributor.sendToServer(new SubLevelHitPackets.GlueRemovePayload(pos.immutable()));
        GlueAreaCache.removeContaining(pos);
        if (firstCorner != null
                && GlueData.Area.of(firstCorner, firstCorner).contains(pos)) {
            firstCorner = null;
        }
    }

    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            firstCorner = null;
            syncTimer = 0;
            return;
        }
        if (glueHand(mc) == null) {
            firstCorner = null;
            syncTimer = 0;
            return;
        }
        if (firstCorner != null && --hintTimer <= 0) {
            hintTimer = 40;
            mc.player.displayClientMessage(
                    Component.translatable("astrodock.message.super_glue.click_again"), true);
        }
        if (--syncTimer <= 0) {
            syncTimer = 20;
            if (mc.getConnection() != null) {
                PacketDistributor.sendToServer(new SubLevelHitPackets.GlueSyncRequestPayload());
            }
        }
    }

    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || glueHand(mc) == null) {
            return;
        }
        PoseStack pose = event.getPoseStack();
        var bufferSource = mc.renderBuffers().bufferSource();
        VertexConsumer consumer = bufferSource.getBuffer(RenderType.debugQuads());
        for (GlueData.Area area : GlueAreaCache.get(mc.level.dimension().location())) {
            drawBox(pose, consumer, area, 0.2F, 1.0F, 0.2F, 0.9F);
        }
        if (firstCorner != null && mc.hitResult instanceof BlockHitResult hit) {
            GlueData.Area preview = GlueData.Area.of(firstCorner, hit.getBlockPos());
            if (GlueData.isValidSize(preview)) {
                drawBox(pose, consumer, preview, 0.4F, 1.0F, 0.4F, 1.0F);
            } else {
                drawBox(pose, consumer, preview, 1.0F, 0.25F, 0.25F, 1.0F);
            }
        }
        bufferSource.endBatch(RenderType.debugQuads());
    }

    // Draws a glue area as a translucent fill plus a thick frame made of
    // beams along the 12 edges, like Create's selection outline.
    private static void drawBox(PoseStack pose, VertexConsumer consumer, GlueData.Area area,
            float red, float green, float blue, float alpha) {
        double expand = 0.002;
        double minX = area.min().getX() - expand;
        double minY = area.min().getY() - expand;
        double minZ = area.min().getZ() - expand;
        double maxX = area.max().getX() + 1.0 + expand;
        double maxY = area.max().getY() + 1.0 + expand;
        double maxZ = area.max().getZ() + 1.0 + expand;

        addBoxFaces(pose, consumer, minX, minY, minZ, maxX, maxY, maxZ, red, green, blue, alpha * 0.13F);

        double t = 0.022;
        for (double y : new double[] {minY, maxY}) {
            for (double z : new double[] {minZ, maxZ}) {
                addBoxFaces(pose, consumer, minX, y - t, z - t, maxX, y + t, z + t, red, green, blue, alpha);
            }
        }
        for (double x : new double[] {minX, maxX}) {
            for (double z : new double[] {minZ, maxZ}) {
                addBoxFaces(pose, consumer, x - t, minY, z - t, x + t, maxY, z + t, red, green, blue, alpha);
            }
        }
        for (double x : new double[] {minX, maxX}) {
            for (double y : new double[] {minY, maxY}) {
                addBoxFaces(pose, consumer, x - t, y - t, minZ, x + t, y + t, maxZ, red, green, blue, alpha);
            }
        }
    }

    private static void addBoxFaces(PoseStack pose, VertexConsumer consumer,
            double minX, double minY, double minZ, double maxX, double maxY, double maxZ,
            float red, float green, float blue, float alpha) {
        Vec3 c000 = new Vec3(minX, minY, minZ);
        Vec3 c100 = new Vec3(maxX, minY, minZ);
        Vec3 c110 = new Vec3(maxX, maxY, minZ);
        Vec3 c010 = new Vec3(minX, maxY, minZ);
        Vec3 c001 = new Vec3(minX, minY, maxZ);
        Vec3 c101 = new Vec3(maxX, minY, maxZ);
        Vec3 c111 = new Vec3(maxX, maxY, maxZ);
        Vec3 c011 = new Vec3(minX, maxY, maxZ);
        quad(pose, consumer, c001, c101, c111, c011, red, green, blue, alpha);
        quad(pose, consumer, c100, c000, c010, c110, red, green, blue, alpha);
        quad(pose, consumer, c100, c110, c111, c101, red, green, blue, alpha);
        quad(pose, consumer, c000, c001, c011, c010, red, green, blue, alpha);
        quad(pose, consumer, c010, c011, c111, c110, red, green, blue, alpha);
        quad(pose, consumer, c000, c100, c101, c001, red, green, blue, alpha);
    }

    private static void quad(PoseStack pose, VertexConsumer consumer, Vec3 a, Vec3 b, Vec3 c, Vec3 d,
            float red, float green, float blue, float alpha) {
        // Both windings so the faces show regardless of culling.
        addVertex(pose, consumer, a, red, green, blue, alpha);
        addVertex(pose, consumer, b, red, green, blue, alpha);
        addVertex(pose, consumer, c, red, green, blue, alpha);
        addVertex(pose, consumer, d, red, green, blue, alpha);
        addVertex(pose, consumer, d, red, green, blue, alpha);
        addVertex(pose, consumer, c, red, green, blue, alpha);
        addVertex(pose, consumer, b, red, green, blue, alpha);
        addVertex(pose, consumer, a, red, green, blue, alpha);
    }

    private static void addVertex(PoseStack pose, VertexConsumer consumer, Vec3 pos,
            float red, float green, float blue, float alpha) {
        consumer.addVertex(pose.last(), (float) pos.x, (float) pos.y, (float) pos.z)
                .setColor(red, green, blue, alpha);
    }

    private static InteractionHand glueHand(Minecraft mc) {
        if (isGlue(mc.player.getMainHandItem())) {
            return InteractionHand.MAIN_HAND;
        }
        if (isGlue(mc.player.getOffhandItem())) {
            return InteractionHand.OFF_HAND;
        }
        return null;
    }

    private static boolean isGlue(ItemStack stack) {
        return stack.is(AstroDock.SUPER_GLUE.get());
    }
}
