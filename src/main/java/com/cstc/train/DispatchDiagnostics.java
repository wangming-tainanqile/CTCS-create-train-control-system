package com.cstc.train;

import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.station.GlobalStation;
import net.minecraft.world.level.Level;

/**
 * One place that answers "why is this train not moving".
 *
 * <p>Create 6 refuses to dispatch a scheduled train for several reasons that are
 * all invisible from the outside: the schedule runtime can be paused/completed,
 * the train can have lost its track graph, the destination instruction can fail
 * to find a conductor, and path finding can return null without touching the
 * train's speed. In every one of those cases the train simply sits there with
 * {@code speed = 0, destination = null}, which looks identical to an ATP hold.
 *
 * <p>This class turns those hidden booleans into a short verdict string, used by
 * {@code /ctcs fix} and by the periodic {@code [DISPATCH]} log line, so a parked
 * train can be diagnosed from the log alone.
 */
public final class DispatchDiagnostics {

    private DispatchDiagnostics() {
    }

    /** Short Chinese verdict: the single most likely reason the train is standing. */
    public static String verdict(Train train, Level level) {
        if (train == null)
            return "无列车";
        try {
            if (train.graph == null)
                return "无轨道图（车体已脱离轨道，需重新组装）";
            if (train.derailed)
                return "脱轨";
            if (train.runtime == null)
                return "无时刻表";
            if (train.runtime.getSchedule() == null)
                return "未装时刻表";

            GlobalStation dest = train.navigation == null ? null : train.navigation.destination;
            boolean conductor = hasAnyConductor(train);
            boolean atp = TrainModules.hasAtp(train, level);

            if (train.runtime.paused)
                return "时刻表暂停（暂停键或手动驾驶后未恢复）";
            if (train.runtime.completed)
                return "时刻表已跑完（非循环，需重新派车）";
            if (!conductor && !atp)
                return "缺少列车长（烈焰人列车长/带帽座位），Create 拒绝发车";
            if (train.status != null && train.status.navigation)
                return "找不到路线（目的地站点不匹配或轨道不连通）";
            if (train.status != null && train.status.track)
                return "轨道问题（末端/断轨/耦合应力）";
            if (dest == null && train.runtime.state == com.simibubi.create.content.trains.schedule.ScheduleRuntime.State.PRE_TRANSIT)
                return "待发车但未派出（条件未满足或寻路失败）";
            if (dest != null)
                return "已派出，前往 " + dest.name;
            return "空闲";
        } catch (Throwable t) {
            return "诊断异常:" + t.getClass().getSimpleName();
        }
    }

    /** Compact machine-readable line for the {@code [DISPATCH]} log. */
    public static String line(Train train, Level level) {
        if (train == null)
            return "-";
        try {
            String name = train.name != null ? train.name.getString() : "?";
            String graph = train.graph == null ? "NO_GRAPH"
                    : Create.RAILWAYS != null && Create.RAILWAYS.trackNetworks != null
                    ? shortId(Create.RAILWAYS.trackNetworks.entrySet().stream()
                        .filter(e -> e.getValue() == train.graph).map(e -> e.getKey())
                        .findFirst().orElse(null))
                    : "?";
            var rt = train.runtime;
            String sched = rt == null ? "no-rt"
                    : (rt.getSchedule() == null ? "no-sched" : "n" + rt.getSchedule().entries.size())
                      + "/" + rt.state + "/e" + rt.currentEntry
                      + (rt.paused ? "/PAUSED" : "") + (rt.completed ? "/DONE" : "");
            GlobalStation dest = train.navigation == null ? null : train.navigation.destination;
            String destStr = dest == null ? "none" : dest.name + "@"
                    + AtpController.fmtDist(train.navigation.distanceToDestination);
            GlobalStation here = train.getCurrentStation();
            String status = train.status == null ? "?"
                    : "cond=" + train.status.conductor
                      + " nav=" + train.status.navigation
                      + " track=" + train.status.track;
            return name + " " + shortId(train.id) + " graph=" + graph
                    + " " + status
                    + " sched=" + sched
                    + " dest=" + destStr
                    + " at=" + (here == null ? "-" : here.name)
                    + " cond(f/b)=" + hasForwardConductor(train) + "/" + hasBackwardConductor(train)
                    + " spd=" + String.format("%.2f", Math.abs(train.speed) * 72)
                    + " tgt=" + String.format("%.1f", Math.abs(train.targetSpeed) * 72)
                    + " atp=" + TrainModules.hasAtp(train, level)
                    + " types=" + pathTypes(train)
                    + " turn=" + (com.cstc.config.CSTCConfig.relaxPathTurns
                        ? String.format("%.2f", com.cstc.config.CSTCConfig.pathTurnThreshold) : "0.875")
                    + " edge=" + currentEdgeMaterial(train)
                    + " => " + verdict(train, level);
        } catch (Throwable t) {
            return "diag-error:" + t.getClass().getSimpleName();
        }
    }

    /** Whether path finding was widened to every track type (see BogeyPathfindingMixin). */
    private static String pathTypes(Train train) {
        return com.cstc.config.CSTCConfig.allowAllTrackTypes ? "ALL" : "vanilla";
    }

    /** Material of the edge under the leading bogey, so "stuck on what" is visible. */
    private static String currentEdgeMaterial(Train train) {
        try {
            if (train.carriages.isEmpty())
                return "-";
            var point = train.carriages.get(0).getLeadingPoint();
            if (point == null || point.edge == null)
                return "-";
            return point.edge.getTrackMaterial().resourceName();
        } catch (Throwable t) {
            return "err";
        }
    }

    /**
     * How far the train can actually path: asks Create's own path finder for the
     * nearest reachable station in its graph.
     *
     * <p>Create aborts a search for many silent reasons - an edge whose track type
     * the bogey cannot use, a junction whose turn exceeds the 7/8 dot-product
     * limit in {@code TrackEdge.canTravelTo}, or a one-way track point. In every
     * case {@code findPathTo} just returns null, so the schedule reports "no path"
     * and the train never leaves. Reporting the nearest station it CAN reach shows
     * at a glance whether the blockage is right in front of the train or far down
     * the line.
     */
    public static String reachability(Train train) {
        try {
            if (train == null || train.graph == null || train.navigation == null)
                return "reach=-";
            var stations = new java.util.ArrayList<GlobalStation>(
                    train.graph.getPoints(com.simibubi.create.content.trains.graph.EdgePointType.STATION));
            if (stations.isEmpty())
                return "reach=0/0";
            var path = train.navigation.findPathTo(stations, Double.MAX_VALUE);
            if (path == null)
                return "reach=NONE/" + stations.size();
            return "reach=" + path.destination.name + "@"
                    + String.format("%.0f", Math.abs(path.distance)) + "/" + stations.size();
        } catch (Throwable t) {
            return "reach=err:" + t.getClass().getSimpleName();
        }
    }

    /**
     * Resolves the schedule entry the train is currently trying to start and asks
     * Create's path finder for exactly that destination.
     *
     * <p>The bulk {@link #reachability(Train)} probe only reports the nearest
     * station, which is useless for "this one station is unreachable". This one
     * separates the two silent failures: no station matches the entry's name at
     * all, versus a matching station that path finding cannot route to.
     */
    public static String destinationProbe(Train train) {
        try {
            if (train == null || train.graph == null || train.navigation == null)
                return "probe=-";
            var rt = train.runtime;
            if (rt == null || rt.getSchedule() == null)
                return "probe=no-sched";
            var entries = rt.getSchedule().entries;
            if (rt.currentEntry < 0 || rt.currentEntry >= entries.size())
                return "probe=entry-out-of-range(" + rt.currentEntry + "/" + entries.size() + ")";

            String filter = null;
            java.util.regex.Pattern pattern = null;
            var instruction = entries.get(rt.currentEntry).instruction;
            if (instruction instanceof com.simibubi.create.content.trains.schedule.destination.DestinationInstruction di) {
                filter = di.getFilter();
                // 6.0.10 returns the glob expanded to a regex string.
                pattern = java.util.regex.Pattern.compile(di.getFilterForRegex());
            }
            if (filter == null || pattern == null)
                return "probe=not-a-destination-entry";

            var matches = new java.util.ArrayList<GlobalStation>();
            for (GlobalStation station : train.graph.getPoints(
                    com.simibubi.create.content.trains.graph.EdgePointType.STATION)) {
                if (station != null && station.name != null && pattern.matcher(station.name).matches())
                    matches.add(station);
            }
            if (matches.isEmpty())
                return "probe=NO_STATION_MATCHES filter=" + filter;

            var path = train.navigation.findPathTo(matches, Double.MAX_VALUE);
            if (path == null)
                return "probe=NO_PATH filter=" + filter + " matches=" + matches.size();
            return "probe=OK filter=" + filter + " -> " + path.destination.name + "@"
                    + String.format("%.0f", Math.abs(path.distance))
                    + " behind=" + (path.distance < 0);
        } catch (Throwable t) {
            return "probe=err:" + t.getClass().getSimpleName();
        }
    }

    public static boolean hasAnyConductor(Train train) {        return hasForwardConductor(train) || hasBackwardConductor(train);
    }

    /** Wrapped: a linkage failure inside Create must not break diagnostics. */
    public static boolean hasForwardConductor(Train train) {
        try {
            return train.hasForwardConductor();
        } catch (Throwable t) {
            return false;
        }
    }

    public static boolean hasBackwardConductor(Train train) {
        try {
            return train.hasBackwardConductor();
        } catch (Throwable t) {
            return false;
        }
    }

    private static String shortId(Object id) {
        if (id == null)
            return "-";
        String s = id.toString();
        return s.length() > 8 ? s.substring(0, 8) : s;
    }
}
