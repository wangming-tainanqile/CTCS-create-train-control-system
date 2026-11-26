package com.cstc.train;

import com.simibubi.create.content.trains.entity.Carriage;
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
        Carriage carriage = train.carriages.get(0);
        if (carriage == null)
            return -1F;
        TravellingPoint point = carriage.getLeadingPoint();
        if (point == null || point.edge == null)
            return -1F;

        TrackEdge edge = point.edge;
        boolean backwards = train.currentlyBackwards;
        TrackNode current = backwards ? point.node1 : point.node2;
        TrackEdge cameFrom = edge;
        double position = point.position;
        double remaining = backwards ? position : edge.getLength() - position;
        if (remaining < 0)
            remaining = 0;
        if (remaining > edge.getLength())
            remaining = edge.getLength();

        double total = remaining;
        for (int guard = 0; guard < 96 && current != null; guard++) {
            Map<TrackNode, TrackEdge> connections = train.graph.getConnectionsFrom(current);
            if (connections == null || connections.isEmpty())
                return (float) total;

            TrackEdge continuation = null;
            int exits = 0;
            for (Map.Entry<TrackNode, TrackEdge> entry : connections.entrySet()) {
                if (entry.getValue() == cameFrom)
                    continue;
                exits++;
                continuation = entry.getValue();
            }
            // More than one way out means a junction; none means the line ends here.
            if (exits != 1 || continuation == null)
                return (float) total;

            total += continuation.getLength();
            current = otherEnd(continuation, current);
            cameFrom = continuation;
        }
        return (float) total;
    }

    private static TrackNode otherEnd(TrackEdge edge, TrackNode from) {
        if (edge.node1 == from)
            return edge.node2;
        if (edge.node2 == from)
            return edge.node1;
        return null;
    }
}
