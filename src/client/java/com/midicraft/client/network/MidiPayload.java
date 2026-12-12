package com.midicraft.client.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Raw byte array payload for the midicraft:main plugin channel.
 * In 1.21.11, ResourceLocation was renamed to Identifier.
 */
public record MidiPayload(byte[] data) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<MidiPayload> TYPE =
        new CustomPacketPayload.Type<>(
            Identifier.fromNamespaceAndPath("midicraft", "main")
        );

    public static final StreamCodec<FriendlyByteBuf, MidiPayload> CODEC = StreamCodec.of(
        (buf, p) -> buf.writeBytes(p.data()),
        buf -> {
            byte[] bytes = new byte[buf.readableBytes()];
            buf.readBytes(bytes);
            return new MidiPayload(bytes);
        }
    );

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() { return TYPE; }
}
