package com.cstc.train;

import com.cstc.CSTCMod;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.entity.TravellingPoint;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Removes train records that can never come back.
 *
 * <p>When a train crashes or loses its graph, Create can leave the {@link Train}
 * object behind while both the carriage entities and the
 * {@code TravellingPoint} node references are gone. What survives is a name, a
 * schedule and a frozen speed - no entity in any chunk, no edge, nothing to
 * re-attach to. Such a record cannot be repaired (see {@link TrainGraphRepair}),
 * cannot be driven, and keeps the name occupied so a rebuilt train with the same
 * name looks like a duplicate on every station display.
 *
 * <p>The test is deliberately strict: a null graph alone is not enough, the
 * reward is only taken when every carriage is also entity-less and every one of
 * its track points has lost its nodes. A train that still has either can be
 * repaired instead, so it is never touched.
 */
public final class TrainPurge {

    private TrainPurge() {
    }

    /** Deletes every unrecoverable train record. Returns how many were removed. */
    public static int purgeDead(Level level) {
        if (Create.RAILWAYS == null || Create.RAILWAYS.trains == null)
            return 0;
        List<UUID> dead = new ArrayList<>();
        for (Train train : new ArrayList<>(Create.RAILWAYS.trains.values())) {
            if (isBeyondRepair(train))
                dead.add(train.id);
        }
        int removed = 0;
        for (UUID id : dead) {
            Train train = Create.RAILWAYS.trains.get(id);
            String name = train != null && train.name != null ? train.name.getString() : "?";
            int cars = train != null && train.carriages != null ? train.carriages.size() : 0;
            try {
                if (train != null && train.navigation != null)
                    train.navigation.cancelNavigation();
            } catch (Throwable ignored) {
                // A dead record has nothing to cancel; ignore.
            }
            try {
                Create.RAILWAYS.removeTrain(id);
                removed++;
                CSTCMod.LOGGER.warn("[CTCS] 清除无实体残骸列车 \"{}\" ({})，{} 节车厢，无轨道点、无实体",
                        name, id, cars);
            } catch (Throwable t) {
                CSTCMod.LOGGER.error("[CTCS] 清除残骸列车 {} 失败", id, t);
            }
        }
        return removed;
    }

    /** True when the record has neither a graph, nor entities, nor any track node. */
    public static boolean isBeyondRepair(Train train) {
        if (train == null || train.graph != null)
            return false;
        if (train.carriages == null || train.carriages.isEmpty())
            return true;
        for (Carriage carriage : train.carriages) {
            if (carriage == null)
                continue;
            try {
                if (carriage.anyAvailableEntity() != null)
                    return false; // a body still exists somewhere, keep it for repair
            } catch (Throwable ignored) {
                // Fall through to the node check.
            }
            if (hasNodes(carriage.getLeadingPoint()) || hasNodes(carriage.getTrailingPoint()))
                return false; // still knows which edge it stands on, repairable
        }
        return true;
    }

    private static boolean hasNodes(TravellingPoint point) {
        return point != null && point.node1 != null && point.node2 != null;
    }
}
