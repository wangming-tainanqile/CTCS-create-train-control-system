package com.cstc.network;

import com.cstc.CSTCMod;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Train;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.UUID;

/** Client asks the server for a fresh display snapshot while a screen is open. */
public record ServerboundDisplayRefreshPacket(UUID trainId, int screenType)
        implements CustomPacketPayload {

    public static final Type<ServerboundDisplayRefreshPacket> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(CSTCMod.MODID, "refresh_display"));

    public static final StreamCodec<RegistryFriendlyByteBuf, ServerboundDisplayRefreshPacket> CODEC =
            CustomPacketPayload.codec(
                    (packet, buf) -> {
                        buf.writeUUID(packet.trainId());
                        buf.writeVarInt(packet.screenType());
                    },
                    buf -> new ServerboundDisplayRefreshPacket(buf.readUUID(), buf.readVarInt()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(ServerboundDisplayRefreshPacket packet, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player))
            return;
        Train train = Create.RAILWAYS == null || Create.RAILWAYS.trains == null
                ? null : Create.RAILWAYS.trains.get(packet.trainId());
        if (train == null)
            return;
        PacketDistributor.sendToPlayer(player,
                packet.screenType() == ClientboundDisplayPacket.STATION
                        ? DisplayPackets.station(train, player.level())
                        : DisplayPackets.speed(train, player.level()));
    }
}
