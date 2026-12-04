package com.cstc.config;

import com.cstc.CSTCMod;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.neoforged.fml.loading.FMLPaths;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Runtime configuration for the speedometer, train computer and ATP.
 */
public final class CSTCConfig {

    public static boolean hudEnabled = false;
    public static boolean atpEnabled = true;
    public static double maxScanDistance = 160.0;
    public static double slowdownDistance = 70.0;
    public static double emergencyDistance = 32.0;
    public static double finalStopDistance = 5.0;
    public static double safetyFactor = 0.85;
    public static double stationWarningDistance = 30.0;
    /**
     * Ticks ATP may hold a train against a stationary obstacle before treating
     * the block as a misread / deadlock and handing the throttle back.
     * 40 ticks = 2 s.
     */
    public static int atpHoldReleaseTicks = 40;
    /**
     * Hard ceiling on how long ATP may suppress a train's throttle. After this
     * many ticks the throttle is handed back unconditionally and ATP stands
     * down briefly, so a misread block on a shared graph can never park a train
     * forever. 0 disables the safety net.
     */
    public static int atpMaxHoldTicks = 200;
    /** When true, a slower train asked to give way steers RIGHT into the next siding. */
    public static boolean passingSidingEnabled = true;
    /**
     * Let trains carrying an ATP module ignore Create's vanilla signal red light.
     * Create treats a whole connected rail graph as one block, so a single graph
     * with multiple trains turns every entry signal red even when nothing is
     * physically ahead. ATP trains use our own per-train spacing instead.
     */
    public static boolean atpIgnoreVanillaSignals = true;
    /**
     * Brake for a track end detected by scanAhead. Off by default: Create's own
     * navigation already stops at real termini, while our scout can misread a
     * junction/one-way edge as a dead end and park the train mid-line at a fixed
     * coordinate. ATP's job here is train-to-train spacing, not end-of-line.
     */
    public static boolean atpBrakeForLineEnd = false;
    /**
     * Treat an ATP-equipped train as having a conductor.
     *
     * <p>Create 6 will not dispatch a scheduled train without one, and it does
     * not count players sitting in the cab. Without this an automated train just
     * sits at PRE_TRANSIT forever with no destination and no error. Since the ATP
     * module is what makes a train automated, this is the same gate.
     */
    public static boolean atpActsAsConductor = true;

    /**
     * Let a bogey path over every track material in the pack.
     *
     * <p>Create only lets a bogey path over its own track type, so a train built
     * from Create's standard bogey cannot route onto decorative extra-type
     * tracks (Railways' tieless / phantom, which use a UNIVERSAL type). Because
     * those materials are commonly used for station throats, the train can end
     * up sealed inside a few hundred blocks of standard track with a schedule
     * that never dispatches and no error anywhere. Turning this off restores
     * vanilla Create behaviour.
     */
    public static boolean allowAllTrackTypes = true;

    /**
     * Relax Create's ~29 degree path-finding turn limit.
     *
     * <p>Create only routes an automatic train through junctions whose tangents
     * differ by less than 29 degrees. Station throats and yard leads are often
     * sharper than that, and the rejection is silent: the train stays at
     * {@code PRE_TRANSIT} with no destination and no speed. Widening the limit
     * lets the schedule find a route; the train still follows the real track
     * geometry while driving.
     */
    public static boolean relaxPathTurns = true;

    /** Minimum tangent dot product (1 = straight, 0 = 90 degrees) a path may take. */
    public static double pathTurnThreshold = 0.5;
    public static boolean debugLogging = false;

    private static final Path FILE = FMLPaths.CONFIGDIR.get().resolve("cstc.json");
    /** Only save on shutdown when a value actually changed in memory. */
    private static boolean dirty;

    private CSTCConfig() {
    }

    public static void load() {
        if (!Files.exists(FILE)) {
            save();
            return;
        }
        try {
            JsonObject o = JsonParser.parseString(Files.readString(FILE, StandardCharsets.UTF_8)).getAsJsonObject();
            hudEnabled = getBool(o, "hudEnabled", hudEnabled);
            atpEnabled = getBool(o, "atpEnabled", atpEnabled);
            maxScanDistance = getDouble(o, "maxScanDistance", maxScanDistance);
            slowdownDistance = getDouble(o, "slowdownDistance", slowdownDistance);
            emergencyDistance = getDouble(o, "emergencyDistance", emergencyDistance);
            finalStopDistance = getDouble(o, "finalStopDistance", finalStopDistance);
            safetyFactor = getDouble(o, "safetyFactor", safetyFactor);
            stationWarningDistance = getDouble(o, "stationWarningDistance", stationWarningDistance);
            atpHoldReleaseTicks = (int) getDouble(o, "atpHoldReleaseTicks", atpHoldReleaseTicks);
            atpMaxHoldTicks = (int) getDouble(o, "atpMaxHoldTicks", atpMaxHoldTicks);
            passingSidingEnabled = getBool(o, "passingSidingEnabled", passingSidingEnabled);
            atpIgnoreVanillaSignals = getBool(o, "atpIgnoreVanillaSignals", atpIgnoreVanillaSignals);
            atpBrakeForLineEnd = getBool(o, "atpBrakeForLineEnd", atpBrakeForLineEnd);
            atpActsAsConductor = getBool(o, "atpActsAsConductor", atpActsAsConductor);
            allowAllTrackTypes = getBool(o, "allowAllTrackTypes", allowAllTrackTypes);
            relaxPathTurns = getBool(o, "relaxPathTurns", relaxPathTurns);
            pathTurnThreshold = getDouble(o, "pathTurnThreshold", pathTurnThreshold);
            debugLogging = getBool(o, "debugLogging", debugLogging);
            dirty = false;
        } catch (Exception e) {
            // Do not let a corrupt file be replaced by in-memory defaults on stop.
            dirty = false;
            CSTCMod.LOGGER.error("[CTCS] Failed to load config", e);
        }
    }

    public static void save() {
        try {
            JsonObject o = new JsonObject();
            o.addProperty("hudEnabled", hudEnabled);
            o.addProperty("atpEnabled", atpEnabled);
            o.addProperty("maxScanDistance", maxScanDistance);
            o.addProperty("slowdownDistance", slowdownDistance);
            o.addProperty("emergencyDistance", emergencyDistance);
            o.addProperty("finalStopDistance", finalStopDistance);
            o.addProperty("safetyFactor", safetyFactor);
            o.addProperty("stationWarningDistance", stationWarningDistance);
            o.addProperty("atpHoldReleaseTicks", atpHoldReleaseTicks);
            o.addProperty("atpMaxHoldTicks", atpMaxHoldTicks);
            o.addProperty("passingSidingEnabled", passingSidingEnabled);
            o.addProperty("atpIgnoreVanillaSignals", atpIgnoreVanillaSignals);
            o.addProperty("atpBrakeForLineEnd", atpBrakeForLineEnd);
            o.addProperty("atpActsAsConductor", atpActsAsConductor);
            o.addProperty("allowAllTrackTypes", allowAllTrackTypes);
            o.addProperty("relaxPathTurns", relaxPathTurns);
            o.addProperty("pathTurnThreshold", pathTurnThreshold);
            o.addProperty("debugLogging", debugLogging);
            Files.createDirectories(FILE.getParent());
            Files.writeString(FILE, o.toString(), StandardCharsets.UTF_8);
            dirty = false;
        } catch (Exception e) {
            CSTCMod.LOGGER.error("[CTCS] Failed to save config", e);
        }
    }

    /** Mark the in-memory config as changed so the next save is warranted. */
    public static void markDirty() {
        dirty = true;
    }

    /** Save only if something actually changed this session. */
    public static void saveIfDirty() {
        if (dirty)
            save();
    }

    /**
     * Runtime toggle used by {@code /ctcs debug}. Persists immediately so an
     * external edit to cstc.json is never clobbered by a stale in-memory copy.
     */
    public static void setDebugLogging(boolean value) {
        if (debugLogging == value)
            return;
        debugLogging = value;
        dirty = true;
        save();
    }

    private static boolean getBool(JsonObject o, String key, boolean fallback) {
        return o.has(key) ? o.get(key).getAsBoolean() : fallback;
    }

    private static double getDouble(JsonObject o, String key, double fallback) {
        return o.has(key) ? o.get(key).getAsDouble() : fallback;
    }
}
