package dev.astrodock;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Client input for a handle; the server owns the actual player movement and physics constraint. */
public record IronHandlePayload(BlockPos pos, boolean moving, boolean release, double distance) implements CustomPacketPayload {
    public static final Type<IronHandlePayload> TYPE = new Type<>(AstroDock.id("iron_handle"));
    public static final StreamCodec<RegistryFriendlyByteBuf, IronHandlePayload> STREAM_CODEC = StreamCodec.of(
            (buffer, payload) -> {
                buffer.writeBlockPos(payload.pos());
                buffer.writeBoolean(payload.moving());
                buffer.writeBoolean(payload.release());
                buffer.writeDouble(payload.distance());
            }, buffer -> new IronHandlePayload(buffer.readBlockPos(), buffer.readBoolean(), buffer.readBoolean(), buffer.readDouble()));

    public static void handle(final IronHandlePayload payload, final IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                IronHandleInteraction.update(player, payload);
            }
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
