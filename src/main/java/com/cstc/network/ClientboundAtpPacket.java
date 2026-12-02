package com.cstc.network;

import com.cstc.CSTCMod;
import com.cstc.train.AtpStatus;
import com.cstc.train.AtpHudState;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.UUID;

/** ATP state + live speed for the client-side dashboard and display blocks. */
public record ClientboundAtpPacket(UUID trainId, float limitKmh, float maxSpeedKmh,
                                   float distance, int zone, float speedKmh)
        implements CustomPacketPayload {

    public static final Type<ClientboundAtpPacket> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(CSTCMod.MODID, "atp_status"));

    public static final StreamCodec<RegistryFriendlyByteBuf, ClientboundAtpPacket> CODEC =
            StreamCodec.composite(
                    UUIDUtil.STREAM_CODEC, ClientboundAtpPacket::trainId,
                    ByteBufCodecs.FLOAT, ClientboundAtpPacket::limitKmh,
                    ByteBufCodecs.FLOAT, ClientboundAtpPacket::maxSpeedKmh,
                    ByteBufCodecs.FLOAT, ClientboundAtpPacket::distance,
                    ByteBufCodecs.VAR_INT, ClientboundAtpPacket::zone,
                    ByteBufCodecs.FLOAT, ClientboundAtpPacket::speedKmh,
                    ClientboundAtpPacket::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(ClientboundAtpPacket packet, IPayloadContext context) {
        AtpStatus.Zone[] zones = AtpStatus.Zone.values();
        // The codec supports at most six fields. Crash state rides in the high
        // bit of `zone`: ordinal + zones.length means derailed.
        boolean derailed = packet.zone >= zones.length;
        int index = Math.max(0, Math.min(zones.length - 1, packet.zone - (derailed ? zones.length : 0)));
        AtpHudState.update(packet.trainId,
                new AtpStatus(zones[index], packet.distance, packet.limitKmh, packet.maxSpeedKmh,
                        packet.speedKmh, derailed));
    }
}
