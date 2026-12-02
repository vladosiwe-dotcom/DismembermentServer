package net.realisticdismemberment.combat.guard;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.realisticdismemberment.RealisticDismemberment;

/** Server to client: a blow met a guard — {@code kind} 0 blocked, 1 parried, 2 guard broken — at a point (sparks, sound). */
public record GuardEffectPayload(int entityId, int kind, float x, float y, float z) implements CustomPacketPayload {
    public static final int BLOCK = 0;
    public static final int PARRY = 1;
    public static final int BREAK = 2;

    public static final Type<GuardEffectPayload> TYPE = new Type<>(RealisticDismemberment.id("guard_effect"));
    public static final StreamCodec<ByteBuf, GuardEffectPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, GuardEffectPayload::entityId,
            ByteBufCodecs.VAR_INT, GuardEffectPayload::kind,
            ByteBufCodecs.FLOAT, GuardEffectPayload::x,
            ByteBufCodecs.FLOAT, GuardEffectPayload::y,
            ByteBufCodecs.FLOAT, GuardEffectPayload::z,
            GuardEffectPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
