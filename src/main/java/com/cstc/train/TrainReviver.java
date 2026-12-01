package com.cstc.train;

import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.entity.TravellingPoint;
import com.simibubi.create.content.trains.entity.TravellingPoint.IEdgePointListener;
import com.simibubi.create.content.trains.entity.TravellingPoint.ITrackSelector;
import com.simibubi.create.content.trains.entity.TravellingPoint.ITurnListener;
import com.simibubi.create.content.trains.entity.TravellingPoint.SteerDirection;
import com.simibubi.create.content.trains.graph.TrackEdge;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.graph.TrackGraphLocation;
import com.simibubi.create.content.trains.graph.TrackNode;
import com.simibubi.create.content.trains.graph.TrackNodeLocation;
import net.createmod.catnip.data.Couple;
import net.createmod.catnip.data.Pair;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction.AxisDirection;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.apache.commons.lang3.mutable.MutableBoolean;
import org.apache.commons.lang3.mutable.MutableInt;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Puts a derailed/ghost train back onto real rails using Create's own track
 * traversal math (same code path as Create's in-game Train Relocator).
 *
 * <p>Hand-writing travelling point NBT is fragile: Create recomputes bogey
 * stress every tick and re-derails the train if wheel spacing is off by >4.
 * By walking the graph with a probe and recording each travelling point's
 * position, Create's own geometry guarantees zero stress.
 *
 * <p>Coordinates passed in are REAL world coordinates. TrackNodeLocation
 * stores its position doubled (see #getLocation, which divides by 2), so the
 * live graph's getLocation() values can be compared directly with a BlockPos.
 */
public final class TrainReviver {

    private TrainReviver() {}

    public record Result(boolean ok, String message) {}

    private record Candidate(TrackGraph graph, TrackNode node1, TrackNode node2,
                             TrackEdge edge, double dist) {}

    /**
     * Relocate {@code train} onto a clear rail near {@code pos}. Candidates are
     * tried nearest-first; the first that fits without colliding is applied.
     */
    public static Result revive(Train train, ServerLevel level, BlockPos pos, AxisDirection direction) {
        if (train == null)
            return new Result(false, "列车不存在");
        if (Create.RAILWAYS == null || Create.RAILWAYS.trackNetworks == null)
            return new Result(false, "铁路数据未加载");

        Vec3 target = new Vec3(pos.getX(), pos.getY(), pos.getZ());

        // Collect every directed edge, scored by midpoint distance to target.
        List<Candidate> candidates = new ArrayList<>();
        for (TrackGraph g : Create.RAILWAYS.trackNetworks.values()) {
            for (TrackNodeLocation locObj : g.getNodes()) {
                Vec3 v = locObj.getLocation();
                TrackNode a = g.locateNode(locObj);
                if (v == null || a == null) continue;
                for (Map.Entry<TrackNode, TrackEdge> con : g.getConnectionsFrom(a).entrySet()) {
                    TrackNode b = con.getKey();
                    Vec3 v2 = b.getLocation().getLocation();
                    if (v2 == null) continue;
                    Vec3 mid = new Vec3((v.x + v2.x) / 2, (v.y + v2.y) / 2, (v.z + v2.z) / 2);
                    double d = mid.distanceTo(target);
                    if (d > 160) continue;
                    // Orient node1 nearest to target.
                    boolean aNear = v.distanceTo(target) <= v2.distanceTo(target);
                    candidates.add(new Candidate(g, aNear ? a : b, aNear ? b : a,
                            con.getValue(), d));
                }
            }
        }
        if (candidates.isEmpty())
            return new Result(false, "附近没有可用轨道边");
        candidates.sort(Comparator.comparingDouble(Candidate::dist));

        String lastFail = "没有合适的空轨道";
        int tried = 0;
        for (Candidate c : candidates) {
            Result r = tryPlace(train, level, c);
            if (r.ok())
                return r;
            lastFail = r.message();
            if (++tried >= 80)
                break;
        }
        return new Result(false, lastFail + "（已尝试 " + tried + " 段轨道）");
    }

    private static Result tryPlace(Train train, ServerLevel level, Candidate cand) {
        final TrackGraph finalGraph = cand.graph();
        BlockPos pos = new BlockPos((int) cand.node1().getLocation().getLocation().x,
                (int) cand.node1().getLocation().getLocation().y,
                (int) cand.node1().getLocation().getLocation().z);

        TravellingPoint probe = new TravellingPoint(cand.node1(), cand.node2(), cand.edge(), 0.5, false);
        IEdgePointListener ignoreSignals = probe.ignoreEdgePoints();
        ITurnListener ignoreTurns = probe.ignoreTurns();
        List<Pair<Couple<TrackNode>, Double>> recordedLocations = new ArrayList<>();
        List<Vec3> recordedVecs = new ArrayList<>();
        Consumer<TravellingPoint> recorder = tp -> {
            recordedLocations.add(Pair.of(Couple.create(tp.node1, tp.node2), tp.position));
            recordedVecs.add(tp.getPosition(finalGraph));
        };
        ITrackSelector steer = probe.steer(SteerDirection.NONE, new Vec3(0, 1, 0));
        MutableBoolean blocked = new MutableBoolean(false);
        MutableBoolean portal = new MutableBoolean(false);

        train.forEachTravellingPointBackwards((tp, d) -> {
            if (blocked.booleanValue())
                return;
            probe.travel(finalGraph, d, steer, ignoreSignals, ignoreTurns, $ -> {
                portal.setTrue();
                return true;
            });
            recorder.accept(probe);
            if (probe.blocked || portal.booleanValue())
                blocked.setTrue();
        });

        if (blocked.booleanValue() || recordedLocations.isEmpty())
            return new Result(false, "轨道不通/列车太长");

        // Collision check against other trains.
        for (int i = 0; i < recordedVecs.size() - 1; i++) {
            Vec3 vec1 = recordedVecs.get(i);
            Vec3 vec2 = recordedVecs.get(i + 1);
            if (train.findCollidingTrain(level, vec1, vec2, level.dimension()) != null)
                return new Result(false, "该段轨道已有其他列车占用");
        }

        // All checks passed -> apply. Create's own probe math guarantees zero stress.
        train.leaveStation();
        train.derailed = false;
        train.navigation.waitingForSignal = null;
        train.occupiedSignalBlocks.clear();
        train.graph = finalGraph;
        train.speed = 0;
        train.targetSpeed = 0;
        train.cancelStall();
        if (train.navigation.destination != null)
            train.navigation.cancelNavigation();

        train.forEachTravellingPoint(tp -> {
            if (recordedLocations.isEmpty())
                return;
            Pair<Couple<TrackNode>, Double> last = recordedLocations.remove(recordedLocations.size() - 1);
            tp.node1 = last.getFirst().getFirst();
            tp.node2 = last.getFirst().getSecond();
            tp.position = last.getSecond();
            tp.edge = finalGraph.getConnectionsFrom(tp.node1).get(tp.node2);
        });

        for (Carriage carriage : train.carriages)
            carriage.updateContraptionAnchors();

        // Recomputing anchors is not enough: Create normally aligns the visible
        // carriage entity on its next tick, but a ghost train's entity can be
        // sitting in an unloaded chunk thousands of blocks away. That tick never
        // happens, so the train stays invisible at its old coordinates even
        // though its rails and anchors are correct. Force the entity to the new
        // anchor now and preload the destination chunk.
        forceEntityPositions(train, level);

        train.status.successfulMigration();
        train.collectInitiallyOccupiedSignalBlocks();

        // Park it: cancel navigation and pause the schedule so the revived train
        // stays put on this rail instead of running off the end and derailing again.
        // We PAUSE (not discard) so the player's timetable data is preserved.
        if (train.navigation != null && train.navigation.destination != null)
            train.navigation.cancelNavigation();
        if (train.runtime != null) {
            train.runtime.paused = true;
            train.runtime.completed = false;
        }
        train.speed = 0;
        train.targetSpeed = 0;

        return new Result(true, "已重定位到 " + pos.toShortString()
                + "（距目标 " + String.format("%.0f", cand.dist()) + "m，时刻表已暂停停稳）");
    }

    /**
     * Carriage anchors are recomputed by {@code updateContraptionAnchors()}, but
     * the actual entity is aligned later in {@code CarriageContraptionEntity#tick}.
     * A relocated ghost train may have its entity in a completely unloaded chunk,
     * so that tick never runs and the visible carriage never appears at the new
     * rails. Move every live entity to its freshly computed anchor and preload
     * the destination chunk so the server registers the new position.
     */
    private static void forceEntityPositions(Train train, ServerLevel level) {
        for (Carriage carriage : train.carriages) {
            for (ResourceKey<Level> dimension : carriage.getPresentDimensions()) {
                Carriage.DimensionalCarriageEntity dce = carriage.getDimensionalIfPresent(dimension);
                if (dce == null || dce.positionAnchor == null)
                    continue;
                CarriageContraptionEntity entity = dce.entity == null ? null : dce.entity.get();
                if (entity == null)
                    continue;

                // Load the destination chunk before moving the entity so the
                // chunk tracking logic sees it in the new location on next tick.
                level.getChunkAt(BlockPos.containing(dce.positionAnchor));
                entity.setPos(dce.positionAnchor);
                entity.xo = dce.positionAnchor.x;
                entity.yo = dce.positionAnchor.y;
                entity.zo = dce.positionAnchor.z;
            }
        }
    }
}
