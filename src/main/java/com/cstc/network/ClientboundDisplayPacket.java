package com.cstc.network;

import com.cstc.CSTCMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.UUID;

/**
 * Opens one of the block-mounted screens. Carries a complete data snapshot so
 * the client never has to look up a Train object (which is server-authoritative
 * and not present in Create.RAILWAYS on the client).
 */
public record ClientboundDisplayPacket(
        int screenType, UUID trainId, String title,
        float speedKmh, String trainName, double throttle,
        float configuredMaxKmh, float limitKmh,
        int atpZone, float atpDistance, boolean atpInstalled,
        String stationName, float stationDistance, boolean stationAlert,
        int priority, boolean yielding, boolean passingAside)
        implements CustomPacketPayload {

    public static final int SPEED = 0;
    public static final int STATION = 1;

    public static final Type<ClientboundDisplayPacket> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(CSTCMod.MODID, "open_display"));

    public static final StreamCodec<RegistryFriendlyByteBuf, ClientboundDisplayPacket> CODEC =
            CustomPacketPayload.codec(
                    (packet, buf) -> {
                        buf.writeVarInt(packet.screenType());
                        buf.writeUUID(packet.trainId());
                        buf.writeUtf(packet.title() == null ? "" : packet.title());
                        buf.writeFloat(packet.speedKmh());
                        buf.writeUtf(packet.trainName() == null ? "" : packet.trainName());
                        buf.writeDouble(packet.throttle());
                        buf.writeFloat(packet.configuredMaxKmh());
                        buf.writeFloat(packet.limitKmh());
                        buf.writeVarInt(packet.atpZone());
                        buf.writeFloat(packet.atpDistance());
                        buf.writeBoolean(packet.atpInstalled());
                        buf.writeUtf(packet.stationName() == null ? "" : packet.stationName());
                        buf.writeFloat(packet.stationDistance());
                        buf.writeBoolean(packet.stationAlert());
                        buf.writeVarInt(packet.priority());
                        buf.writeBoolean(packet.yielding());
                        buf.writeBoolean(packet.passingAside());
                    },
                    buf -> new ClientboundDisplayPacket(
                            buf.readVarInt(), buf.readUUID(), buf.readUtf(),
                            buf.readFloat(), buf.readUtf(), buf.readDouble(),
                            buf.readFloat(), buf.readFloat(), buf.readVarInt(),
                            buf.readFloat(), buf.readBoolean(), buf.readUtf(),
                            buf.readFloat(), buf.readBoolean(), buf.readVarInt(),
                            buf.readBoolean(), buf.readBoolean()));

    /** Empty snapshot used when the block is not connected to a train. */
    public static ClientboundDisplayPacket empty(int screenType, UUID trainId, String title) {
        return new ClientboundDisplayPacket(screenType, trainId, title,
                0F, "", 0D, 100F, Float.MAX_VALUE, 0, 0F, false,
                "", -1F, false, com.cstc.train.TrainProfile.DEFAULT_PRIORITY, false, false);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(ClientboundDisplayPacket packet, IPayloadContext context) {
        com.cstc.client.DisplayClient.open(packet);
    }
}
