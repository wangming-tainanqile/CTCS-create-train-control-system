package com.cstc.network;

import com.cstc.CSTCMod;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

@EventBusSubscriber(modid = CSTCMod.MODID, bus = EventBusSubscriber.Bus.MOD)
public final class ModPackets {

    private ModPackets() {
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar(CSTCMod.MODID).versioned("1");
        registrar.playToServer(ServerboundProfilePacket.TYPE, ServerboundProfilePacket.CODEC,
                ServerboundProfilePacket::handle);
        registrar.playToServer(ServerboundDisplayRefreshPacket.TYPE, ServerboundDisplayRefreshPacket.CODEC,
                ServerboundDisplayRefreshPacket::handle);
        registrar.playToClient(ClientboundAtpPacket.TYPE, ClientboundAtpPacket.CODEC,
                ClientboundAtpPacket::handle);
        registrar.playToClient(ClientboundOpenTrainComputerPacket.TYPE,
                ClientboundOpenTrainComputerPacket.CODEC,
                ClientboundOpenTrainComputerPacket::handle);
        registrar.playToClient(ClientboundDisplayPacket.TYPE, ClientboundDisplayPacket.CODEC,
                ClientboundDisplayPacket::handle);
        registrar.playToClient(ClientboundTrainExtrasPacket.TYPE, ClientboundTrainExtrasPacket.CODEC,
                ClientboundTrainExtrasPacket::handle);
        registrar.playToClient(ClientboundFixPacket.TYPE, ClientboundFixPacket.CODEC,
                ClientboundFixPacket::handle);
    }
}
