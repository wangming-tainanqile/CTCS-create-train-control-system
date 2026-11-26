package com.cstc.train;

import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.station.GlobalStation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;
import java.util.UUID;

/** Finds the train connected to a block placed near a Create station or near a train. */
public final class TrainLookup {

    private TrainLookup() {
    }

    @Nullable
    public static UUID findTrainAtStation(Level level, BlockPos pos) {
        if (Create.RAILWAYS == null || Create.RAILWAYS.trains == null)
            return null;
        UUID best = null;
        double bestDistance = 32.0 * 32.0;
        for (Train train : Create.RAILWAYS.trains.values()) {
            if (train == null || train.derailed || train.id == null)
                continue;
            GlobalStation station = train.getCurrentStation();
            if (station == null || station.getBlockEntityPos() == null)
                continue;
            double distance = pos.distSqr(station.getBlockEntityPos());
            if (distance < bestDistance) {
                bestDistance = distance;
                best = train.id;
            }
        }
        return best;
    }

    /**
     * Closest train whose carriages are within {@code maxDistance} blocks of the
     * given position. Used so a screen can be wired up anywhere along the line,
     * not only inside a station.
     */
    @Nullable
    public static UUID findNearestTrain(Level level, BlockPos pos, double maxDistance) {
        if (Create.RAILWAYS == null || Create.RAILWAYS.trains == null)
            return null;
        UUID best = null;
        double bestDistance = maxDistance * maxDistance;
        for (Train train : Create.RAILWAYS.trains.values()) {
            if (train == null || train.derailed || train.id == null || train.carriages == null)
                continue;
            for (Carriage carriage : train.carriages) {
                if (carriage == null)
                    continue;
                CarriageContraptionEntity entity = carriage.anyAvailableEntity();
                if (entity == null || entity.level() != level)
                    continue;
                double distance = entity.blockPosition().distSqr(pos);
                if (distance < bestDistance) {
                    bestDistance = distance;
                    best = train.id;
                }
            }
        }
        return best;
    }

    /** Station-bound train first, then the nearest physical train. */
    @Nullable
    public static UUID findTrainForDisplay(Level level, BlockPos pos) {
        UUID atStation = findTrainAtStation(level, pos);
        if (atStation != null)
            return atStation;
        return findNearestTrain(level, pos, 48.0);
    }
}
