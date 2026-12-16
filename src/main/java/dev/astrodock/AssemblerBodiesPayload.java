package dev.astrodock;

import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Synchronizes assembler ownership for interactions with bodies whose assembler has been broken. */
public record AssemblerBodiesPayload(UUID subLevelId, boolean managed) implements CustomPacketPayload {
    public static final Type<AssemblerBodiesPayload> TYPE = new Type<>(AstroDock.id("assembler_bodies"));
    public static final StreamCodec<RegistryFriendlyByteBuf, AssemblerBodiesPayload> STREAM_CODEC = StreamCodec.of(
            (buffer, payload) -> {
                buffer.writeUUID(payload.subLevelId());
                buffer.writeBoolean(payload.managed());
            },
            buffer -> new AssemblerBodiesPayload(buffer.readUUID(), buffer.readBoolean()));

    public static void handle(final AssemblerBodiesPayload payload, final IPayloadContext context) {
        context.enqueueWork(() -> PhysicsAssemblerBlock.setManagedBody(payload.subLevelId(), payload.managed()));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
