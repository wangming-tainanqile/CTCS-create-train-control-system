package com.cstc.train;

import com.cstc.CSTCMod;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.neoforged.fml.loading.FMLPaths;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Persisted "ATP module -> train" links plus the short-lived selection a player
 * carries while wiring a screen with the train linker item.
 */
public final class AtpLinkStore {

    /** key = "dimension|blockpos" */
    private static final Map<String, UUID> LINKS = new HashMap<>();
    private static final Path FILE = FMLPaths.CONFIGDIR.get().resolve("cstc_atp_links.json");

    private static final Map<UUID, BlockPos> ATP_SELECTION = new HashMap<>();
    private static final Map<UUID, UUID> TRAIN_SELECTION = new HashMap<>();

    private AtpLinkStore() {
    }

    private static String key(Level level, BlockPos pos) {
        return level.dimension().location() + "|" + pos.getX() + "," + pos.getY() + "," + pos.getZ();
    }

    public static synchronized void link(Level level, BlockPos pos, UUID trainId) {
        if (level == null || pos == null || trainId == null)
            return;
        LINKS.put(key(level, pos), trainId);
        save();
    }

    public static synchronized void unlink(Level level, BlockPos pos) {
        if (level == null || pos == null)
            return;
        if (LINKS.remove(key(level, pos)) != null)
            save();
    }

    public static synchronized UUID trainFor(Level level, BlockPos pos) {
        if (level == null || pos == null)
            return null;
        return LINKS.get(key(level, pos));
    }

    public static synchronized int count() {
        return LINKS.size();
    }

    // ------------------------------------------------------------- player selection

    public static void selectAtp(Player player, BlockPos pos) {
        ATP_SELECTION.put(player.getUUID(), pos);
    }

    public static BlockPos selectedAtp(Player player) {
        return ATP_SELECTION.get(player.getUUID());
    }

    public static void selectTrain(Player player, UUID trainId) {
        if (trainId == null)
            TRAIN_SELECTION.remove(player.getUUID());
        else
            TRAIN_SELECTION.put(player.getUUID(), trainId);
    }

    public static UUID selectedTrain(Player player) {
        return TRAIN_SELECTION.get(player.getUUID());
    }

    public static void clearSelection(Player player) {
        ATP_SELECTION.remove(player.getUUID());
        TRAIN_SELECTION.remove(player.getUUID());
    }

    // ------------------------------------------------------------------ persistence

    public static synchronized void load() {
        LINKS.clear();
        if (!Files.exists(FILE))
            return;
        try {
            JsonObject root = JsonParser.parseString(Files.readString(FILE, StandardCharsets.UTF_8))
                    .getAsJsonObject();
            JsonObject entries = root.getAsJsonObject("links");
            if (entries == null)
                return;
            for (Map.Entry<String, JsonElement> entry : entries.entrySet()) {
                try {
                    LINKS.put(entry.getKey(), UUID.fromString(entry.getValue().getAsString()));
                } catch (IllegalArgumentException ignored) {
                }
            }
            CSTCMod.LOGGER.info("[CTCS] Loaded {} ATP links", LINKS.size());
        } catch (Exception e) {
            CSTCMod.LOGGER.error("[CTCS] Failed to load ATP links", e);
        }
    }

    public static synchronized void save() {
        try {
            JsonObject root = new JsonObject();
            JsonObject entries = new JsonObject();
            LINKS.forEach((k, v) -> entries.addProperty(k, v.toString()));
            root.add("links", entries);
            Files.createDirectories(FILE.getParent());
            Files.writeString(FILE, root.toString(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            CSTCMod.LOGGER.error("[CTCS] Failed to save ATP links", e);
        }
    }
}
