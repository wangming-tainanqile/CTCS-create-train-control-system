package com.cstc.train;

import com.cstc.CSTCMod;
import com.cstc.util.DebugLog;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Train;
import net.minecraft.server.MinecraftServer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction.AxisDirection;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Writes a {@code [DISPATCH]} verdict into the log whenever a train's dispatch
 * situation changes, plus one full dump shortly after the world loads.
 *
 * <p>Every "the train just won't move" report has the same visible symptom and
 * half a dozen possible causes hidden inside Create. This watcher records the
 * hidden fields (conductor flags, schedule runtime state, path finding status,
 * track graph presence) so the cause is visible in the log without the player
 * having to poke the train or screenshot a tooltip.
 */
@EventBusSubscriber(modid = CSTCMod.MODID, bus = EventBusSubscriber.Bus.GAME)
public final class DispatchWatcher {

    /** Ticks after world start before the first full dump (5 s). */
    private static final int FIRST_DUMP_TICKS = 100;
    /** How often the dump is repeated. 200 ticks = 10 s. */
    private static final int REPEAT_TICKS = 200;
    /**
     * Ticks after world start before dead train records are swept (20 s). Waits
     * that long so every train, including ones whose chunks load late, has had a
     * chance to restore its carriages.
     */
    private static final int PURGE_TICKS = 400;

    private static int ticks;
    private static boolean purgeDone;
    private static boolean reviveDone;
    private static final Map<UUID, String> LAST_VERDICT = new HashMap<>();

    private DispatchWatcher() {
    }

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        ticks = 0;
        purgeDone = false;
        reviveDone = false;
        LAST_VERDICT.clear();
    }

    @SubscribeEvent
    public static void onTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (server.getTickCount() % 20 != 0)
            return; // cheap gate: this handler only acts once per second
        ticks += 20;

        // Dead-train purging is deliberately NOT automatic. A NO_GRAPH record is
        // not proof that the player wants the train gone - it may simply be a
        // detached carriage they intend to reassemble. Purging here silently
        // deletes their train from the save, so it is only available through an
        // explicit command. Keep the timer fields inert to avoid re-introducing
        // this by accident.
        // if (!purgeDone && ticks >= PURGE_TICKS) { ... TrainPurge.purgeDead(...) }

        // ONE-TIME migration of the three ghost trains COMPLETED and verified on
        // 2026-12-01 (all der=0, parked on the long rail near the player). The
        // automatic call is permanently disabled now - re-running it every world
        // start would yank the trains back to fixed positions if the player has
        // since driven them elsewhere. Manual /ctcs fix revive remains available.
        // if (!reviveDone && ticks >= 60) { ... autoRevive(server) ... }
        reviveDone = true;

        if (!DebugLog.enabled())
            return;
        if (ticks < FIRST_DUMP_TICKS || (ticks - FIRST_DUMP_TICKS) % REPEAT_TICKS != 0)
            return;
        if (Create.RAILWAYS == null || Create.RAILWAYS.trains == null || Create.RAILWAYS.trains.isEmpty())
            return;

        Level level = server.overworld();
        boolean first = ticks == FIRST_DUMP_TICKS;
        for (Train train : Create.RAILWAYS.trains.values()) {
            String verdict = DispatchDiagnostics.verdict(train, level);
            String previous = LAST_VERDICT.put(train.id, verdict);
            // Full dump once, then only when the verdict changes: a parked train
            // spamming the same line every 10 s would bury the useful entries.
            if (first || !verdict.equals(previous)) {
                String line = DispatchDiagnostics.line(train, level);
                // A routing failure is the one verdict where "how far can it see"
                // matters, because Create gives no reason at all for a null path.
                if (train.status != null && train.status.navigation)
                    line += " " + DispatchDiagnostics.reachability(train)
                            + " " + DispatchDiagnostics.destinationProbe(train);
                CSTCMod.LOGGER.info("[DISPATCH] {}", line);
                DebugLog.mark();
            }
        }
        LAST_VERDICT.keySet().removeIf(id -> !Create.RAILWAYS.trains.containsKey(id));
    }

    /** One-time migration of the three derailed ghost trains onto clear rails. */
    private static void autoRevive(MinecraftServer server) {
        if (Create.RAILWAYS == null || Create.RAILWAYS.trains == null)
            return;
        // Target coordinates are REAL world coordinates (TrackNodeLocation divides
        // saved Pos by 2). A 560m clear stretch of y=95 track runs from x10096 to
        // x10656 at z~10220. Space the three trains 130m apart so each has enough
        // rail to lay out without stress derail: 5-6 car trains need ~100-120m.
        String[][] targets = {
                {"9a39ab85", "10220", "95", "10220"},
                {"4300c875", "10350", "95", "10220"},
                {"4df9afc4", "10480", "95", "10220"},
        };
        for (String[] tgt : targets) {
            Train found = null;
            for (Train t : Create.RAILWAYS.trains.values())
                if (t.id.toString().replace("-", "").startsWith(tgt[0])) { found = t; break; }
            if (found == null) { CSTCMod.LOGGER.warn("[REVIVE] {} not found", tgt[0]); continue; }
            String name = found.name != null ? found.name.getString() : tgt[0];
            // Re-run for all three targets even if not derailed: some carry stale
            // hand-edited wheel-point NBT from earlier attempts, so re-anchor them
            // with Create's own traversal math regardless of the derailed flag.
            BlockPos pos = new BlockPos(Integer.parseInt(tgt[1]), Integer.parseInt(tgt[2]), Integer.parseInt(tgt[3]));
            var result = TrainReviver.revive(found, server.overworld(), pos, AxisDirection.NEGATIVE);
            CSTCMod.LOGGER.info("[REVIVE] {} -> {}: {}", name, pos.toShortString(), result.message());
        }
    }
}
