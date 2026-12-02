package net.realisticdismemberment.combat.guard;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.realisticdismemberment.RealisticDismemberment;

/** Client to server: the player raised ({@code true}) or lowered its guard. The server times the parry window itself. */
public record GuardInputPayload(boolean blocking) implements CustomPacketPayload {
    public static final Type<GuardInputPayload> TYPE = new Type<>(RealisticDismemberment.id("guard_input"));
    public static final StreamCodec<ByteBuf, GuardInputPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.BOOL, GuardInputPayload::blocking, GuardInputPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
