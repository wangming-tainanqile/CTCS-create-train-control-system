package com.cstc.train;

import com.cstc.CSTCMod;
import com.cstc.config.CSTCConfig;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Train;
import net.minecraft.server.MinecraftServer;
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
    private static final Map<UUID, String> LAST_VERDICT = new HashMap<>();

    private DispatchWatcher() {
    }

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        ticks = 0;
        purgeDone = false;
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

        if (!CSTCConfig.debugLogging)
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
            }
        }
        LAST_VERDICT.keySet().removeIf(id -> !Create.RAILWAYS.trains.containsKey(id));
    }
}
