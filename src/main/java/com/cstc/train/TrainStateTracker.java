package com.cstc.train;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Keeps the previous tick speed so we can detect "train starts moving". */
public final class TrainStateTracker {

    private static final Map<UUID, Double> LAST_SPEED = new HashMap<>();
    private static final Map<UUID, Long> LAST_SOUND_TICK = new HashMap<>();

    private TrainStateTracker() {
    }

    public static double lastSpeed(UUID id) {
        return LAST_SPEED.getOrDefault(id, 0.0);
    }

    public static void updateSpeed(UUID id, double speed) {
        LAST_SPEED.put(id, speed);
    }

    public static boolean canPlaySound(UUID id, long now, long cooldown) {
        Long last = LAST_SOUND_TICK.get(id);
        if (last != null && now - last < cooldown)
            return false;
        LAST_SOUND_TICK.put(id, now);
        return true;
    }
}
