package com.cstc.train;

import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.entity.TravellingPoint;
import com.simibubi.create.content.trains.graph.TrackEdge;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.graph.TrackNode;
import net.createmod.catnip.data.Couple;

import java.util.ArrayList;
import java.util.List;

/**
 * Tries to put a train that lost its track graph back onto the rails.
 *
 * <p>A train whose {@code graph} reference is null is frozen forever: Create's
 * {@code Train.tick} returns before the schedule runtime and navigation run, so
 * the train keeps its last speed, never dispatches, and is invisible to every
 * signal check. In practice this happens after the track under a train is broken
 * while it is moving: the graph is rebuilt, and the train's stored graph id no
 * longer resolves on load.
 *
 * <p>The carriage points still carry the node locations they stand between. If
 * those locations exist in a live graph, the train can be re-bound to it: the
 * points are re-resolved against that graph, which is what Create would have done
 * if the train had been saved a tick later.
 */
public final class TrainGraphRepair {

    private TrainGraphRepair() {
    }

    public record Result(boolean ok, String message) {
    }

    /** Attempts to re-attach {@code train} to a live graph. Never throws. */
    public static Result reattach(Train train) {
        if (train == null)
            return new Result(false, "列车不存在");
        if (train.graph != null)
            return new Result(true, "轨道图正常，无需修复");
        if (Create.RAILWAYS == null || Create.RAILWAYS.trackNetworks == null)
            return new Result(false, "铁路数据未加载");
        if (train.carriages == null || train.carriages.isEmpty())
            return new Result(false, "没有车厢");

        try {
            List<TravellingPoint> points = new ArrayList<>();
            for (Carriage carriage : train.carriages) {
                if (carriage == null)
                    continue;
                if (carriage.getLeadingPoint() != null)
                    points.add(carriage.getLeadingPoint());
                if (carriage.getTrailingPoint() != null)
                    points.add(carriage.getTrailingPoint());
            }
            if (points.isEmpty())
                return new Result(false, "车厢没有轨道点");

            TravellingPoint probe = points.get(0);
            if (probe.node1 == null || probe.node2 == null)
                return new Result(false, "车厢轨道点已损坏（缺少节点）");

            // Find the live graph that still knows both nodes the carriage is between.
            TrackGraph target = null;
            TrackNode n1 = null;
            TrackNode n2 = null;
            for (TrackGraph graph : Create.RAILWAYS.trackNetworks.values()) {
                TrackNode a = graph.locateNode(probe.node1.getLocation());
                TrackNode b = graph.locateNode(probe.node2.getLocation());
                if (a == null || b == null)
                    continue;
                if (graph.getConnection(Couple.create(a, b)) == null)
                    continue;
                target = graph;
                n1 = a;
                n2 = b;
                break;
            }
            if (target == null)
                return new Result(false, "找不到包含该车位置的轨道图（车下轨道可能已被拆掉）");

            int rebound = 0;
            for (TravellingPoint point : points) {
                if (point.node1 == null || point.node2 == null)
                    continue;
                TrackNode a = target.locateNode(point.node1.getLocation());
                TrackNode b = target.locateNode(point.node2.getLocation());
                if (a == null || b == null)
                    continue;
                TrackEdge edge = target.getConnection(Couple.create(a, b));
                if (edge == null)
                    continue;
                point.node1 = a;
                point.node2 = b;
                point.edge = edge;
                rebound++;
            }
            if (rebound == 0)
                return new Result(false, "轨道点无法重新绑定");

            train.graph = target;
            train.derailed = false;
            train.speed = 0;
            train.targetSpeed = 0;
            if (train.navigation != null) {
                // Public API: clears the cached path, destination, reservations and
                // returns the schedule runtime to PRE_TRANSIT so it re-dispatches.
                train.navigation.cancelNavigation();
            }
            return new Result(true, "已重新挂到轨道图，重绑 " + rebound + "/" + points.size() + " 个轨道点");
        } catch (Throwable t) {
            return new Result(false, "修复异常:" + t.getClass().getSimpleName() + " " + t.getMessage());
        }
    }
}
