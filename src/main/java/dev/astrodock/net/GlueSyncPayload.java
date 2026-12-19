package dev.astrodock.net;

import dev.astrodock.AstroDock;
import dev.astrodock.client.ClientGlueCache;
import dev.astrodock.glue.GlueRegion;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.List;

/** Sends the glued boxes of a level to the client so the green outlines can be drawn. */
public record GlueSyncPayload(List<GlueRegion> regions) implements CustomPacketPayload {
    public static final int MAX_REGIONS = 256;

    public static final Type<GlueSyncPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(AstroDock.MODID, "glue_sync"));

    public static final StreamCodec<ByteBuf, GlueSyncPayload> STREAM_CODEC = StreamCodec.composite(
            GlueRegion.STREAM_CODEC.apply(ByteBufCodecs.list()), GlueSyncPayload::regions,
            GlueSyncPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(final GlueSyncPayload payload, final IPayloadContext context) {
        // Runs on the client only; the cache lives in a client-only class.
        context.enqueueWork(() -> ClientGlueCache.apply(payload.regions()));
    }
}
