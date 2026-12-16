package dev.astrodock;

import java.util.UUID;
import java.util.function.BiConsumer;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Shows other players when someone is holding an iron handle. */
public record IronHandleStatePayload(UUID player, boolean holding) implements CustomPacketPayload {
    public static final Type<IronHandleStatePayload> TYPE = new Type<>(AstroDock.id("iron_handle_state"));
    public static final StreamCodec<RegistryFriendlyByteBuf, IronHandleStatePayload> STREAM_CODEC = StreamCodec.of(
            (buffer, payload) -> {
                buffer.writeUUID(payload.player());
                buffer.writeBoolean(payload.holding());
            }, buffer -> new IronHandleStatePayload(buffer.readUUID(), buffer.readBoolean()));
    private static BiConsumer<UUID, Boolean> clientState = (player, holding) -> {};

    public static void setClientState(final BiConsumer<UUID, Boolean> state) {
        clientState = state;
    }

    public static void handle(final IronHandleStatePayload payload, final IPayloadContext context) {
        context.enqueueWork(() -> clientState.accept(payload.player(), payload.holding()));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
