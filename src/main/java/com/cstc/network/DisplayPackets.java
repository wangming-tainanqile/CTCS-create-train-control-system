package com.cstc.network;

import com.cstc.config.CSTCConfig;
import com.cstc.train.AtpController;
import com.cstc.train.AtpStatus;
import com.cstc.train.PassingController;
import com.cstc.train.TrainModules;
import com.cstc.train.TrainProfile;
import com.cstc.train.TrainProfileStore;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.station.GlobalStation;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;

/** Builds complete display snapshots from live train state on the server. */
public final class DisplayPackets {

    private DisplayPackets() {
    }

    public static ClientboundDisplayPacket speed(Train train, Level level) {
        return snapshot(ClientboundDisplayPacket.SPEED, train, level,
                Component.translatable("gui.cstc.train_display").getString());
    }

    public static ClientboundDisplayPacket station(Train train, Level level) {
        return snapshot(ClientboundDisplayPacket.STATION, train, level,
                Component.translatable("gui.cstc.station_display").getString());
    }

    /** Writes a live snapshot straight into a block entity. Returns true when it changed. */
    public static boolean fill(com.cstc.block.DisplayBlockEntity be, Train train, Level level) {
        if (train == null || train.id == null)
            return false;
        be.junctionDistance = com.cstc.train.TrackPathInfo.distanceToNextJunction(train);
        return be.apply(snapshot(be.getScreenType(), train, level, ""));
    }

    private static ClientboundDisplayPacket snapshot(int type, Train train, Level level, String title) {
        float speedKmh = (float) (Math.abs(train.speed) * 72.0);
        String name = train.name != null ? train.name.getString() : "—";

        TrainProfile profile = TrainProfileStore.get(train.id);
        float configuredMax = profile != null && profile.maxSpeedKmh > 0
                ? profile.maxSpeedKmh : (float) (train.maxSpeed() * 72.0);

        AtpStatus atp = AtpController.latest(train.id);
        float limit = atp.limitKmh < Float.MAX_VALUE ? atp.limitKmh : configuredMax;

        GlobalStation destination = train.navigation == null ? null : train.navigation.destination;
        String stationName;
        float stationDistance;
        if (destination != null) {
            stationName = destination.name;
            stationDistance = (float) Math.max(0, train.navigation.distanceToDestination);
        } else {
            GlobalStation current = train.getCurrentStation();
            stationName = current != null ? current.name : "—";
            stationDistance = -1F;
        }
        boolean alert = stationDistance >= 0 && stationDistance <= CSTCConfig.stationWarningDistance;
        boolean atpInstalled = TrainModules.hasAtp(train, level);

        return new ClientboundDisplayPacket(type, train.id, title,
                speedKmh, name, train.throttle, configuredMax, limit,
                atp.zone.ordinal(), (float) atp.distance, atpInstalled,
                stationName, stationDistance, alert,
                profile == null ? TrainProfile.DEFAULT_PRIORITY : profile.priority,
                AtpController.isYielding(train.id, level.getGameTime()),
                PassingController.shouldPullAside(train.id));
    }
}
