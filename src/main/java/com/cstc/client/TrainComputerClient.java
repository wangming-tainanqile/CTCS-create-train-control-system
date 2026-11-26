package com.cstc.client;

import com.cstc.block.TrainComputerScreen;
import com.cstc.network.ClientboundOpenTrainComputerPacket;
import net.minecraft.client.Minecraft;

/** Client-only entry point so packet classes stay loadable on a dedicated server. */
public final class TrainComputerClient {

    private TrainComputerClient() {
    }

    public static void open(ClientboundOpenTrainComputerPacket packet) {
        Minecraft.getInstance().setScreen(new TrainComputerScreen(packet));
    }
}
