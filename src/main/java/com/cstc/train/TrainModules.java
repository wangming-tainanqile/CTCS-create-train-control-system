package com.cstc.train;

import com.cstc.CSTCMod;
import com.cstc.mixin.CarriageAccessor;
import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.Train;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.Level;

/**
 * Scans a train's assembled contraption blocks for functional modules.
 *
 * <p>The reliable source is {@code Carriage.serialisedEntity}: Create persists
 * the assembled contraption there (Contraption/Blocks/Palette in
 * create_tracks.dat) and it survives chunk unloads. The old approach scanned
 * the live entity through a weak reference, which is null whenever the
 * carriage sits outside loaded chunks -- so every distant train reported
 * "no ATP module" even when one was physically assembled into it.
 */
public final class TrainModules {

    private static final String ATP_MODULE_ID = CSTCMod.MODID + ":atp_module";

    private TrainModules() {
    }

    /** Whether the train carries an ATP module. Persistent, chunk-unload safe. */
    public static boolean hasAtp(Train train, Level level) {
        return hasAtp(train);
    }

    /**
     * Cache-only variant for hot paths (the conductor check runs every tick for
     * every train). Reading the cache avoids re-walking the contraption palette,
     * which {@link #hasAtp(Train)} does on every call.
     */
    public static boolean cachedHasAtp(Train train) {
        if (train == null || train.id == null)
            return false;
        TrainProfile profile = TrainProfileStore.get(train.id);
        return profile != null && profile.atpInstalled;
    }

    /**
     * Level-free variant for callers with no world context (e.g. signal mixins
     * that run before the ATP tick refreshes the profile cache). Scans the
     * persistent NBT directly and also keeps the cache in sync.
     */
    public static boolean hasAtp(Train train) {
        if (train == null || train.id == null)
            return false;

        boolean scanned = false;
        if (train.carriages != null) {
            for (Carriage carriage : train.carriages) {
                if (carriage == null)
                    continue;
                CompoundTag entityTag;
                try {
                    entityTag = ((CarriageAccessor) carriage).cstc$getSerialisedEntity();
                } catch (Throwable t) {
                    entityTag = null;
                }
                if (entityTag == null || entityTag.isEmpty())
                    continue;
                scanned = true;
                if (paletteHasModule(entityTag)) {
                    // Keep the persistent cache in sync with what we just read.
                    // SignalEdgeGroupMixin (vanilla red-light bypass) reads
                    // profile.atpInstalled, so failing to set it here meant the
                    // bypass never engaged and ATP trains stayed parked at red.
                    setCached(train, true);
                    return true;
                }
            }
        }

        if (scanned) {
            setCached(train, false);
            return false;
        }

        // No persistent data available (rare) -> last known state.
        TrainProfile profile = TrainProfileStore.get(train.id);
        return profile != null && profile.atpInstalled;
    }

    /**
     * Reads the paletted block list Create stores in serialisedEntity.
     * Each Palette entry is a block state tag whose "Name" is the block id.
     */
    private static boolean paletteHasModule(CompoundTag entityTag) {
        CompoundTag contraption = entityTag.getCompound("Contraption");
        CompoundTag blocks = contraption.getCompound("Blocks");
        ListTag palette = blocks.getList("Palette", Tag.TAG_COMPOUND);
        for (int i = 0; i < palette.size(); i++) {
            CompoundTag entry = palette.getCompound(i);
            if (ATP_MODULE_ID.equals(entry.getString("Name")))
                return true;
        }
        return false;
    }

    private static void setCached(Train train, boolean installed) {
        TrainProfile profile = TrainProfileStore.getOrCreate(train.id);
        if (profile.atpInstalled != installed) {
            profile.atpInstalled = installed;
            TrainProfileStore.set(train.id, profile);
        }
    }
}
