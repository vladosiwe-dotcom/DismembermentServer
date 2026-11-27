package net.realisticdismemberment.network;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.realisticdismemberment.RealisticDismemberment;

/** Server to client: full body-state snapshot of one entity (2 bytes per part). */
public record BodyStateSyncPayload(int entityId, byte[] data) implements CustomPacketPayload {
    public static final Type<BodyStateSyncPayload> TYPE = new Type<>(RealisticDismemberment.id("body_state"));
    public static final StreamCodec<ByteBuf, BodyStateSyncPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, BodyStateSyncPayload::entityId,
            ByteBufCodecs.byteArray(64), BodyStateSyncPayload::data,
            BodyStateSyncPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
