package net.realisticdismemberment.combat.network;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.realisticdismemberment.RealisticDismemberment;

/**
 * Server to the attacking client: outcome of attack {@code attackId}. {@code accepted} false with a reason when
 * the server refused it; otherwise the number of creatures and body parts the blade hit (sent after the active
 * phase), and a short description of the parts.
 */
public record AttackResultPayload(int attackId, boolean accepted, String detail, int creatures, int parts) implements CustomPacketPayload {
    public static final Type<AttackResultPayload> TYPE = new Type<>(RealisticDismemberment.id("attack_result"));
    public static final StreamCodec<ByteBuf, AttackResultPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, AttackResultPayload::attackId,
            ByteBufCodecs.BOOL, AttackResultPayload::accepted,
            ByteBufCodecs.stringUtf8(256), AttackResultPayload::detail,
            ByteBufCodecs.VAR_INT, AttackResultPayload::creatures,
            ByteBufCodecs.VAR_INT, AttackResultPayload::parts,
            AttackResultPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
