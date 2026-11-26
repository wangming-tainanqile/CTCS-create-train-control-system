package com.cstc.client;

import com.cstc.block.StationDisplayScreen;
import com.cstc.block.TrainDisplayScreen;
import com.cstc.network.ClientboundDisplayPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

/** Client-only entry point for the new block screens. */
public final class DisplayClient {

    private DisplayClient() {
    }

    public static void open(ClientboundDisplayPacket packet) {
        Screen current = Minecraft.getInstance().screen;
        if (packet.screenType() == ClientboundDisplayPacket.STATION) {
            if (current instanceof StationDisplayScreen stationScreen) {
                stationScreen.updateFrom(packet); // live refresh
            } else {
                Minecraft.getInstance().setScreen(new StationDisplayScreen(packet));
            }
        } else {
            if (current instanceof TrainDisplayScreen trainScreen) {
                trainScreen.updateFrom(packet); // live refresh
            } else {
                Minecraft.getInstance().setScreen(new TrainDisplayScreen(packet));
            }
        }
    }
}
