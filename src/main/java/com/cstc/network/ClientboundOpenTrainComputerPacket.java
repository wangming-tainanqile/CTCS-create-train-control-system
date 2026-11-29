package com.cstc.network;

import com.cstc.CSTCMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.UUID;

/** Opens the standalone Train Computer screen with the selected train's current profile. */
public record ClientboundOpenTrainComputerPacket(UUID trainId, String trainName,
                                                 float acceleration, float maxSpeedKmh,
                                                 int startSound, int runSound, String customSoundId,
                                                 boolean atpInstalled, int priority)
        implements CustomPacketPayload {

    public static final Type<ClientboundOpenTrainComputerPacket> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(CSTCMod.MODID, "open_train_computer"));

    public static final StreamCodec<RegistryFriendlyByteBuf, ClientboundOpenTrainComputerPacket> CODEC =
            CustomPacketPayload.codec(
                    (packet, buf) -> {
                        buf.writeUUID(packet.trainId());
                        buf.writeUtf(packet.trainName());
                        buf.writeFloat(packet.acceleration());
                        buf.writeFloat(packet.maxSpeedKmh());
                        buf.writeVarInt(packet.startSound());
                        buf.writeVarInt(packet.runSound());
                        String custom = packet.customSoundId() == null ? "" : packet.customSoundId();
                        buf.writeUtf(custom);
                        buf.writeBoolean(packet.atpInstalled());
                        buf.writeVarInt(packet.priority());
                    },
                    buf -> new ClientboundOpenTrainComputerPacket(
                            buf.readUUID(), buf.readUtf(), buf.readFloat(), buf.readFloat(),
                            buf.readVarInt(), buf.readVarInt(), buf.readUtf(), buf.readBoolean(),
                            buf.readVarInt()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(ClientboundOpenTrainComputerPacket packet, IPayloadContext context) {
        com.cstc.client.TrainComputerClient.open(packet);
    }
}
