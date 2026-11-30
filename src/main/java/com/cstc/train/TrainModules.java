package com.cstc.train;

import com.cstc.block.AtpModuleBlock;
import com.simibubi.create.content.contraptions.Contraption;
import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import com.simibubi.create.content.trains.entity.Train;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;

/** Scans a train's assembled contraption blocks for functional modules. */
public final class TrainModules {

    private TrainModules() {
    }

    /**
     * Whether the train carries an ATP module.
     *
     * <p>Create keeps only a WEAK reference to each carriage entity and drops it
     * as soon as the carriage unloads outside the player's loaded chunks. A pure
     * live scan therefore reports "not installed" for every train the player is
     * not standing next to. A positive live hit is cached into the persistent
     * profile, and when no entity is available we fall back to that cached value.
     * The cache is refreshed whenever the player actually visits the train.
     */
    public static boolean hasAtp(Train train, Level level) {
        if (train == null || train.id == null)
            return false;

        boolean sawEntity = false;
        if (train.carriages != null && level != null) {
            for (Carriage carriage : train.carriages) {
                if (carriage == null)
                    continue;
                Carriage.DimensionalCarriageEntity dce =
                        carriage.getDimensionalIfPresent(level.dimension());
                if (dce == null || dce.entity == null)
                    continue;
                CarriageContraptionEntity entity = dce.entity.get();
                if (entity == null)
                    continue;
                sawEntity = true;
                Contraption contraption = entity.getContraption();
                if (contraption == null)
                    continue;
                for (StructureBlockInfo info : contraption.getBlocks().values()) {
                    if (info != null && info.state() != null
                            && info.state().getBlock() instanceof AtpModuleBlock) {
                        setCached(train, true);
                        return true;
                    }
                }
            }
        }

        // A live entity was available and no carriage carried the module:
        // trust it and clear any stale cache.
        if (sawEntity) {
            setCached(train, false);
            return false;
        }

        // No carriage entity loaded (train far away) -> use the last known state.
        TrainProfile profile = TrainProfileStore.get(train.id);
        return profile != null && profile.atpInstalled;
    }

    private static void setCached(Train train, boolean installed) {
        TrainProfile profile = TrainProfileStore.getOrCreate(train.id);
        if (profile.atpInstalled != installed) {
            profile.atpInstalled = installed;
            TrainProfileStore.set(train.id, profile);
        }
    }
}
