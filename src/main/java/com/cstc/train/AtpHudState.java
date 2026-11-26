package com.cstc.train;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Client-side mirror of ATP statuses, used by the dashboard overlay. */
public final class AtpHudState {

    private static final Map<UUID, AtpStatus> STATUSES = new HashMap<>();

    private AtpHudState() {
    }

    public static void update(UUID trainId, AtpStatus status) {
        STATUSES.put(trainId, status);
    }

    public static AtpStatus get(UUID trainId) {
        return STATUSES.getOrDefault(trainId, AtpStatus.CLEAR);
    }

    public static void clear() {
        STATUSES.clear();
    }
}
