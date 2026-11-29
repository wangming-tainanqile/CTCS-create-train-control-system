package com.cstc.network;

import com.cstc.CSTCMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.UUID;

/** Synchronises sound mode, ATP module state, next-station info and JCT distance to the client. */
public record ClientboundTrainExtrasPacket(UUID trainId, boolean atpInstalled,
                                           int runSound, int startSound, String customSoundId,
                                           String stationName, float stationDistance, boolean stationAlert,
                                           float junctionDistance, int priority, boolean yielding,
                                           boolean passingAside)
        implements CustomPacketPayload {

    public static final Type<ClientboundTrainExtrasPacket> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(CSTCMod.MODID, "train_extras"));

    public static final StreamCodec<RegistryFriendlyByteBuf, ClientboundTrainExtrasPacket> CODEC =
            CustomPacketPayload.codec(
                    (packet, buf) -> {
                        buf.writeUUID(packet.trainId());
                        buf.writeBoolean(packet.atpInstalled());
                        buf.writeVarInt(packet.runSound());
                        buf.writeVarInt(packet.startSound());
                        buf.writeUtf(packet.customSoundId() == null ? "" : packet.customSoundId());
                        buf.writeUtf(packet.stationName() == null ? "" : packet.stationName());
                        buf.writeFloat(packet.stationDistance());
                        buf.writeBoolean(packet.stationAlert());
                        buf.writeFloat(packet.junctionDistance());
                        buf.writeVarInt(packet.priority());
                        buf.writeBoolean(packet.yielding());
                        buf.writeBoolean(packet.passingAside());
                    },
                    buf -> new ClientboundTrainExtrasPacket(
                            buf.readUUID(), buf.readBoolean(), buf.readVarInt(), buf.readVarInt(), buf.readUtf(),
                            buf.readUtf(), buf.readFloat(), buf.readBoolean(), buf.readFloat(),
                            buf.readVarInt(), buf.readBoolean(), buf.readBoolean()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(ClientboundTrainExtrasPacket packet, IPayloadContext context) {
        com.cstc.train.TrainExtrasState.update(packet.trainId(), packet);
    }
}
