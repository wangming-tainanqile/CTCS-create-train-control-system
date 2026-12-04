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
import com.simibubi.create.content.trains.graph.TrackNode;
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
 *
 * Right-of-way: when two ATP trains see each other, the one with the lower
 * configured priority gives way. Once it has actually stopped it publishes a
 * YIELD marker; the higher-priority train ignores a yielding opponent so the
 * classic "both trains stop and nobody moves" deadlock cannot happen.
 * Equal priorities are settled by UUID so exactly one train always yields.
 */
public final class AtpController {

    private static final Map<UUID, Long> LAST_STATUS_SEND = new HashMap<>();
    /** Latest server-side ATP status per train, used by display snapshots. */
    private static final Map<UUID, AtpStatus> LATEST_STATUS = new HashMap<>();
    /** yielder train -> (train it is giving way to, game time of last confirmation). */
    private static final Map<UUID, YieldInfo> YIELDING = new HashMap<>();
    private static long tickCounter = 0;

    /**
     * Debug logs are throttled by game time, not by {@link #tickCounter}.
     * tick() is called from both TrainMixin and NavigationMixin, so the counter
     * advances several times per game tick; using it as a modulo gate made the
     * "[ATP]" line fire ~20x per second and flood latest.log.
     */
    private static final int DEBUG_LOG_INTERVAL_TICKS = 20;
    private static final Map<UUID, Long> LAST_DEBUG_LOG_TICK = new HashMap<>();

    /** How many ticks a yield marker stays valid without being refreshed. */
    private static final long YIELD_TTL = 20L;

    /**
     * targetSpeed ATP overwrote when it force-stopped a train, keyed by that
     * train. Create never re-applies throttle on its own after ATP zeroes the
     * target, so without this the train stays parked forever even once the
     * obstruction is gone - which looks exactly like "ATP randomly locked my
     * train".
     */
    private static final Map<UUID, Double> HELD_TARGET = new HashMap<>();

    /**
     * self train -> (obstacle train -> gameTime until which it is ignored).
     * Populated when ATP detects it has been holding a train against an
     * obstacle that is itself standing still, i.e. a deadlock or a misread
     * occupancy on a graph shared by several lines.
     */
    private static final Map<UUID, Map<UUID, Long>> IGNORED = new HashMap<>();

    /** How long an obstacle stays ignored after a deadlock release. */
    private static final long IGNORE_TTL = 200L;

    /** self train -> the obstacle currently being held against and for how long. */
    private static final Map<UUID, HoldState> HOLDS = new HashMap<>();
    /** train -> gameTime when ATP first zeroed its target speed. */
    private static final Map<UUID, Long> HELD_SINCE = new HashMap<>();
    /** train -> gameTime until which ATP stands down after a forced release. */
    private static final Map<UUID, Long> STANDBY_UNTIL = new HashMap<>();

    /** Previous tick's target speed (km/h), for the target-clear trace. */
    private static final Map<UUID, Double> LAST_TARGET = new HashMap<>();
    /** Set in the STOP branch when ATP itself writes targetSpeed = 0. */
    private static final Map<UUID, Boolean> ATP_ZEROED_LAST_TICK = new HashMap<>();
    /** Last scanAhead diagnostics per train, surfaced in the [ATP] log line. */
    private static final Map<UUID, String> SCAN_DIAG = new HashMap<>();

    private record HoldState(UUID obstacle, long since) {
    }

    private record YieldInfo(UUID target, long gameTime) {
    }

    private record TrackObstacle(TravellingPoint point, Train owner) {
    }

    /** distance is Double.MAX_VALUE when clear; other is null for end-of-line. */
    private record ScanResult(double distance, Train other) {
    }

    private static final ScanResult CLEAR_SCAN = new ScanResult(Double.MAX_VALUE, null);

    /** Returns the latest known ATP status for a train, or CLEAR if never scanned. */
    public static AtpStatus latest(UUID trainId) {
        return LATEST_STATUS.getOrDefault(trainId, AtpStatus.CLEAR);
    }

    /** True when ATP is currently suppressing this train's throttle. */
    public static boolean isHeld(UUID trainId) {
        return trainId != null && HELD_TARGET.containsKey(trainId);
    }

    /** Compact distance formatting: MAX_VALUE (no obstacle) becomes "INF" instead of a 300-digit number. */
    static String fmtDist(double v) {
        return v >= Double.MAX_VALUE / 2 ? "INF" : Double.toString(r1(v));
    }

    /**
     * Describe Create's schedule runtime so a parked scheduled train can be
     * diagnosed: when a train arrives, Train.arriveAt() clears destination and
     * calls runtime.destinationReached(); if the runtime is stuck in a state
     * (waiting condition, paused, completed, cooldown), it never dispatches the
     * next entry and the train sits with dest=none forever.
     */
    static String describeSchedule(Train train) {
        try {
            var rt = train.runtime;
            if (rt == null)
                return "no-runtime";
            var sched = rt.getSchedule();
            String name = sched == null ? "no-sched"
                    : (sched.entries == null ? "sched?" : "n" + sched.entries.size());
            return name + "/" + rt.state + "/e" + rt.currentEntry
                    + (rt.paused ? "/PAUSED" : "")
                    + (rt.completed ? "/DONE" : "")
                    + (rt.currentTitle != null ? "/" + rt.currentTitle : "");
        } catch (Throwable t) {
            return "err:" + t.getClass().getSimpleName();
        }
    }

    /** Compact limit formatting: MAX_VALUE (uncapped) becomes "UNCAPPED". */
    static String fmtLimit(float v) {
        return v >= Float.MAX_VALUE / 2 ? "UNCAPPED" : Float.toString((float) r1(v));
    }

    /** Leading carriage position as "x,z" for pinning down a fixed stop coordinate. */
    private static String trainPos(Train train) {
        TravellingPoint p = leadingPoint(train, train.currentlyBackwards);
        Vec3 v = p == null || train.graph == null ? null : p.getPosition(train.graph);
        return v == null ? "?" : String.format("%.0f,%.0f", v.x, v.z);
    }

    /** Count of Create native signal blocks this train occupies, and how many are red. */
    private static String signalBlocks(Train train) {
        if (Create.RAILWAYS == null || Create.RAILWAYS.signalEdgeGroups == null)
            return "n/a";
        int total = 0, red = 0;
        for (com.simibubi.create.content.trains.signal.SignalEdgeGroup g
                : Create.RAILWAYS.signalEdgeGroups.values()) {
            if (g.trains == null || !g.trains.contains(train))
                continue;
            total++;
            if (g.trains.size() > 1 || g.reserved != null)
                red++;
        }
        return red + "red/" + total + "blk";
    }

    /** True when {@code yielder} has stopped and is giving way to {@code target}. */
    public static boolean isYieldingTo(UUID yielder, UUID target, long gameTime) {
        YieldInfo info = YIELDING.get(yielder);
        if (info == null || !target.equals(info.target()) || gameTime - info.gameTime() > YIELD_TTL)
            return false;
        // Only a stationary train counts as "out of the way". If the driver
        // applies power again the right-of-way reverts to plain mutual braking.
        Train train = Create.RAILWAYS == null || Create.RAILWAYS.trains == null
                ? null : Create.RAILWAYS.trains.get(yielder);
        return train != null && Math.abs(train.speed) < 0.02;
    }

    /** True when this train is currently marked as yielding (for the HUD). */
    public static boolean isYielding(UUID trainId, long gameTime) {
        YieldInfo info = YIELDING.get(trainId);
        return info != null && gameTime - info.gameTime() <= YIELD_TTL;
    }

    private static void expireYields(long gameTime) {
        YIELDING.entrySet().removeIf(e -> gameTime - e.getValue().gameTime() > YIELD_TTL * 2);
    }

    private AtpController() {
    }

    public static void tick(Level level, Train train, boolean backwards) {
        if (level == null || level.isClientSide || train == null)
            return;
        // A crashed/derailed train has no graph, but the client still needs to
        // know: otherwise its traction loops keep humming at the wreck and the
        // HUD keeps showing "ATP 正常".
        if (train.derailed || train.graph == null) {
            publish(level, train,
                    new AtpStatus(AtpStatus.Zone.STOP, 0, 0, Float.MAX_VALUE, 0F, true),
                    false, false);
            return;
        }
        tickCounter++;
        long gameTime = level.getGameTime();
        expireYields(gameTime);
        PassingController.prune();

        // --- target-clear trace -------------------------------------------------
        // Detect the exact tick a train's target speed collapses to ~0 and say
        // who did it. This is the single most useful line for "D1 just stops for
        // no reason" reports: ATP-hold=false + zone=CLEAR means Create's own
        // navigation / vanilla signal zeroed the throttle, not our controller.
        double curTargetKmh = Math.abs(train.targetSpeed) * 72.0;
        Double prevTargetKmh = LAST_TARGET.put(train.id, curTargetKmh);
        boolean atpZeroedLast = Boolean.TRUE.equals(ATP_ZEROED_LAST_TICK.remove(train.id));
        if (CSTCConfig.debugLogging && prevTargetKmh != null
                && prevTargetKmh >= 15.0 && curTargetKmh < 1.0) {
            String head = train.name != null ? train.name.getString() : "?";
            GlobalStation dest = train.navigation == null ? null : train.navigation.destination;
            String destStr = dest == null ? "none" : dest.name + "@" + fmtDist(train.navigation.distanceToDestination);
            CSTCMod.LOGGER.warn("[TRACE] {} {} @({}) TARGET_CLEARED {}kmh -> {}kmh speed={}kmh "
                            + "cause={} atpZone={} atpHeld={} dest={} signal={} atp={}",
                    head, train.id, trainPos(train), r1(prevTargetKmh),
                    r1(curTargetKmh),
                    r1(Math.abs(train.speed) * 72),
                    atpZeroedLast ? "ATP_STOP" : "CREATE_NAV_OR_SIGNAL",
                    LATEST_STATUS.getOrDefault(train.id, AtpStatus.CLEAR).zone,
                    HELD_TARGET.containsKey(train.id), destStr, signalBlocks(train),
                    TrainModules.hasAtp(train, level));
        }

        boolean atpInstalled = TrainModules.hasAtp(train, level);
        if (!CSTCConfig.atpEnabled || !atpInstalled) {
            YIELDING.remove(train.id);
            releaseHold(train);
            publish(level, train, AtpStatus.CLEAR, false, false);
            return;
        }

        // After a forced release, stand fully down for a while. Without this
        // the very next tick re-applies the same misread block and the train
        // never actually gets the chance to move away.
        Long standby = train.id == null ? null : STANDBY_UNTIL.get(train.id);
        if (standby != null) {
            if (gameTime < standby) {
                releaseHold(train);
                publish(level, train, AtpStatus.CLEAR, false, false);
                return;
            }
            STANDBY_UNTIL.remove(train.id);
        }

        TravellingPoint leadingPoint = leadingPoint(train, backwards);
        if (leadingPoint == null || leadingPoint.edge == null)
            return;

        double currentSpeed = Math.abs(train.speed);
        // Only look at real motion. Requiring targetSpeed to be zero as well
        // was wrong: ATP itself zeroes targetSpeed every tick, so a train the
        // limiter had squeezed to a crawl never counted as stationary and kept
        // being re-limited forever (D1 symptom).
        boolean stationary = currentSpeed < 0.001;

        TrainProfile profile = TrainProfileStore.get(train.id);
        int priority = priorityOf(profile);
        double acceleration = profile != null
                ? profile.internalAcceleration()
                : train.acceleration();
        acceleration = Math.max(0.0005, acceleration);

        double brakingDist = (currentSpeed * currentSpeed) / (2 * acceleration);
        double scanDist = Math.max(
                Math.max(brakingDist * 2, CSTCConfig.slowdownDistance * 1.2),
                CSTCConfig.maxScanDistance);

        Map<TrackEdge, List<TrackObstacle>> occupancy = buildOccupancy(train.graph, train);
        ScanResult scan = scanAhead(train.graph, train, leadingPoint, occupancy, scanDist, null);
        // Graph occupancy deliberately skips derailed trains (they have no
        // graph), but their carriages are still physically on the rails. A
        // following train must brake for the wreck, not sail through it.
        scan = mergePhysicalObstacle(train, leadingPoint, scan, scanDist);

        // Runs before any early return below: a train already parked by ATP is
        // the one most in need of its throttle being handed back.
        maybeReleaseStaleHold(train, gameTime);
        enforceMaxHold(train, gameTime);

        boolean yielding = false;
        Train other = scan.other();
        double closest = scan.distance();

        // A higher-priority train may need to look past several yielding
        // opponents before it sees a real obstacle (another train or line end).
        // Re-scanning instead of simply declaring CLEAR keeps the end-of-line
        // protection intact while letting the right-of-way train proceed.
        for (int pass = 0; pass < 4 && other != null; pass++) {
            int otherPriority = priorityOf(TrainProfileStore.get(other.id));
            int cmp = Integer.compare(priority, otherPriority);
            // Deterministic tie-break: the lexicographically smaller UUID yields.
            if (cmp == 0 && train.id != null && other.id != null)
                cmp = train.id.compareTo(other.id);
            if (cmp < 0) {
                YIELDING.put(train.id, new YieldInfo(other.id, gameTime));
                yielding = true;
                if (shouldDebugLog(level, train.id)) {
                    String oname = other.name != null ? other.name.getString() : "?";
                    CSTCMod.LOGGER.info("[ATP] YIELD self={} (pri={}) -> other={} (pri={}) dist={}m",
                            train.id, priority, oname + "/" + other.id, otherPriority,
                            r1(closest));
                }
                break;
            }
            // 本车优先级高：前方慢车让路。
            // 首选让它右转进最近的侧线（PassingController 负责刷新请求，
            // NavigationMixin 在岔道处执行 steer RIGHT）；旧的停车让行仍作为兜底。
            if (train.id != null && other.id != null) {
                PassingController.requestAside(other.id, train.id);
            }
            if (train.id != null && other.id != null && isYieldingTo(other.id, train.id, gameTime)) {
                scan = scanAhead(train.graph, train, leadingPoint, occupancy, scanDist, other.id);
                other = scan.other();
                closest = scan.distance();
                continue;
            }
            break;
        }
        if (other == null && !yielding)
            YIELDING.remove(train.id);

        boolean aside = PassingController.shouldPullAside(train.id);

        // A terminus is frequently also the scheduled station. Hard-stopping
        // 5 blocks short of the buffer would leave the train before the
        // platform and the timetable would never complete, so let Create's own
        // navigation stop there when a destination is right at the line end.
        GlobalStation destination = train.navigation == null ? null : train.navigation.destination;
        double destinationDistance = destination == null ? -1
                : Math.max(0, train.navigation.distanceToDestination);
        if (other == null && destinationDistance >= 0 && destinationDistance <= closest + 12.0) {
            releaseHold(train);
            publish(level, train, AtpStatus.CLEAR, yielding, aside);
            return;
        }
        boolean lineEnd = other == null;

        if (closest >= scanDist || closest == Double.MAX_VALUE) {
            releaseHold(train);
            publish(level, train, AtpStatus.CLEAR, yielding, aside);
            return;
        }

        if (stationary && !yielding) {
            publish(level, train, AtpStatus.CLEAR, false, aside);
            return;
        }

        if (closest <= CSTCConfig.finalStopDistance) {
            // A train pulling into a siding must not be force-stopped by ATP on
            // the through track; it needs to keep rolling into the right branch.
            // Line-end protection brakes, but never teleports the train to a
            // standstill - the driver / Create navigation still needs to creep
            // the last few blocks into the platform.
            //
            // A train that is still moving ahead is followed, not treated as a
            // wall. Hard-stopping on a rolling train used to strand trains whose
            // only "obstacle" was a predecessor that was already pulling away.
            boolean obstacleRolling = other != null && Math.abs(other.speed) > 0.05;
            if (shouldDebugLog(level, train.id)) {
                String oname = other == null ? "LINE_END"
                        : (other.name != null ? other.name.getString() : "?") + "/" + other.id;
                CSTCMod.LOGGER.info("[ATP] STOP {} obstacle={} dist={}m obstSpeed={}kmh "
                                + "sameGraph={} rolling={} lineEnd={} aside={}",
                        train.id, oname, r1(closest),
                        other == null ? "n/a" : r2(Math.abs(other.speed) * 72),
                        other != null && other.graph == train.graph, obstacleRolling, lineEnd, aside);
            }
            if (!aside && !lineEnd && !obstacleRolling) {
                if (train.id != null) {
                    HELD_SINCE.putIfAbsent(train.id, gameTime);
                    if (!HELD_TARGET.containsKey(train.id))
                        HELD_TARGET.put(train.id, (double) train.targetSpeed);
                }
                train.speed = 0;
                train.targetSpeed = 0;
                if (train.id != null)
                    ATP_ZEROED_LAST_TICK.put(train.id, true);
                recordHold(train, other, gameTime);
            }
            publish(level, train,
                    new AtpStatus(AtpStatus.Zone.STOP, closest, 0, maxSpeedKmh(train), train.derailed), yielding, aside);
            return;
        }

        double available = Math.max(0, closest - CSTCConfig.finalStopDistance);
        double maxSafeSpeed = Math.sqrt(2 * acceleration * available * CSTCConfig.safetyFactor);
        double sign = Math.signum(train.speed == 0 ? (backwards ? -1 : 1) : train.speed);

        AtpStatus.Zone zone = closest <= CSTCConfig.emergencyDistance
                ? AtpStatus.Zone.EMERGENCY
                : AtpStatus.Zone.SLOWDOWN;

        if (currentSpeed > maxSafeSpeed && !aside) {
            // Clamp only the ACTUAL speed. Never writes targetSpeed: Create
            // drives acceleration from targetSpeed every tick, so overwriting
            // it here permanently destroys the driver's throttle intent and
            // leaves the train creeping at ~0 forever with no way to recover.
            train.speed = sign * maxSafeSpeed;
            if (shouldDebugLog(level, train.id)) {
                String oname = other == null ? "LINE_END"
                        : (other.name != null ? other.name.getString() : "?") + "/" + other.id;
                CSTCMod.LOGGER.info("[ATP] train={} obstacle={} distance={}m safeSpeed={} km/h "
                                + "yielding={} aside={} pri={}/{}",
                        train.id, oname, r2(closest),
                        r1(maxSafeSpeed * 72), yielding, aside,
                        priority, other == null ? -1 : priorityOf(TrainProfileStore.get(other.id)));
            }
        }

        publish(level, train,
                new AtpStatus(zone, closest, (float) (maxSafeSpeed * 72), maxSpeedKmh(train), train.derailed), yielding, aside);
    }

    /**
     * Whether this train may emit one debug line now. Uses game time so the
     * rate stays constant no matter how many mixins call tick() per tick.
     * Also guards the logger level so a disabled INFO appender skips all of
     * the string building below.
     */
    private static boolean shouldDebugLog(Level level, UUID trainId) {
        if (!CSTCConfig.debugLogging || !CSTCMod.LOGGER.isInfoEnabled())
            return false;
        long now = level == null ? 0L : level.getGameTime();
        if (trainId == null)
            return true;
        Long last = LAST_DEBUG_LOG_TICK.get(trainId);
        if (last != null && now - last < DEBUG_LOG_INTERVAL_TICKS)
            return false;
        LAST_DEBUG_LOG_TICK.put(trainId, now);
        return true;
    }

    /** Round to one decimal without String.format allocation on debug paths. */
    private static double r1(double value) {
        return Math.round(value * 10.0) / 10.0;
    }

    /** Round to two decimals for the closer STOP diagnostics. */
    private static double r2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    private static int priorityOf(TrainProfile profile) {
        return profile == null ? TrainProfile.DEFAULT_PRIORITY : profile.priority;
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

    private static Map<TrackEdge, List<TrackObstacle>> buildOccupancy(TrackGraph graph, Train self) {
        Map<TrackEdge, List<TrackObstacle>> occupancy = new HashMap<>();
        if (Create.RAILWAYS == null || Create.RAILWAYS.trains == null)
            return occupancy;
        for (Train other : Create.RAILWAYS.trains.values()) {
            if (other == self || other.graph != graph || other.derailed || other.carriages == null)
                continue;
            if (isIgnored(self.id, other.id))
                continue;
            for (Carriage carriage : other.carriages) {
                addPoint(occupancy, carriage.getLeadingPoint(), other);
                addPoint(occupancy, carriage.getTrailingPoint(), other);
            }
        }
        return occupancy;
    }

    /**
     * Graph occupancy cannot see derailed trains: Create clears their graph on
     * crash, so buildOccupancy() skips them entirely. Their carriage entities
     * are still sitting on/near the rails, though, and hitting that wreck is
     * exactly what a following train must avoid. Add a conservative physical
     * proximity check for those cases.
     */
    private static ScanResult mergePhysicalObstacle(Train self, TravellingPoint leading,
                                                    ScanResult graphScan, double scanDist) {
        if (Create.RAILWAYS == null || Create.RAILWAYS.trains == null || self.graph == null)
            return graphScan;
        Vec3 selfPos = leading.getPosition(self.graph);
        if (selfPos == null)
            return graphScan;
        Vec3 dir = travelDirection(self, leading, selfPos);

        double closest = graphScan.distance();
        Train owner = graphScan.other();
        for (Train other : Create.RAILWAYS.trains.values()) {
            if (other == self || other.carriages == null)
                continue;
            // Live trains on the same graph are already handled by scanAhead.
            // Only derailed/off-graph wrecks need this fallback.
            if (!other.derailed && other.graph == self.graph)
                continue;
            for (Carriage carriage : other.carriages) {
                var entity = carriage.anyAvailableEntity();
                if (entity == null)
                    continue;
                Vec3 p = entity.position();
                if (p == null || Math.abs(p.y - selfPos.y) > 12)
                    continue;
                double dx = p.x - selfPos.x;
                double dz = p.z - selfPos.z;
                double horizontal = Math.hypot(dx, dz);
                if (horizontal > scanDist || horizontal < 0.5)
                    continue;
                // Anything within 12 blocks counts regardless of orientation:
                // a wreck can lie sideways across the rails.
                if (dir != null && horizontal > 12 && (dx * dir.x + dz * dir.z) / horizontal < -0.2)
                    continue;
                if (horizontal < closest) {
                    closest = horizontal;
                    owner = other;
                }
            }
        }
        return closest < graphScan.distance() ? new ScanResult(closest, owner) : graphScan;
    }

    /** Forward unit vector of the leading point, used by the wreck fallback. */
    private static Vec3 travelDirection(Train train, TravellingPoint leading, Vec3 selfPos) {
        try {
            TravellingPoint probe = new TravellingPoint();
            probe.node1 = leading.node1;
            probe.node2 = leading.node2;
            probe.edge = leading.edge;
            probe.position = leading.position;
            TravellingPoint.ITrackSelector selector = train.navigation != null
                    ? train.navigation.controlSignalScout()
                    : (g, pairs) -> pairs.getSecond().get(0);
            probe.travel(train.graph, 0.1, selector,
                    probe.ignoreEdgePoints(), probe.ignoreTurns());
            Vec3 next = probe.getPosition(train.graph);
            if (next != null) {
                Vec3 d = next.subtract(selfPos);
                if (d.lengthSqr() > 1e-6)
                    return d.normalize();
            }
        } catch (Throwable ignored) {
            // A failed direction probe only disables the "ahead" filter; the
            // very-close wreck case still works.
        }
        return null;
    }

    /** True while {@code self} has decided to look past {@code obstacle}. */
    private static boolean isIgnored(UUID self, UUID obstacle) {
        if (self == null || obstacle == null)
            return false;
        Map<UUID, Long> map = IGNORED.get(self);
        if (map == null)
            return false;
        Long until = map.get(obstacle);
        if (until == null)
            return false;
        if (tickCounter >= until) {
            map.remove(obstacle);
            return false;
        }
        return true;
    }

    private static void ignore(UUID self, UUID obstacle) {
        if (self == null || obstacle == null)
            return;
        IGNORED.computeIfAbsent(self, k -> new HashMap<>()).put(obstacle, tickCounter + IGNORE_TTL);
    }

    /**
     * Restores the target speed ATP had zeroed. Safe to call repeatedly.
     */
    private static void releaseHold(Train train) {
        if (train == null || train.id == null)
            return;
        Double held = HELD_TARGET.remove(train.id);
        if (held != null && Math.abs(held) > 0.001)
            train.targetSpeed = held;
        HELD_SINCE.remove(train.id);
        HOLDS.remove(train.id);
    }

    /**
     * Remembers which obstacle a train is being held against, and since when.
     * Recording only - release lives in {@link #maybeReleaseStaleHold} so it also
     * runs on ticks where the train is already standing still.
     */
    private static void recordHold(Train self, Train obstacle, long gameTime) {
        if (self.id == null)
            return;
        if (obstacle == null || obstacle.id == null) {
            HOLDS.remove(self.id);
            return;
        }
        HoldState state = HOLDS.get(self.id);
        if (state == null || !obstacle.id.equals(state.obstacle()))
            HOLDS.put(self.id, new HoldState(obstacle.id, gameTime));
    }

    /**
     * Hands the throttle back only when the obstacle is genuinely gone or has
     * started moving again.
     *
     * <p>PREVIOUS BUG: this used to ignore any obstacle that stayed still for
     * {@code atpHoldReleaseTicks} (2 s), assuming a stationary train was a
     "false occupancy". That is exactly wrong for a REAL train stopped ahead:
     * G1 was repeatedly released from stationary G3, accelerated, and rear-ended
     * it every 2.5 s. A stationary obstacle is normal and must be followed, not
     * ignored. Only a moving-away or missing obstacle justifies a release.
     */
    private static void maybeReleaseStaleHold(Train self, long gameTime) {
        if (self.id == null)
            return;
        HoldState state = HOLDS.get(self.id);
        if (state == null)
            return;
        if (gameTime - state.since() < CSTCConfig.atpHoldReleaseTicks)
            return;

        Train obstacle = Create.RAILWAYS == null || Create.RAILWAYS.trains == null
                ? null : Create.RAILWAYS.trains.get(state.obstacle());
        boolean gone = obstacle == null || obstacle.derailed || obstacle.carriages == null
                || obstacle.graph != self.graph;
        boolean moving = obstacle != null && Math.abs(obstacle.speed) >= 0.02;

        if (gone || moving) {
            // Create NEVER restores a targetSpeed that ATP zeroed, so the
            // throttle must be handed back explicitly, otherwise the train
            // stays parked forever after the block actually clears.
            releaseHold(self);
            HOLDS.remove(self.id);
            if (CSTCConfig.debugLogging)
                CSTCMod.LOGGER.info("[ATP] released {} from obstacle {} ({})",
                        self.id, state.obstacle(), moving ? "moving away" : "gone");
        }
        // Otherwise: obstacle is real and stationary -> KEEP the hold. Do not
        // ignore it and do not release. Following a stopped train is correct.
    }

    /**
     * Last-resort escape hatch for a genuinely broken hold (obstacle id keeps
     * changing, no train behind the id, etc.).
     *
     * <p>PREVIOUS BUG: this blindly released after {@code atpMaxHoldTicks} and
     * then ignored EVERY train on the graph. When a real train was stopped
     * ahead, that turned ATP off and caused a rear-end collision. Now it only
     * fires when the recorded obstacle no longer exists as a live train on the
     * same graph; a real stationary obstacle is never force-released.
     */
    private static void enforceMaxHold(Train train, long gameTime) {
        if (train.id == null || CSTCConfig.atpMaxHoldTicks <= 0)
            return;
        Long since = HELD_SINCE.get(train.id);
        if (since == null || gameTime - since < CSTCConfig.atpMaxHoldTicks)
            return;

        HoldState state = HOLDS.get(train.id);
        UUID obstacleId = state == null ? null : state.obstacle();
        Train obstacle = obstacleId == null || Create.RAILWAYS == null
                || Create.RAILWAYS.trains == null ? null : Create.RAILWAYS.trains.get(obstacleId);
        boolean obstacleAlive = obstacle != null && !obstacle.derailed
                && obstacle.graph == train.graph && obstacle.carriages != null;

        if (obstacleAlive) {
            // Real train still stopped ahead: keep holding. Never release this.
            return;
        }

        releaseHold(train);
        HOLDS.remove(train.id);
        HELD_SINCE.remove(train.id);
        // Only a brief stand-down so the freshly restored throttle can take
        // effect; do NOT ignore other trains - that disabled real protection.
        STANDBY_UNTIL.put(train.id, gameTime + 20);
        if (CSTCConfig.debugLogging)
            CSTCMod.LOGGER.info("[ATP] force-released {} - obstacle {} no longer live",
                    train.id, obstacleId);
    }

    private static void addPoint(Map<TrackEdge, List<TrackObstacle>> map, TravellingPoint point, Train owner) {
        if (point == null || point.edge == null)
            return;
        map.computeIfAbsent(point.edge, key -> new ArrayList<>())
                .add(new TrackObstacle(point, owner));
    }

    /** Walk the track graph edge by edge instead of stepping every block. */
    private static ScanResult scanAhead(TrackGraph graph, Train train, TravellingPoint leading,
                                        Map<TrackEdge, List<TrackObstacle>> occupancy, double scanDist,
                                        UUID ignoreTrainId) {
        TravellingPoint scout = new TravellingPoint();
        scout.node1 = leading.node1;
        scout.node2 = leading.node2;
        scout.edge = leading.edge;
        scout.position = leading.position;

        double closest = Double.MAX_VALUE;
        Train closestOwner = null;
        double travelled = 0;
        // Which way the head faces is a property of the train, not of each edge.
        // Resolving it once also fixes the buffer-stop case: a 0.1 travel() probe
        // cannot move there and used to be read as "toward node1", which made the
        // scan walk backwards and miss the line end right in front of the train.
        double sign = TrackDirection.forwardSign(train, leading);
        TravellingPoint.ITrackSelector selector = train.navigation != null
                ? train.navigation.controlSignalScout()
                : (g, pairs) -> pairs.getSecond().get(0);

        int edgesVisited = 0;
        int obstaclesSeen = 0;

        for (int i = 0; i < 64 && travelled <= scanDist; i++) {
            TrackEdge currentEdge = scout.edge;
            if (currentEdge == null)
                break;
            edgesVisited++;

            var n1 = scout.node1;
            var n2 = scout.node2;
            boolean towardsNode2 = sign > 0;

            double length = currentEdge.getLength();
            double toEnd = towardsNode2 ? (length - scout.position) : scout.position;

            List<TrackObstacle> obstacles = occupancy.get(currentEdge);
            if (obstacles != null)
                obstaclesSeen += obstacles.size();
            if (obstacles != null) {
                for (TrackObstacle obstacle : obstacles) {
                    if (ignoreTrainId != null && ignoreTrainId.equals(obstacle.owner().id))
                        continue;
                    TravellingPoint point = obstacle.point();
                    double d = -1;
                    if (towardsNode2) {
                        if (point.position > scout.position + 0.1)
                            d = point.position - scout.position;
                    } else {
                        if (point.position < scout.position - 0.1)
                            d = scout.position - point.position;
                    }
                    if (d > 0 && travelled + d < closest) {
                        closest = travelled + d;
                        closestOwner = obstacle.owner();
                    }
                }
            }
            if (closest < Double.MAX_VALUE)
                break;

            // End of line is a hard obstacle as well. If the node ahead has no
            // further travelable edge, the train must brake for it just like a
            // train ahead. Without this, ATP only ever reacts to other trains.
            TrackNode aheadNode = towardsNode2 ? n2 : n1;
            if (CSTCConfig.atpBrakeForLineEnd
                    && !hasContinuation(graph, currentEdge, aheadNode)) {
                SCAN_DIAG.put(train.id, "lineEnd edges=" + edgesVisited + " obs=" + obstaclesSeen
                        + " trav=" + fmtDist(travelled));
                return new ScanResult(travelled + Math.max(0, toEnd), null);
            }

            double moved = scout.travel(graph, sign > 0 ? toEnd + 0.1 : -(toEnd + 0.1),
                    selector, scout.ignoreEdgePoints(), scout.ignoreTurns());
            if (Math.abs(moved) < 0.001)
                break;
            travelled += Math.abs(moved);
        }
        SCAN_DIAG.put(train.id, "edges=" + edgesVisited + " obs=" + obstaclesSeen
                + " trav=" + fmtDist(travelled));
        return closest < Double.MAX_VALUE ? new ScanResult(closest, closestOwner) : CLEAR_SCAN;
    }

    /** True when a node offers at least one further edge the train can travel onto. */
    private static boolean hasContinuation(TrackGraph graph, TrackEdge cameFrom, TrackNode node) {
        if (node == null)
            return false;
        Map<TrackNode, TrackEdge> connections = graph.getConnectionsFrom(node);
        if (connections == null || connections.isEmpty())
            return false;
        for (Map.Entry<TrackNode, TrackEdge> entry : connections.entrySet()) {
            TrackEdge next = entry.getValue();
            if (next == cameFrom)
                continue;
            if (cameFrom.canTravelTo(next))
                return true;
        }
        return false;
    }

    private static void publish(Level level, Train train, AtpStatus status,
                                boolean yielding, boolean passingAside) {
        if (!(level instanceof ServerLevel serverLevel))
            return;
        if (shouldDebugLog(level, train.id)) {
            String head = train.name != null ? train.name.getString() : "?";
            GlobalStation dest = train.navigation == null ? null : train.navigation.destination;
            String destStr = dest == null ? "none" : dest.name + "@" + AtpController.fmtDist(train.navigation.distanceToDestination);
            CSTCMod.LOGGER.info("[ATP] {} {} zone={} dist={} limit={} speed={}kmh target={}kmh dest={} yield={} aside={} held={} atp={} scan={} sched={}",
                    head, train.id, status.zone,
                    AtpController.fmtDist(status.distance),
                    AtpController.fmtLimit(status.limitKmh),
                    r1(Math.abs(train.speed) * 72),
                    r1(Math.abs(train.targetSpeed) * 72),
                    destStr, yielding, passingAside, HELD_TARGET.containsKey(train.id),
                    TrainModules.hasAtp(train, level),
                    SCAN_DIAG.getOrDefault(train.id, "-"), describeSchedule(train));
        }
        LATEST_STATUS.put(train.id, status);
        long now = level.getGameTime();
        Long last = LAST_STATUS_SEND.get(train.id);
        // A crash status must go out immediately; the normal 5-tick throttle
        // would otherwise leave the client hearing traction loops at the wreck.
        // Use game time, not tickCounter: tick() is invoked from several mixins,
        // so tickCounter could fire packets up to 3x more often than intended.
        if (!status.derailed && last != null && now - last < 5)
            return;
        LAST_STATUS_SEND.put(train.id, now);

        TravellingPoint point = leadingPoint(train, train.currentlyBackwards);
        Vec3 pos = point == null || train.graph == null ? null : point.getPosition(train.graph);
        if (pos == null && train.carriages != null && !train.carriages.isEmpty()) {
            var entity = train.carriages.get(0).anyAvailableEntity();
            if (entity != null)
                pos = entity.position();
        }
        if (pos == null)
            return;

        float maxSpeed = status.maxSpeedKmh < Float.MAX_VALUE
                ? status.maxSpeedKmh : maxSpeedKmh(train);
        // The client's Create Train mirror has speed == 0 (server-authoritative),
        // so displays/HUD must read the speed we send from the real server train.
        float liveSpeedKmh = (float) Math.abs(train.speed) * 72F;
        // Crash state rides in the high zone bit (see ClientboundAtpPacket).
        int zoneCode = status.zone.ordinal() + (status.derailed ? AtpStatus.Zone.values().length : 0);
        ClientboundAtpPacket packet = new ClientboundAtpPacket(
                train.id, status.limitKmh, maxSpeed,
                (float) Math.min(status.distance, 999.0), zoneCode, liveSpeedKmh);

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
        // Computed server-side: the client Train mirror has no TrackGraph, so
        // asking it for track distances always returns -1 ("JCT --").
        float junctionDistance = TrackPathInfo.distanceToNextJunction(train);
        ClientboundTrainExtrasPacket extras = new ClientboundTrainExtrasPacket(
                train.id,
                TrainModules.hasAtp(train, level),
                profile == null ? 0 : profile.runSound.ordinal(),
                profile == null ? 0 : profile.startSound.ordinal(),
                profile == null ? "" : profile.customSoundId,
                stationName, stationDistance, alert, junctionDistance,
                priorityOf(profile), yielding, passingAside);

        for (ServerPlayer player : serverLevel.players()) {
            // Must cover the whole audible band (TrainAudioTicker FAR_DIST is
            // 130 m), otherwise a train approaching from beyond 96 m has no
            // authoritative speed and the audio pitch ramps up from zero.
            if (player.distanceToSqr(pos) < 160.0 * 160.0) {
                PacketDistributor.sendToPlayer(player, packet);
                PacketDistributor.sendToPlayer(player, extras);
            }
        }
    }
}
