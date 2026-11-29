package com.cstc.client;

import com.cstc.CSTCMod;
import com.cstc.block.DisplayBlockEntity;
import com.cstc.train.AtpStatus;
import com.cstc.train.AtpHudState;
import com.cstc.train.TrainExtrasState;
import com.simibubi.create.content.contraptions.Contraption;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

import java.util.Map;

/** Client-side registration and per-tick data feeding for display block entities. */
@EventBusSubscriber(value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD, modid = CSTCMod.MODID)
public final class DisplayBlockClient {

    private DisplayBlockClient() {
    }

    @SubscribeEvent
    public static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(CSTCMod.DISPLAY_BE.get(), DisplayBlockRenderer::new);
    }

    /** Feeds live train data into every display BE (world-placed or assembled on a train). */
    @EventBusSubscriber(value = Dist.CLIENT, bus = EventBusSubscriber.Bus.GAME, modid = CSTCMod.MODID)
    public static final class Ticker {

        private static int counter = 0;

        private Ticker() {
        }

        @SubscribeEvent
        public static void onClientTick(ClientTickEvent.Post event) {
            if (++counter % 5 != 0)
                return;
            Minecraft mc = Minecraft.getInstance();
            if (!(mc.level instanceof net.minecraft.client.multiplayer.ClientLevel level))
                return;

            // Displays assembled onto trains: walk every carriage contraption.
            for (Entity entity : level.entitiesForRendering()) {
                if (!(entity instanceof CarriageContraptionEntity carriageEntity))
                    continue;
                var carriage = carriageEntity.getCarriage();
                if (carriage == null || carriage.train == null)
                    continue;
                Contraption contraption = carriageEntity.getContraption();
                if (contraption == null)
                    continue;
                for (Map.Entry<net.minecraft.core.BlockPos, StructureTemplate.StructureBlockInfo> entry
                        : contraption.getBlocks().entrySet()) {
                    if (!(entry.getValue().state().getBlock() instanceof com.cstc.block.TrainDisplayBlock)
                            && !(entry.getValue().state().getBlock() instanceof com.cstc.block.StationDisplayBlock))
                        continue;
                    BlockEntity be = contraption.getBlockEntityClientSide(entry.getKey());
                    if (be instanceof DisplayBlockEntity display)
                        fill(display, carriage.train);
                }
            }
        }

        private static void fill(DisplayBlockEntity be, com.simibubi.create.content.trains.entity.Train train) {
            be.hasData = true;
            be.trainName = train.name != null ? train.name.getString() : "Train";
            AtpStatus status = AtpHudState.get(train.id);
            // The client Train mirror reports speed 0; use the server-sampled value
            // from the ATP packet so on-train displays read the real speed.
            be.speedKmh = status.speedKmh >= 0F
                    ? status.speedKmh : (float) (Math.abs(train.speed) * 72.0);
            be.throttle = train.throttle;
            be.configuredMax = status.maxSpeedKmh < Float.MAX_VALUE && status.maxSpeedKmh > 0
                    ? status.maxSpeedKmh : 0F;
            be.limitKmh = status.limitKmh;
            be.atpZone = status.zone.ordinal();
            be.atpDistance = (float) status.distance;
            TrainExtrasState.Entry extras = TrainExtrasState.get(train.id);
            be.atpInstalled = extras.atpInstalled();
            be.stationName = extras.stationName() == null ? "" : extras.stationName();
            be.stationDistance = extras.stationDistance();
            be.stationAlert = extras.stationAlert();
            // Track graph is server-authoritative; the client's Train mirror has no
            // graph, so the value is computed on the server and sent with extras.
            be.junctionDistance = extras.junctionDistance();
            be.priority = extras.priority();
            be.yielding = extras.yielding();
            be.passingAside = extras.passingAside();
        }
    }
}
