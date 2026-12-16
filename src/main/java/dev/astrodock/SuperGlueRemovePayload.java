package dev.astrodock;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** A creative-safe left click that removes glue without punching or breaking the block. */
public record SuperGlueRemovePayload(BlockPos pos) implements CustomPacketPayload {
    public static final Type<SuperGlueRemovePayload> TYPE = new Type<>(AstroDock.id("super_glue_remove"));
    public static final StreamCodec<RegistryFriendlyByteBuf, SuperGlueRemovePayload> STREAM_CODEC = StreamCodec.of(
            (buffer, payload) -> buffer.writeBlockPos(payload.pos()),
            buffer -> new SuperGlueRemovePayload(buffer.readBlockPos()));

    public static void handle(final SuperGlueRemovePayload payload, final IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player && SuperGlueItem.holdingMain(player)) {
                SuperGlueItem.remove(player, payload.pos());
            }
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
