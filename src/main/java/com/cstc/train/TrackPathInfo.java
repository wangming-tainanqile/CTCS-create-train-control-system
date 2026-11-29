package com.cstc.train;

import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.entity.TravellingPoint;
import com.simibubi.create.content.trains.graph.TrackEdge;
import com.simibubi.create.content.trains.graph.TrackNode;

import java.util.Map;

/**
 * Walks the track graph ahead of the train so the screen can show how much
 * track is left before the next junction (or the end of the line).
 */
public final class TrackPathInfo {

    private TrackPathInfo() {
    }

    /** Distance in blocks ahead, or -1 when the train has no track under it. */
    public static float distanceToNextJunction(Train train) {
        if (train == null || train.graph == null || train.carriages == null || train.carriages.isEmpty())
            return -1F;

        // Use whichever end is actually leading in the current direction, matching AtpController.
        TravellingPoint point = train.currentlyBackwards
                ? train.carriages.get(train.carriages.size() - 1).getTrailingPoint()
                : train.carriages.get(0).getLeadingPoint();
        if (point == null || point.edge == null || point.node1 == null || point.node2 == null)
            return -1F;

        TravellingPoint.ITrackSelector selector =
                train.navigation != null ? train.navigation.controlSignalScout()
                        : (g, pairs) -> pairs.getSecond().get(0);

        TravellingPoint scout = new TravellingPoint();
        scout.node1 = point.node1;
        scout.node2 = point.node2;
        scout.edge = point.edge;
        scout.position = point.position;

        // Probe a tiny step with travel() to learn which way the point faces.
        // currentlyBackwards alone does not tell us the node1 -> node2 order.
        double p0 = scout.position;
        TrackNode n1 = scout.node1, n2 = scout.node2;
        TrackEdge e0 = scout.edge;
        scout.travel(train.graph, 0.1, selector, scout.ignoreEdgePoints(), scout.ignoreTurns());
        boolean towardsNode2 = (scout.edge == e0 && scout.position > p0)
                || (scout.edge != e0 && n2 != n1);
        scout.position = p0;
        scout.node1 = n1;
        scout.node2 = n2;
        scout.edge = e0;

        double total = 0;
        for (int guard = 0; guard < 64; guard++) {
            TrackEdge edge = scout.edge;
            if (edge == null)
                break;
            double length = edge.getLength();
            double toEnd = towardsNode2 ? (length - scout.position) : scout.position;
            TrackNode ahead = towardsNode2 ? scout.node2 : scout.node1;

            Map<TrackNode, TrackEdge> connections = train.graph.getConnectionsFrom(ahead);
            int exits = 0;
            if (connections != null) {
                for (Map.Entry<TrackNode, TrackEdge> entry : connections.entrySet()) {
                    TrackEdge next = entry.getValue();
                    if (next == edge)
                        continue;
                    if (edge.canTravelTo(next))
                        exits++;
                }
            }
            // Exactly one continuation -> straight track, keep walking.
            // Zero (end of line) or more than one (junction) -> report this distance.
            if (exits != 1)
                return (float) Math.max(0, total + toEnd);

            double moved = scout.travel(train.graph, toEnd + 0.1, selector,
                    scout.ignoreEdgePoints(), scout.ignoreTurns());
            if (Math.abs(moved) < 0.001)
                return (float) Math.max(0, total + toEnd);
            total += Math.abs(moved);
        }
        return (float) total;
    }
}
