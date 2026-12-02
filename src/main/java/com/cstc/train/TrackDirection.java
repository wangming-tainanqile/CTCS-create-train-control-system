package com.cstc.train;

import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.entity.TravellingPoint;
import com.simibubi.create.content.trains.graph.TrackGraph;
import net.minecraft.world.phys.Vec3;

/**
 * Works out which end of the track graph the front of a train is heading for.
 *
 * <p>Create always keeps {@link TravellingPoint#position} measured from
 * {@code node1}, so a positive {@code travel()} moves toward {@code node2}.
 * Which of the two ends the train actually faces therefore has to be resolved
 * once per walk.
 *
 * <p>The old code probed it with a 0.1 block {@code travel()} on a throwaway
 * point. That silently fails whenever the head already sits on a node - most
 * visibly at a buffer stop, where nothing can move forward - and the code then
 * fell back to "toward node1". The train walked <em>backwards</em> from there
 * and the screen reported a bogus distance to the next junction, while ATP
 * never saw the line end in front of it.
 */
public final class TrackDirection {

    /** Distance under which a point counts as sitting on its node. */
    private static final double AT_NODE_EPS = 0.05;

    private TrackDirection() {
    }

    /** The end of the train that leads in its current driving direction. */
    public static TravellingPoint frontPoint(Train train) {
        if (train == null || train.carriages == null || train.carriages.isEmpty())
            return null;
        return train.currentlyBackwards
                ? train.carriages.get(train.carriages.size() - 1).getTrailingPoint()
                : train.carriages.get(0).getLeadingPoint();
    }

    /** The other end of the train, used to derive the heading. */
    public static TravellingPoint rearPoint(Train train) {
        if (train == null || train.carriages == null || train.carriages.isEmpty())
            return null;
        return train.currentlyBackwards
                ? train.carriages.get(0).getLeadingPoint()
                : train.carriages.get(train.carriages.size() - 1).getTrailingPoint();
    }

    /** +1 when the front points toward {@code node2}, -1 when it points toward {@code node1}. */
    public static double forwardSign(Train train, TravellingPoint front) {
        if (train == null || train.graph == null || front == null || front.edge == null
                || front.node1 == null || front.node2 == null)
            return 1;

        double length = front.edge.getLength();
        if (front.position <= AT_NODE_EPS)
            return -1; // parked on node1, so the front leaves through node1
        if (front.position >= length - AT_NODE_EPS)
            return 1; // parked on node2

        Vec3 heading = heading(train, front);
        if (heading != null) {
            Vec3 chord = front.node2.getLocation()
                    .getLocation()
                    .subtract(front.node1.getLocation()
                            .getLocation());
            double dot = heading.dot(chord);
            if (Math.abs(dot) > 1.0e-4)
                return dot > 0 ? 1 : -1;
        }
        return probe(train.graph, front);
    }

    private static Vec3 heading(Train train, TravellingPoint front) {
        TravellingPoint rear = rearPoint(train);
        if (rear == null || rear.edge == null || rear.node1 == null || rear.node2 == null)
            return null;
        Vec3 head = front.getPosition(train.graph);
        Vec3 tail = rear.getPosition(train.graph);
        if (head == null || tail == null)
            return null;
        Vec3 delta = head.subtract(tail);
        return delta.length() < 0.5 ? null : delta;
    }

    /** Last resort: whichever direction can actually move. */
    private static double probe(TrackGraph graph, TravellingPoint point) {
        TravellingPoint ahead = copyOf(point);
        ahead.travel(graph, 0.5, (g, pairs) -> pairs.getSecond()
                .get(0), ahead.ignoreEdgePoints(), ahead.ignoreTurns());
        if (ahead.edge != point.edge || Math.abs(ahead.position - point.position) > 1.0e-4)
            return 1;

        TravellingPoint behind = copyOf(point);
        behind.travel(graph, -0.5, (g, pairs) -> pairs.getSecond()
                .get(0), behind.ignoreEdgePoints(), behind.ignoreTurns());
        if (behind.edge != point.edge || Math.abs(behind.position - point.position) > 1.0e-4)
            return -1;
        return 1;
    }

    /** Shallow copy of a travelling point, so probes never disturb the live one. */
    public static TravellingPoint copyOf(TravellingPoint point) {
        TravellingPoint copy = new TravellingPoint();
        copy.node1 = point.node1;
        copy.node2 = point.node2;
        copy.edge = point.edge;
        copy.position = point.position;
        return copy;
    }
}
