package net.realisticdismemberment.combat.guard;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.realisticdismemberment.RealisticDismemberment;

/** Client to server: the stance the player wants ({@link Stance} ordinal). The server decides and syncs it back. */
public record StancePayload(int stance) implements CustomPacketPayload {
    public static final Type<StancePayload> TYPE = new Type<>(RealisticDismemberment.id("stance"));
    public static final StreamCodec<ByteBuf, StancePayload> STREAM_CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, StancePayload::stance, StancePayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
