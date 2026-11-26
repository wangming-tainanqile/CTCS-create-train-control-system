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

    public static boolean hasAtp(Train train, Level level) {
        if (train == null || level == null || train.carriages == null)
            return false;
        for (Carriage carriage : train.carriages) {
            if (carriage == null)
                continue;
            Carriage.DimensionalCarriageEntity dce = carriage.getDimensionalIfPresent(level.dimension());
            if (dce == null || dce.entity == null)
                continue;
            CarriageContraptionEntity entity = dce.entity.get();
            if (entity == null)
                continue;
            Contraption contraption = entity.getContraption();
            if (contraption == null)
                continue;
            for (StructureBlockInfo info : contraption.getBlocks().values()) {
                if (info != null && info.state() != null && info.state().getBlock() instanceof AtpModuleBlock)
                    return true;
            }
        }
        return false;
    }
}
