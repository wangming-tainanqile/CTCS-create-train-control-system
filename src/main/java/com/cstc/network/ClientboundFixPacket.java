package com.cstc.network;

import com.cstc.CSTCMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Sent by /ctcs fix to make the client reset its audio state and print a
 * one-shot diagnostics report into the player's chat instead of latest.log.
 */
public record ClientboundFixPacket() implements CustomPacketPayload {

    public static final Type<ClientboundFixPacket> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(CSTCMod.MODID, "fix"));

    public static final StreamCodec<RegistryFriendlyByteBuf, ClientboundFixPacket> CODEC =
            CustomPacketPayload.codec((packet, buf) -> {
            }, buf -> new ClientboundFixPacket());

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(ClientboundFixPacket packet, IPayloadContext context) {
        com.cstc.client.TrainAudioTicker.requestDiagnostics();
    }
}
