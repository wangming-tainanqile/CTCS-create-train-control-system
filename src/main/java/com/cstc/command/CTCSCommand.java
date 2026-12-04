package com.cstc.command;

import com.cstc.CSTCMod;
import com.cstc.config.CSTCConfig;
import com.cstc.network.ClientboundFixPacket;
import com.cstc.train.TrainModules;
import com.cstc.train.TrainProfile;
import com.cstc.train.TrainProfileStore;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.signal.SignalEdgeGroup;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** {@code /ctcs fix}: reload configs, reset client audio, print a diagnostics report. */
@EventBusSubscriber(modid = CSTCMod.MODID, bus = EventBusSubscriber.Bus.GAME)
public final class CTCSCommand {

    private CTCSCommand() {
    }

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("ctcs")
                .then(Commands.literal("fix").executes(ctx -> {
                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                    fix(player);
                    return 1;
                }))
                .then(Commands.literal("reattach").executes(ctx -> {
                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                    reattach(player);
                    return 1;
                }))
                .then(Commands.literal("purge").executes(ctx -> {
                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                    int n = com.cstc.train.TrainPurge.purgeDead(player.serverLevel());
                    say(player, n == 0 ? "§e没有可清理的残骸列车。"
                            : "§a已清理 " + n + " 列无实体、无轨道点的残骸记录。");
                    return 1;
                }))
                .then(Commands.literal("debug").executes(ctx -> {
                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                    CSTCConfig.setDebugLogging(!CSTCConfig.debugLogging);
                    say(player, "§b[CTCS] debugLogging=" + CSTCConfig.debugLogging
                            + "（已立即写入 config/cstc.json，每会话最多 2000 行）");
                    return 1;
                }))
                .then(Commands.literal("revive").executes(ctx -> {
                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                    revive(player);
                    return 1;
                })));
    }

    /**
     * Re-binds trains that lost their track graph (Create freezes them completely:
     * no schedule, no navigation, no signal registration, but their carriages are
     * still physically on the rails and other trains collide with them).
     */
    private static void reattach(ServerPlayer player) {
        if (Create.RAILWAYS == null || Create.RAILWAYS.trains == null) {
            say(player, "§e服务端当前没有列车。");
            return;
        }
        say(player, "§b[CTCS] 尝试把脱离轨道图的列车重新挂轨：");
        int fixed = 0;
        for (Train train : Create.RAILWAYS.trains.values()) {
            if (train.graph != null)
                continue;
            String name = train.name != null ? train.name.getString() : train.id.toString().substring(0, 8);
            var result = com.cstc.train.TrainGraphRepair.reattach(train);
            say(player, (result.ok() ? "§a  ✓ " : "§c  ✗ ") + name + " — " + result.message());
            if (result.ok())
                fixed++;
        }
        if (fixed == 0)
            say(player, "§e没有可修复的列车。若仍有车卡在轨道上，只能拆掉重新组装。");
        else
            say(player, "§a已修复 " + fixed + " 列；若时刻表仍在暂停，用列车电脑重新派车。");
    }

    /**
     * Relocate the known ghost trains (G1/G3/unnamed) onto a clear straight rail
     * using Create's own relocator math, so wheel spacing is guaranteed valid.
     */
    private static void revive(ServerPlayer player) {
        if (Create.RAILWAYS == null || Create.RAILWAYS.trains == null) {
            say(player, "§e服务端当前没有列车。");
            return;
        }
        // Known ghost train id prefixes and target rail positions (x, y, z, facing).
        String[][] targets = {
                {"9a39ab85", "18800", "96", "20495", "NEGATIVE"},
                {"4300c875", "18600", "96", "20495", "NEGATIVE"},
                {"4df9afc4", "18400", "96", "20495", "NEGATIVE"},
        };
        say(player, "§b[CTCS] 用 Create 原生重定位把幽灵车放回轨道：");
        int ok = 0;
        for (String[] tgt : targets) {
            String idPrefix = tgt[0];
            Train found = null;
            for (Train t : Create.RAILWAYS.trains.values()) {
                if (t.id.toString().replace("-", "").startsWith(idPrefix)) { found = t; break; }
            }
            if (found == null) { say(player, "§c  ✗ " + idPrefix + " — 找不到列车"); continue; }
            String name = found.name != null ? found.name.getString() : idPrefix;
            BlockPos pos = new BlockPos(Integer.parseInt(tgt[1]), Integer.parseInt(tgt[2]), Integer.parseInt(tgt[3]));
            var dir = "POSITIVE".equals(tgt[4]) ? net.minecraft.core.Direction.AxisDirection.POSITIVE
                    : net.minecraft.core.Direction.AxisDirection.NEGATIVE;
            var result = com.cstc.train.TrainReviver.revive(found, player.serverLevel(), pos, dir);
            say(player, (result.ok() ? "§a  ✓ " : "§c  ✗ ") + name + " — " + result.message());
            if (result.ok()) ok++;
        }
        say(player, ok == 0 ? "§e没有列车被重定位。" : "§a已重定位 " + ok + " 列；到坐标附近查看，或跑 /ctcs fix 看状态。");
    }

    private static void fix(ServerPlayer player) {
        // Re-read all persistent data from disk, then push a client reset so
        // stale sound loops / cached train states are thrown away immediately.
        TrainProfileStore.load();
        CSTCConfig.load();
        PacketDistributor.sendToPlayer(player, new ClientboundFixPacket());

        say(player, "§b[CTCS] 诊断报告 — 配置已重新载入，声音状态已重置");
        say(player, "§7配置：列车参数 " + TrainProfileStore.all().size() + " 条，HUD="
                + (CSTCConfig.hudEnabled ? "开" : "关") + "，ATP="
                + (CSTCConfig.atpEnabled ? "开" : "关"));

        if (Create.RAILWAYS == null || Create.RAILWAYS.trains == null || Create.RAILWAYS.trains.isEmpty()) {
            say(player, "§e服务端当前没有列车；先组装一列再运行 /ctcs fix。");
            return;
        }
        for (Train train : Create.RAILWAYS.trains.values()) {
            TrainProfile p = TrainProfileStore.get(train.id);
            String name = train.name != null ? train.name.getString() : train.id.toString().substring(0, 8);
            boolean atp = TrainModules.hasAtp(train, player.level());
            say(player, String.format(
                    "§7· %s  §8%s", name, train.id));
            if (p == null) {
                say(player, "   §c未找到参数配置（列车电脑里点一次应用即可生成）");
            } else {
                say(player, String.format("   §7限速 %.0f km/h · 加速度 %.1f · 优先级 %d · 运行音 %s · 起步音 %s · ATP 模块 %s",
                        p.maxSpeedKmh, p.acceleration, p.priority, p.runSound, p.startSound,
                        atp ? "§a已装" : "§c未装"));
            }
            // Live running state: the decisive fields for "train stops at a fixed
            // coordinate". target=0 with speed>0 means something zeroed the throttle;
            // waitingForSignal!=null means Create itself is holding it at a signal.
            var nav = train.navigation;
            String dest = nav == null || nav.destination == null ? "无"
                    : nav.destination.name + "@" + String.format("%.0fm", Math.max(0, nav.distanceToDestination));
            String signal = nav == null || nav.waitingForSignal == null ? "无"
                    : nav.waitingForSignal.getFirst() + "/d=" + String.format("%.0fm", nav.distanceToSignal)
                      + "/wait=" + nav.ticksWaitingForSignal;
            String pos = describePosition(train);
            say(player, String.format("   §b位置 %s · 速度 %.1f · target %.1f · %s",
                    pos, Math.abs(train.speed) * 72, Math.abs(train.targetSpeed) * 72,
                    train.runtime == null || train.runtime.getSchedule() == null
                            ? "§7无时刻表"
                            : train.runtime.paused ? "§e时刻表暂停"
                            : train.runtime.completed ? "§c时刻表已完成" : "§a时刻表运行"));
            say(player, String.format("   §7目的地 %s · 等待信号 %s · ATP区 %s",
                    dest, signal, com.cstc.train.AtpController.latest(train.id).zone));
            // The decisive line: Create hides all of these reasons behind a train
            // that simply has speed 0 and no destination.
            say(player, "   §e不发车原因 " + com.cstc.train.DispatchDiagnostics.verdict(train, player.level()));
        }
        // Live signal-block occupancy. The saved "SignalBlocks" NBT is only a
        // historical snapshot; Create clears and rebuilds group.trains every tick.
        // Printing the LIVE sets is the only way to tell a real ghost occupancy
        // (a train that no longer has entities but still sits in a group) from a
        // harmless stale save record.
        if (Create.RAILWAYS.signalEdgeGroups != null) {
            say(player, "§b[CTCS] 实时信号块占用（CRN 旅行地图红灯的来源）:");
            int redGroups = 0;
            for (SignalEdgeGroup group : Create.RAILWAYS.signalEdgeGroups.values()) {
                if (group.trains == null || group.trains.isEmpty())
                    continue;
                StringBuilder names = new StringBuilder();
                for (Train t : group.trains) {
                    String n = t.name != null ? t.name.getString() : t.id.toString().substring(0, 8);
                    // anyAvailableEntity() uses a WEAK reference that goes null once
                    // Create unloads/saves a carriage outside the loaded chunks, so
                    // every distant (but perfectly healthy) train got tagged ghost.
                    // getPresentDimensions() reads the persistent entity map instead.
                    int entities = 0;
                    if (t.carriages != null) {
                        for (var c : t.carriages)
                            if (c.getPresentDimensions() != null && !c.getPresentDimensions().isEmpty())
                                entities++;
                    }
                    String tag = t.derailed ? "§c脱轨" : (t.carriages == null || t.carriages.isEmpty()
                            ? "§c空车" : (entities == 0 ? "§c幽灵" : entities + "节"));
                    names.append(n).append("(").append(tag).append("§7) ");
                }
                // Create turns a block red when >1 train occupies it, OR when a
                // traversal was reserved by another signal (group.reserved).
                boolean multi = group.trains.size() > 1;
                boolean reserved = group.reserved != null;
                String marker = (multi || reserved) ? "§c[红灯]" : "§a[单车]";
                if (multi || reserved)
                    redGroups++;
                String res = reserved ? " 预留=" + group.reserved.id.toString().substring(0, 8) : "";
                say(player, String.format("§7  块 %s %s: %s%s",
                        group.id.toString().substring(0, 8), marker, names.toString(), res));
            }
            if (redGroups == 0)
                say(player, "§a  当前没有其他列车占用或预留信号块。");
        }

        say(player, "§b客户端诊断已推送到聊天栏（声音状态、识别到的列车、车速）。");
        say(player, "§7刚播放的「到站提示音」是音频自检：听得到=声音系统正常，听不到=检查游戏音量。");
    }

    private static String describePosition(Train train) {
        try {
            net.minecraft.world.phys.Vec3 v = null;
            if (train.carriages != null && !train.carriages.isEmpty() && train.graph != null) {
                var p = train.carriages.get(0).getLeadingPoint();
                if (p != null)
                    v = p.getPosition(train.graph);
            }
            if (v == null)
                return "?";
            return String.format("x:%.0f z:%.0f", v.x, v.z);
        } catch (Throwable t) {
            return "?";
        }
    }

    private static void say(ServerPlayer player, String text) {
        player.sendSystemMessage(Component.literal(text));
    }
}
