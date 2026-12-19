package dev.astrodock.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.astrodock.AstroDock;
import dev.astrodock.glue.GlueRegion;
import dev.astrodock.item.SuperAdhesiveItem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Draws the glued boxes in green while the super adhesive is in a hand, and the half-made selection
 * in yellow so the second corner can be aimed before committing.
 */
@EventBusSubscriber(modid = AstroDock.MODID, value = Dist.CLIENT)
public final class GlueRenderer {
    /** Boxes further away than this are not drawn. */
    private static final double VIEW_DISTANCE = 64.0;
    /** Matches {@link SuperAdhesiveItem#MAX_DISTANCE}; a longer selection is drawn red. */
    private static final double MAX_DISTANCE = SuperAdhesiveItem.MAX_DISTANCE;

    private GlueRenderer() {
    }

    @SubscribeEvent
    public static void onRenderLevel(final RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) {
            return;
        }
        final Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null) {
            return;
        }
        final ItemStack held = heldAdhesive(minecraft);
        if (held.isEmpty()) {
            ClientGlueCache.clear();
            return;
        }

        final Vec3 camera = event.getCamera().getPosition();
        final PoseStack pose = event.getPoseStack();
        final MultiBufferSource.BufferSource buffers = minecraft.renderBuffers().bufferSource();
        final VertexConsumer lines = buffers.getBuffer(RenderType.lines());

        pose.pushPose();
        pose.translate(-camera.x, -camera.y, -camera.z);

        for (final GlueRegion region : ClientGlueCache.regions()) {
            final var box = region.outline();
            if (box.distanceToSqr(camera) > VIEW_DISTANCE * VIEW_DISTANCE) {
                continue;
            }
            LevelRenderer.renderLineBox(pose, lines, box, 0.35F, 1.0F, 0.45F, 0.9F);
        }

        final BlockPos corner = SuperAdhesiveItem.selectedCorner(held);
        if (corner != null && minecraft.hitResult instanceof BlockHitResult hit
                && minecraft.hitResult.getType() == HitResult.Type.BLOCK) {
            // Mark the anchor itself so the first corner is visible even when the box is far away.
            LevelRenderer.renderLineBox(pose, lines, new AABB(corner).inflate(0.002),
                    1.0F, 0.85F, 0.3F, 0.95F);
            final boolean reachable = corner.distSqr(hit.getBlockPos()) <= MAX_DISTANCE * MAX_DISTANCE;
            LevelRenderer.renderLineBox(pose, lines,
                    GlueRegion.of(corner, hit.getBlockPos()).outline(),
                    reachable ? 1.0F : 0.95F, reachable ? 0.85F : 0.25F, reachable ? 0.3F : 0.25F, 0.95F);
        }

        buffers.endBatch(RenderType.lines());
        pose.popPose();
    }

    @Nullable
    private static ItemStack heldAdhesive(final Minecraft minecraft) {
        if (minecraft.player == null) {
            return ItemStack.EMPTY;
        }
        final ItemStack main = minecraft.player.getMainHandItem();
        if (main.getItem() instanceof SuperAdhesiveItem) {
            return main;
        }
        final ItemStack off = minecraft.player.getOffhandItem();
        return off.getItem() instanceof SuperAdhesiveItem ? off : ItemStack.EMPTY;
    }
}
