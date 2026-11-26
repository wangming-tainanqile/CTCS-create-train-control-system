package com.cstc.train;

import com.cstc.network.ClientboundTrainExtrasPacket;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Client mirror of {@link ClientboundTrainExtrasPacket}. */
public final class TrainExtrasState {

    public record Entry(boolean atpInstalled, int runSound, String customSoundId,
                        String stationName, float stationDistance, boolean stationAlert) {
    }

    private static final Map<UUID, Entry> STATES = new HashMap<>();

    private TrainExtrasState() {
    }

    public static void update(UUID id, ClientboundTrainExtrasPacket packet) {
        STATES.put(id, new Entry(packet.atpInstalled(), packet.runSound(), packet.customSoundId(),
                packet.stationName(), packet.stationDistance(), packet.stationAlert()));
    }

    public static Entry get(UUID id) {
        return STATES.getOrDefault(id, new Entry(false, 0, "", "", -1, false));
    }

    public static void clear() {
        STATES.clear();
    }
}
