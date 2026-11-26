package com.cstc.train;

import com.cstc.CSTCMod;
import com.cstc.config.CSTCConfig;
import com.cstc.network.ClientboundAtpPacket;
import com.cstc.network.ClientboundTrainExtrasPacket;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.entity.TravellingPoint;
import com.simibubi.create.content.trains.graph.TrackEdge;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.station.GlobalStation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * ATP / moving-block controller for Create trains.
 *
 * Adapted from the topology scanning approach used by Create: Dynamic Blocking
 * (https://github.com/wess09/Create_ATP): scan the track graph ahead of the
 * leading point, find the nearest occupied edge, and clamp speed with the
 * braking curve v = sqrt(2 * a * d * safety).
 */
public final class AtpController {

    private static final Map<UUID, Long> LAST_STATUS_SEND = new HashMap<>();
    /** Latest server-side ATP status per train, used by display snapshots. */
    private static final Map<UUID, AtpStatus> LATEST_STATUS = new HashMap<>();
    private static long tickCounter = 0;

    /** Returns the latest known ATP status for a train, or CLEAR if never scanned. */
    public static AtpStatus latest(UUID trainId) {
        return LATEST_STATUS.getOrDefault(trainId, AtpStatus.CLEAR);
    }

    private AtpController() {
    }

    public static void tick(Level level, Train train, boolean backwards) {
        if (level == null || level.isClientSide || train == null || train.graph == null)
            return;
        tickCounter++;

        boolean atpInstalled = TrainModules.hasAtp(train, level);
        if (!CSTCConfig.atpEnabled || !atpInstalled) {
            publish(level, train, AtpStatus.CLEAR);
            return;
        }

        TrackGraph graph = train.graph;
        TravellingPoint leadingPoint = leadingPoint(train, backwards);
        if (leadingPoint == null || leadingPoint.edge == null)
            return;

        double currentSpeed = Math.abs(train.speed);
        if (currentSpeed < 0.001 && Math.abs(train.targetSpeed) < 0.001) {
            publish(level, train, AtpStatus.CLEAR);
            return;
        }

        TrainProfile profile = TrainProfileStore.get(train.id);
        double acceleration = profile != null
                ? profile.internalAcceleration()
                : train.acceleration();
        acceleration = Math.max(0.0005, acceleration);

        double brakingDist = (currentSpeed * currentSpeed) / (2 * acceleration);
        double scanDist = Math.max(
                Math.max(brakingDist * 2, CSTCConfig.slowdownDistance * 1.2),
                CSTCConfig.maxScanDistance);

        Map<TrackEdge, List<TravellingPoint>> occupancy = buildOccupancy(graph, train);
        double closest = scanAhead(graph, train, leadingPoint, occupancy, scanDist);

        if (closest >= scanDist || closest == Double.MAX_VALUE) {
            publish(level, train, AtpStatus.CLEAR);
            return;
        }

        if (closest <= CSTCConfig.finalStopDistance) {
            train.speed = 0;
            train.targetSpeed = 0;
            publish(level, train,
                    new AtpStatus(AtpStatus.Zone.STOP, closest, 0, maxSpeedKmh(train)));
            return;
        }

        double available = Math.max(0, closest - CSTCConfig.finalStopDistance);
        double maxSafeSpeed = Math.sqrt(2 * acceleration * available * CSTCConfig.safetyFactor);
        double sign = Math.signum(train.speed == 0 ? (backwards ? -1 : 1) : train.speed);

        AtpStatus.Zone zone = closest <= CSTCConfig.emergencyDistance
                ? AtpStatus.Zone.EMERGENCY
                : AtpStatus.Zone.SLOWDOWN;

        if (currentSpeed > maxSafeSpeed) {
            train.speed = sign * maxSafeSpeed;
            train.targetSpeed = sign * maxSafeSpeed;
            if (CSTCConfig.debugLogging && tickCounter % 20 == 0) {
                CSTCMod.LOGGER.info("[ATP] train={} distance={}m safeSpeed={} km/h",
                        train.id, String.format("%.2f", closest),
                        String.format("%.1f", maxSafeSpeed * 72));
            }
        }

        publish(level, train,
                new AtpStatus(zone, closest, (float) (maxSafeSpeed * 72), maxSpeedKmh(train)));
    }

    private static float maxSpeedKmh(Train train) {
        TrainProfile profile = TrainProfileStore.get(train.id);
        if (profile != null)
            return profile.maxSpeedKmh;
        return (float) (train.maxSpeed() * 72.0);
    }

    private static TravellingPoint leadingPoint(Train train, boolean backwards) {
        if (train.carriages == null || train.carriages.isEmpty())
            return null;
        if (!backwards)
            return train.carriages.get(0).getLeadingPoint();
        return train.carriages.get(train.carriages.size() - 1).getTrailingPoint();
    }

    private static Map<TrackEdge, List<TravellingPoint>> buildOccupancy(TrackGraph graph, Train self) {
        Map<TrackEdge, List<TravellingPoint>> occupancy = new HashMap<>();
        if (Create.RAILWAYS == null || Create.RAILWAYS.trains == null)
            return occupancy;
        for (Train other : Create.RAILWAYS.trains.values()) {
            if (other == self || other.graph != graph || other.derailed || other.carriages == null)
                continue;
            for (Carriage carriage : other.carriages) {
                addPoint(occupancy, carriage.getLeadingPoint());
                addPoint(occupancy, carriage.getTrailingPoint());
            }
        }
        return occupancy;
    }

    private static void addPoint(Map<TrackEdge, List<TravellingPoint>> map, TravellingPoint point) {
        if (point == null || point.edge == null)
            return;
        map.computeIfAbsent(point.edge, key -> new ArrayList<>()).add(point);
    }

    /** Walk the track graph edge by edge instead of stepping every block. */
    private static double scanAhead(TrackGraph graph, Train train, TravellingPoint leading,
                                    Map<TrackEdge, List<TravellingPoint>> occupancy, double scanDist) {
        TravellingPoint scout = new TravellingPoint();
        scout.node1 = leading.node1;
        scout.node2 = leading.node2;
        scout.edge = leading.edge;
        scout.position = leading.position;

        double closest = Double.MAX_VALUE;
        double travelled = 0;

        for (int i = 0; i < 64 && travelled <= scanDist; i++) {
            TrackEdge currentEdge = scout.edge;
            if (currentEdge == null)
                break;

            double p0 = scout.position;
            var n1 = scout.node1;
            var n2 = scout.node2;
            var e0 = scout.edge;

            scout.travel(graph, 0.1, train.navigation.controlSignalScout(),
                    scout.ignoreEdgePoints(), scout.ignoreTurns());
            boolean towardsNode2 = (scout.edge == e0 && scout.position > p0) || (scout.edge != e0 && n2 != n1);

            scout.position = p0;
            scout.node1 = n1;
            scout.node2 = n2;
            scout.edge = e0;

            List<TravellingPoint> obstacles = occupancy.get(currentEdge);
            if (obstacles != null) {
                for (TravellingPoint obstacle : obstacles) {
                    double d = -1;
                    if (towardsNode2) {
                        if (obstacle.position > scout.position + 0.1)
                            d = obstacle.position - scout.position;
                    } else {
                        if (obstacle.position < scout.position - 0.1)
                            d = scout.position - obstacle.position;
                    }
                    if (d > 0)
                        closest = Math.min(closest, travelled + d);
                }
            }
            if (closest < Double.MAX_VALUE)
                break;

            double length = currentEdge.getLength();
            double toEnd = towardsNode2 ? (length - scout.position) : scout.position;
            double moved = scout.travel(graph, toEnd + 0.1, train.navigation.controlSignalScout(),
                    scout.ignoreEdgePoints(), scout.ignoreTurns());
            if (Math.abs(moved) < 0.001)
                break;
            travelled += Math.abs(moved);
        }
        return closest;
    }

    private static void publish(Level level, Train train, AtpStatus status) {
        if (!(level instanceof ServerLevel serverLevel))
            return;
        LATEST_STATUS.put(train.id, status);
        Long last = LAST_STATUS_SEND.get(train.id);
        if (last != null && tickCounter - last < 5)
            return;
        LAST_STATUS_SEND.put(train.id, tickCounter);

        TravellingPoint point = leadingPoint(train, train.currentlyBackwards);
        Vec3 pos = point == null || train.graph == null ? null : point.getPosition(train.graph);
        if (pos == null)
            return;

        float maxSpeed = status.maxSpeedKmh < Float.MAX_VALUE
                ? status.maxSpeedKmh : maxSpeedKmh(train);
        ClientboundAtpPacket packet = new ClientboundAtpPacket(
                train.id, status.limitKmh, maxSpeed,
                (float) Math.min(status.distance, 999.0), status.zone.ordinal());

        TrainProfile profile = TrainProfileStore.get(train.id);
        String stationName = "—";
        float stationDistance = -1;
        GlobalStation destination = train.navigation == null ? null : train.navigation.destination;
        if (destination != null) {
            stationName = destination.name;
            stationDistance = (float) Math.max(0, train.navigation.distanceToDestination);
        } else {
            GlobalStation current = train.getCurrentStation();
            if (current != null)
                stationName = current.name;
        }
        boolean alert = stationDistance >= 0 && stationDistance <= CSTCConfig.stationWarningDistance;
        ClientboundTrainExtrasPacket extras = new ClientboundTrainExtrasPacket(
                train.id,
                TrainModules.hasAtp(train, level),
                profile == null ? 0 : profile.runSound.ordinal(),
                profile == null ? "" : profile.customSoundId,
                stationName, stationDistance, alert);

        for (ServerPlayer player : serverLevel.players()) {
            if (player.distanceToSqr(pos) < 96.0 * 96.0) {
                PacketDistributor.sendToPlayer(player, packet);
                PacketDistributor.sendToPlayer(player, extras);
            }
        }
    }
}
