package com.cstc.train;

import com.cstc.config.CSTCConfig;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Right-hand passing siding logic.
 *
 * <p>When a faster, higher-priority ATP train catches up to a slower one, the
 * slow train is asked to take the RIGHTMOST branch at the next junction (a
 * passing loop / siding) so the fast train can run through on the main line.
 * No reversing is ever used: the slow train keeps moving forward and simply
 * steers right at the fork, then rejoins when the request expires.
 *
 * <p>The request is refreshed by the fast train on every tick while it still
 * sees the slow train ahead. It expires shortly afterwards, so once the fast
 * train has passed (or stopped / changed route) the slow train resumes normal
 * navigation.
 *
 * <p>Server-authoritative; the client only mirrors a boolean for the HUD.
 * Timestamps use wall-clock milliseconds so the navigation mixin can query the
 * state without needing a Level reference.
 */
public final class PassingController {

    /** How long a "pull into the siding" request stays valid without refresh. */
    private static final long REQUEST_TTL_MS = 1500L;

    /** slow train -> (fast train that asked it aside, last refresh millis). */
    private static final Map<UUID, AsideRequest> ASIDE_REQUESTS = new HashMap<>();

    private record AsideRequest(UUID fasterTrain, long timestamp) {
    }

    private PassingController() {
    }

    /** Called by the higher-priority train when it sees a lower-priority train ahead. */
    public static void requestAside(UUID slowTrain, UUID fastTrain) {
        if (!CSTCConfig.passingSidingEnabled || slowTrain == null || fastTrain == null)
            return;
        ASIDE_REQUESTS.put(slowTrain, new AsideRequest(fastTrain, System.currentTimeMillis()));
    }

    /** True when this train should steer right at the next junction. */
    public static boolean shouldPullAside(UUID trainId) {
        if (!CSTCConfig.passingSidingEnabled || trainId == null)
            return false;
        AsideRequest request = ASIDE_REQUESTS.get(trainId);
        return request != null && System.currentTimeMillis() - request.timestamp() <= REQUEST_TTL_MS;
    }

    /** True when this train is the fast one currently being given way to. */
    public static boolean hasTrainPullingAside(UUID fastTrainId) {
        if (!CSTCConfig.passingSidingEnabled || fastTrainId == null)
            return false;
        long now = System.currentTimeMillis();
        for (AsideRequest request : ASIDE_REQUESTS.values()) {
            if (fastTrainId.equals(request.fasterTrain()) && now - request.timestamp() <= REQUEST_TTL_MS)
                return true;
        }
        return false;
    }

    /** Periodic cleanup of stale requests; called from the ATP tick. */
    public static void prune() {
        long now = System.currentTimeMillis();
        ASIDE_REQUESTS.entrySet().removeIf(e -> now - e.getValue().timestamp() > REQUEST_TTL_MS * 2);
    }

    public static void clear() {
        ASIDE_REQUESTS.clear();
    }
}
