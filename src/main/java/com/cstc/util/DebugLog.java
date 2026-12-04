package com.cstc.util;

import com.cstc.CSTCMod;
import com.cstc.config.CSTCConfig;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Bounded debug logging.
 *
 * <p>{@code debugLogging=true} is a diagnostic mode, not a permanent state.
 * Left on, a busy railway writes tens of thousands of lines into latest.log,
 * burns CPU on string building and eats disk I/O. This helper gives every
 * debug line a session budget: once the budget is spent the flag is switched
 * off, persisted, and a single warning explains why.
 *
 * <p>All per-train debug logs should go through {@link #allow(UUID, long, long)}
 * so they get both the existing per-train interval throttle and the budget.
 */
public final class DebugLog {

    /** Lines allowed per game session before debugLogging is force-disabled. */
    private static final int SESSION_BUDGET = 2000;

    private static final Map<UUID, Long> LAST_LINE = new HashMap<>();
    private static int emitted;

    private DebugLog() {
    }

    /** Cheap gate: call before building any diagnostic string. */
    public static boolean enabled() {
        return CSTCConfig.debugLogging
                && CSTCMod.LOGGER.isInfoEnabled()
                && emitted < SESSION_BUDGET;
    }

    /** Count one emitted debug line and enforce the session budget. */
    public static void mark() {
        emitted++;
        if (emitted >= SESSION_BUDGET && CSTCConfig.debugLogging) {
            // Persist the off state so the next launch starts clean. setDebugLogging
            // writes the config immediately; no "save on stop" clobbering.
            CSTCConfig.setDebugLogging(false);
            CSTCMod.LOGGER.warn("[CTCS] Debug log budget ({}) reached; debugLogging disabled and saved as false.",
                    SESSION_BUDGET);
        }
    }

    /**
     * Whether a per-train diagnostic line may be emitted right now.
     *
     * @param trainId  train identity, or {@code null} for unscoped lines
     * @param now      current game time
     * @param interval minimum ticks between two lines for the same train
     */
    public static boolean allow(UUID trainId, long now, long interval) {
        if (!enabled())
            return false;
        if (trainId == null) {
            mark();
            return true;
        }
        Long last = LAST_LINE.get(trainId);
        if (last != null && now - last < interval)
            return false;
        LAST_LINE.put(trainId, now);
        mark();
        return true;
    }

    /** Called when a new server/world starts so the budget is per session. */
    public static void reset() {
        emitted = 0;
        LAST_LINE.clear();
    }
}
