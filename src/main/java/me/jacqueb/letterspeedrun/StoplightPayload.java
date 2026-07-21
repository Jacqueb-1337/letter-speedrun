package me.jacqueb.letterspeedrun;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record StoplightPayload(String state) implements CustomPacketPayload {
    public static final Type<StoplightPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(LetterSpeedrunMod.MOD_ID, "stoplight"));
    public static final StreamCodec<RegistryFriendlyByteBuf, StoplightPayload> CODEC = StreamCodec.composite(ByteBufCodecs.STRING_UTF8, StoplightPayload::state, StoplightPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
