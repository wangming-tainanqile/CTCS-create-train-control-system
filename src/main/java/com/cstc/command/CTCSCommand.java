package com.cstc.command;

import com.cstc.CSTCMod;
import com.cstc.config.CSTCConfig;
import com.cstc.network.ClientboundFixPacket;
import com.cstc.train.AtpLinkStore;
import com.cstc.train.TrainModules;
import com.cstc.train.TrainProfile;
import com.cstc.train.TrainProfileStore;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Train;
import net.minecraft.commands.Commands;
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
                })));
    }

    private static void fix(ServerPlayer player) {
        // Re-read all persistent data from disk, then push a client reset so
        // stale sound loops / cached train states are thrown away immediately.
        TrainProfileStore.load();
        AtpLinkStore.load();
        CSTCConfig.load();
        PacketDistributor.sendToPlayer(player, new ClientboundFixPacket());

        say(player, "§b[CTCS] 诊断报告 — 配置已重新载入，声音状态已重置");
        say(player, "§7配置：列车参数 " + TrainProfileStore.all().size()
                + " 条，ATP 连接 " + AtpLinkStore.count() + " 条，HUD="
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
        }
        say(player, "§b客户端诊断已推送到聊天栏（声音状态、识别到的列车、车速）。");
        say(player, "§7刚播放的「到站提示音」是音频自检：听得到=声音系统正常，听不到=检查游戏音量。");
    }

    private static void say(ServerPlayer player, String text) {
        player.sendSystemMessage(Component.literal(text));
    }
}
