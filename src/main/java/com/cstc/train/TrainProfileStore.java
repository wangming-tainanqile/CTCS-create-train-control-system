package com.cstc.train;

import com.cstc.CSTCMod;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.neoforged.fml.loading.FMLPaths;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Simple global persistent store for per-train tuning profiles.
 * Stored in config/cstc_train_profiles.json so it works in single-player and LAN worlds.
 */
public final class TrainProfileStore {

    private static final Map<UUID, TrainProfile> PROFILES = new HashMap<>();
    private static final Path FILE = FMLPaths.CONFIGDIR.get().resolve("cstc_train_profiles.json");

    private TrainProfileStore() {
    }

    public static synchronized TrainProfile get(UUID trainId) {
        if (trainId == null)
            return null;
        return PROFILES.get(trainId);
    }

    public static synchronized TrainProfile getOrCreate(UUID trainId) {
        return PROFILES.computeIfAbsent(trainId, id -> new TrainProfile());
    }

    public static synchronized void set(UUID trainId, TrainProfile profile) {
        PROFILES.put(trainId, profile.copy());
        save();
    }

    public static synchronized void remove(UUID trainId) {
        PROFILES.remove(trainId);
        save();
    }

    public static synchronized Map<UUID, TrainProfile> all() {
        return new HashMap<>(PROFILES);
    }

    public static synchronized void load() {
        PROFILES.clear();
        if (!Files.exists(FILE))
            return;
        try {
            String json = Files.readString(FILE, StandardCharsets.UTF_8);
            JsonObject root = JsonParser.parseString(json).getAsJsonObject();
            JsonObject entries = root.getAsJsonObject("profiles");
            if (entries == null)
                return;
            for (Map.Entry<String, JsonElement> entry : entries.entrySet()) {
                UUID id;
                try {
                    id = UUID.fromString(entry.getKey());
                } catch (IllegalArgumentException e) {
                    continue;
                }
                JsonObject obj = entry.getValue().getAsJsonObject();
                TrainProfile profile = new TrainProfile(
                        obj.has("acceleration") ? obj.get("acceleration").getAsFloat() : 3.0F,
                        obj.has("maxSpeedKmh") ? obj.get("maxSpeedKmh").getAsFloat() : 100.0F,
                        TrainProfile.StartSound.fromId(
                                obj.has("startSound") ? obj.get("startSound").getAsInt() : 0),
                        TrainProfile.TrainSound.fromId(
                                obj.has("runSound") ? obj.get("runSound").getAsInt() : 0),
                        obj.has("customSoundId") ? obj.get("customSoundId").getAsString() : "",
                        obj.has("priority") ? obj.get("priority").getAsInt()
                                : TrainProfile.DEFAULT_PRIORITY);
                profile.atpInstalled = obj.has("atpInstalled") && obj.get("atpInstalled").getAsBoolean();
                PROFILES.put(id, profile);
            }
            CSTCMod.LOGGER.info("[CTCS] Loaded {} train profiles", PROFILES.size());
        } catch (Exception e) {
            CSTCMod.LOGGER.error("[CTCS] Failed to load train profiles", e);
        }
    }

    public static synchronized void save() {
        try {
            JsonObject root = new JsonObject();
            JsonObject entries = new JsonObject();
            for (Map.Entry<UUID, TrainProfile> entry : PROFILES.entrySet()) {
                TrainProfile p = entry.getValue();
                JsonObject obj = new JsonObject();
                obj.addProperty("acceleration", p.acceleration);
                obj.addProperty("maxSpeedKmh", p.maxSpeedKmh);
                obj.addProperty("startSound", p.startSound.ordinal());
                obj.addProperty("runSound", p.runSound.ordinal());
                obj.addProperty("customSoundId", p.customSoundId);
                obj.addProperty("priority", p.priority);
                obj.addProperty("atpInstalled", p.atpInstalled);
                entries.add(entry.getKey().toString(), obj);
            }
            root.add("profiles", entries);
            Files.createDirectories(FILE.getParent());
            Files.writeString(FILE, root.toString(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            CSTCMod.LOGGER.error("[CTCS] Failed to save train profiles", e);
        }
    }
}
