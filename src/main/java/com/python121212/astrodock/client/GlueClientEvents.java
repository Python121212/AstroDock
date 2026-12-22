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
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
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
            mc.level.playSound(mc.player, pos, SoundEvents.BLOCK_SLIME_BLOCK_PLACE,
                    SoundSource.BLOCKS, 0.5F, 0.85F);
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
        mc.level.playSound(mc.player, pos, SoundEvents.BLOCK_SLIME_BLOCK_PLACE,
                SoundSource.BLOCKS, 0.5F, 0.95F);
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
        VertexConsumer consumer = bufferSource.getBuffer(RenderType.lines());
        // The level-render pose stack is camera-relative: world coordinates
        // must be shifted by the camera position, otherwise the boxes are
        // drawn far away from where they actually are. (Create's Outliner
        // does the same camera-relative drawing.)
        Vec3 cameraPos = mc.gameRenderer.getMainCamera().getPosition();
        pose.pushPose();
        pose.translate(-cameraPos.x, -cameraPos.y, -cameraPos.z);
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
        pose.popPose();
        bufferSource.endBatch(RenderType.lines());
    }

    // Draws a glue area as a thick-looking frame: the vanilla line box is
    // rendered at several slight offsets so the edges read as one bold
    // band, like Create's selection outline.
    private static void drawBox(PoseStack pose, VertexConsumer consumer, GlueData.Area area,
            float red, float green, float blue, float alpha) {
        double[] offsets = {-0.03, -0.015, 0.0, 0.015, 0.03};
        for (double offset : offsets) {
            double expand = 0.002 + offset;
            net.minecraft.client.renderer.LevelRenderer.renderLineBox(pose, consumer,
                    area.min().getX() - expand, area.min().getY() - expand, area.min().getZ() - expand,
                    area.max().getX() + 1.0 + expand, area.max().getY() + 1.0 + expand,
                    area.max().getZ() + 1.0 + expand,
                    red, green, blue, alpha);
        }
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
