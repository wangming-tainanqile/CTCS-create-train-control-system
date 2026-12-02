package com.cstc.train;

import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.entity.TravellingPoint;
import com.simibubi.create.content.trains.graph.TrackEdge;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.graph.TrackNode;

import java.util.Map;

/**
 * Walks the track graph ahead of the train so the screen can show how much
 * track is left before the next junction (or the end of the line).
 *
 * <p>The walk direction is resolved once by {@link TrackDirection}, not by a
 * short probe per edge: at a buffer stop a forward probe cannot move, and the
 * old fallback made this walk the train backwards and report a wrong distance.
 * A dead end therefore reports {@code 0}, never the track behind the train.
 */
public final class TrackPathInfo {

    /** Guard against pathological loops in a damaged graph. */
    private static final int MAX_EDGES = 256;

    /** Only a single continuation is ever taken, so any target is fine. */
    private static final TravellingPoint.ITrackSelector STRAIGHT_ON =
            (graph, pairs) -> pairs.getSecond()
                    .get(0);

    private TrackPathInfo() {
    }

    /** Distance in blocks ahead, 0 at a dead end, -1 when the train has no track under it. */
    public static float distanceToNextJunction(Train train) {
        if (train == null || train.graph == null || train.carriages == null || train.carriages.isEmpty())
            return -1F;

        TravellingPoint front = TrackDirection.frontPoint(train);
        if (front == null || front.edge == null || front.node1 == null || front.node2 == null)
            return -1F;

        TrackGraph graph = train.graph;
        double sign = TrackDirection.forwardSign(train, front);
        TravellingPoint scout = TrackDirection.copyOf(front);

        double travelled = 0;
        for (int guard = 0; guard < MAX_EDGES; guard++) {
            TrackEdge edge = scout.edge;
            if (edge == null)
                return (float) travelled;

            double length = edge.getLength();
            double toEnd = Math.max(0, sign > 0 ? length - scout.position : scout.position);
            TrackNode ahead = sign > 0 ? scout.node2 : scout.node1;

            // Exactly one continuation -> straight track, keep walking.
            // Zero (end of line) or more than one (junction) -> report this distance.
            if (countExits(graph, edge, ahead) != 1)
                return (float) (travelled + toEnd);

            double moved = Math.abs(scout.travel(graph, sign * toEnd, STRAIGHT_ON,
                    scout.ignoreEdgePoints(), scout.ignoreTurns()));
            if (toEnd > 0.01 && moved < toEnd - 0.01)
                return (float) (travelled + moved);
            travelled += toEnd;

            // Nudge past the node so the next iteration starts on the next edge.
            scout.travel(graph, sign * 0.02, STRAIGHT_ON, scout.ignoreEdgePoints(), scout.ignoreTurns());
        }
        return (float) travelled;
    }

    private static int countExits(TrackGraph graph, TrackEdge cameFrom, TrackNode node) {
        if (node == null)
            return 0;
        Map<TrackNode, TrackEdge> connections = graph.getConnectionsFrom(node);
        if (connections == null || connections.isEmpty())
            return 0;
        int exits = 0;
        for (Map.Entry<TrackNode, TrackEdge> entry : connections.entrySet()) {
            TrackEdge next = entry.getValue();
            if (next == cameFrom)
                continue;
            if (cameFrom.canTravelTo(next))
                exits++;
        }
        return exits;
    }
}
