package dev.astrodock;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Replaces a player's visible glue outlines and first corner; it never exposes other players' selections. */
public record SuperGlueStatePayload(UUID selectionOwner, BlockPos selection, List<Outline> outlines) implements CustomPacketPayload {
    public static final Type<SuperGlueStatePayload> TYPE = new Type<>(AstroDock.id("super_glue_state"));
    public static final StreamCodec<RegistryFriendlyByteBuf, SuperGlueStatePayload> STREAM_CODEC = StreamCodec.of(
            SuperGlueStatePayload::write, SuperGlueStatePayload::read);

    private static void write(final RegistryFriendlyByteBuf buffer, final SuperGlueStatePayload payload) {
        buffer.writeUUID(payload.selectionOwner());
        buffer.writeBoolean(payload.selection() != null);
        if (payload.selection() != null) {
            buffer.writeBlockPos(payload.selection());
        }
        buffer.writeVarInt(payload.outlines().size());
        for (final Outline outline : payload.outlines()) {
            buffer.writeUUID(outline.owner());
            final SuperGlueRegions.Box box = outline.box();
            buffer.writeVarInt(box.minX());
            buffer.writeVarInt(box.minY());
            buffer.writeVarInt(box.minZ());
            buffer.writeVarInt(box.maxX());
            buffer.writeVarInt(box.maxY());
            buffer.writeVarInt(box.maxZ());
        }
    }

    private static SuperGlueStatePayload read(final RegistryFriendlyByteBuf buffer) {
        final UUID owner = buffer.readUUID();
        final BlockPos selection = buffer.readBoolean() ? buffer.readBlockPos() : null;
        final int size = buffer.readVarInt();
        if (size < 0 || size > SuperGlueData.MAX_OUTLINES) {
            throw new IllegalArgumentException("Invalid super glue outline count");
        }
        final List<Outline> outlines = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            final UUID outlineOwner = buffer.readUUID();
            final SuperGlueRegions.Box box = new SuperGlueRegions.Box(buffer.readVarInt(), buffer.readVarInt(),
                    buffer.readVarInt(), buffer.readVarInt(), buffer.readVarInt(), buffer.readVarInt());
            if (box.volume() > SuperGlueRegions.MAX_VOLUME) {
                throw new IllegalArgumentException("Invalid super glue outline volume");
            }
            outlines.add(new Outline(outlineOwner, box));
        }
        return new SuperGlueStatePayload(owner, selection, List.copyOf(outlines));
    }

    public static void handle(final SuperGlueStatePayload payload, final IPayloadContext context) {
        context.enqueueWork(() -> SuperGlueItem.clientState(payload));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public record Outline(UUID owner, SuperGlueRegions.Box box) {}
}
