package com.cstc.client;

import com.cstc.CSTCMod;
import com.cstc.config.CSTCConfig;
import com.cstc.train.AtpStatus;
import com.cstc.train.AtpHudState;
import com.cstc.train.TrainProfile;
import com.cstc.train.TrainProfileStore;
import com.cstc.train.TrainExtrasState;
import com.simibubi.create.content.contraptions.actors.trainControls.ControlsHandler;
import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import com.simibubi.create.content.trains.entity.Train;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderGuiEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** ICE3-inspired cab display shown while riding a Create train. */
@EventBusSubscriber(value = net.neoforged.api.distmarker.Dist.CLIENT,
        bus = EventBusSubscriber.Bus.GAME, modid = CSTCMod.MODID)
public final class DashboardOverlay {

    private static final int PANEL = 0xE00A111B;
    private static final int PANEL_INNER = 0xFF14283D;
    private static final int CYAN = 0xFF59D7FF;
    private static final int WHITE = 0xFFFFFFFF;
    private static final int MUTED = 0xFF8FA6BD;
    private static final int GREEN = 0xFF4CE07A;
    private static final int AMBER = 0xFFFFC857;
    private static final int RED = 0xFFFF4B4B;
    private static final Map<UUID, Boolean> LAST_STATION_ALERT = new HashMap<>();

    private DashboardOverlay() {
    }

    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Post event) {
        if (!CSTCConfig.hudEnabled)
            return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.options.hideGui)
            return;
        if (!(mc.player.getVehicle() instanceof CarriageContraptionEntity carriageEntity))
            return;
        // 只有真正坐在列车控制台（驾驶座）时才显示，普通乘客车厢不显示
        if (ControlsHandler.getContraption() != carriageEntity || ControlsHandler.getControlsPos() == null)
            return;
        Carriage carriage = carriageEntity.getCarriage();
        if (carriage == null || carriage.train == null)
            return;

        Train train = carriage.train;
        AtpStatus status = AtpHudState.get(train.id);
        // Client-side Create Train.speed is always 0 (railway state is server-only).
        // Fall back to the server-sampled speed carried in the ATP packet.
        double kmh = status.speedKmh >= 0F ? status.speedKmh : Math.abs(train.speed) * 72.0;
        TrainExtrasState.Entry extras = TrainExtrasState.get(train.id);
        float serverMax = status.maxSpeedKmh < Float.MAX_VALUE && status.maxSpeedKmh > 0
                ? status.maxSpeedKmh
                : -1;
        TrainProfile profile = TrainProfileStore.get(train.id);
        float configuredMax = serverMax > 0 ? serverMax
                : (profile != null ? profile.maxSpeedKmh : 100.0F);
        float gaugeMax = Math.max(160.0F, configuredMax * 1.25F);

        GuiGraphics graphics = event.getGuiGraphics();
        int x = 14;
        int y = 14;
        int w = 268;
        int h = 146;

        graphics.fill(x, y, x + w, y + h, PANEL);
        graphics.fill(x + 1, y + 1, x + w - 1, y + h - 1, PANEL_INNER);
        graphics.fill(x, y, x + w, y + 2, CYAN);

        var font = mc.font;
        String name = train.name != null ? train.name.getString() : "Train";
        graphics.drawString(font, "§b" + name, x + 10, y + 8, WHITE, false);
        graphics.drawString(font, "ICE-D / CSTC", x + w - 74, y + 8, MUTED, false);

        int cx = x + 76;
        int cy = y + 80;
        int radius = 56;

        for (int i = 0; i <= 30; i++) {
            double t = i / 30.0;
            double angle = Math.toRadians(135.0 + 270.0 * t);
            int inner = i % 5 == 0 ? 43 : 48;
            int color = t > 0.82 ? RED : (t > 0.65 ? AMBER : CYAN);
            drawLine(graphics,
                    cx + (int) (Math.cos(angle) * inner), cy + (int) (Math.sin(angle) * inner),
                    cx + (int) (Math.cos(angle) * radius), cy + (int) (Math.sin(angle) * radius),
                    color, i % 5 == 0 ? 2 : 1);
        }

        double ratio = Math.max(0.0, Math.min(1.0, kmh / gaugeMax));
        double needleAngle = Math.toRadians(135.0 + 270.0 * ratio);
        drawLine(graphics, cx, cy,
                cx + (int) (Math.cos(needleAngle) * 46), cy + (int) (Math.sin(needleAngle) * 46),
                ratio > 0.82 ? RED : WHITE, 2);
        graphics.fill(cx - 3, cy - 3, cx + 3, cy + 3, CYAN);

        String speedText = String.format("%3.0f", kmh);
        graphics.drawString(font, speedText, x + 152, y + 54, WHITE, false);
        graphics.drawString(font, "km/h", x + 152, y + 70, MUTED, false);
        graphics.drawString(font, "LIMIT " + String.format("%.0f", configuredMax)
                + " km/h", x + 152, y + 88, CYAN, false);
        if (extras.atpInstalled()) {
            String rightOfWay;
            int rightOfWayColor;
            if (extras.passingAside()) {
                rightOfWay = String.format("P%d 右转侧线", extras.priority());
                rightOfWayColor = AMBER;
            } else if (extras.yielding()) {
                rightOfWay = String.format("P%d 让行中", extras.priority());
                rightOfWayColor = AMBER;
            } else {
                rightOfWay = String.format("P%d 优先级", extras.priority());
                rightOfWayColor = MUTED;
            }
            graphics.drawString(font, rightOfWay, x + 152, y + 106, rightOfWayColor, false);
        }

        // When the limiting obstacle is the end of the line rather than a train,
        // say so explicitly — the JCT distance is server-computed and matches
        // status.distance in that case.
        boolean lineEnd = extras.junctionDistance() >= 0
                && Math.abs(extras.junctionDistance() - status.distance) < 3;
        String atpText;
        int atpColor;
        if (status.derailed) {
            atpText = "ATP 脱轨 / 事故停车";
            atpColor = RED;
        } else if (!extras.atpInstalled()) {
            atpText = "ATP 未安装模块";
            atpColor = MUTED;
        } else if (status.zone == AtpStatus.Zone.SLOWDOWN
                || status.zone == AtpStatus.Zone.EMERGENCY
                || status.zone == AtpStatus.Zone.STOP) {
            // Braking always wins over the right-of-way tag: hiding a brake
            // warning behind "SIDE" / "YIELD" is a safety regression.
            switch (status.zone) {
                case SLOWDOWN -> {
                    atpText = lineEnd
                            ? String.format("ATP 线路尽头  %.0fm / %.0f km/h", status.distance, status.limitKmh)
                            : String.format("ATP 减速  %.0fm / %.0f km/h", status.distance, status.limitKmh);
                    atpColor = AMBER;
                }
                case EMERGENCY -> {
                    atpText = lineEnd
                            ? String.format("ATP 线路尽头紧急制动  %.0fm", status.distance)
                            : String.format("ATP 紧急制动  %.0fm", status.distance);
                    atpColor = RED;
                }
                default -> {
                    atpText = "ATP 停车保护";
                    atpColor = RED;
                }
            }
        } else if (extras.passingAside()) {
            atpText = String.format("ATP 让行  右转侧线  前方 %.0fm",
                    Math.min(status.distance, 999.0));
            atpColor = AMBER;
        } else if (extras.yielding()) {
            atpText = String.format("ATP 让行中  前方 %.0fm",
                    Math.min(status.distance, 999.0));
            atpColor = AMBER;
        } else {
            atpText = "ATP 正常 / 前方空闲";
            atpColor = GREEN;
        }
        graphics.drawString(font, atpText, x + 10, y + h - 16, atpColor, false);
        graphics.drawString(font, String.format("THR %.0f%%", train.throttle * 100), x + w - 56, y + h - 16, MUTED, false);

        if (extras.stationAlert()) {
            boolean flash = (System.currentTimeMillis() / 280) % 2 == 0;
            if (flash) {
                graphics.fill(x + 8, y + 30, x + w - 8, y + 50, 0x80FF4B4B);
                graphics.drawString(font, "ATP 接近车站 " + extras.stationName()
                                + " / " + String.format("%.0f", Math.max(0, extras.stationDistance())) + "m",
                        x + 12, y + 34, WHITE, true);
            }
            if (!Boolean.TRUE.equals(LAST_STATION_ALERT.put(train.id, true))) {
                mc.getSoundManager().play(SimpleSoundInstance.forUI(CSTCMod.STATION_ALERT.get(), 1.0F, 1.0F));
            }
        } else {
            LAST_STATION_ALERT.put(train.id, false);
        }
    }

    private static void drawLine(GuiGraphics graphics, int x0, int y0, int x1, int y1, int color, int thickness) {
        int dx = Math.abs(x1 - x0);
        int dy = -Math.abs(y1 - y0);
        int sx = x0 < x1 ? 1 : -1;
        int sy = y0 < y1 ? 1 : -1;
        int err = dx + dy;
        while (true) {
            graphics.fill(x0, y0, x0 + thickness, y0 + thickness, color);
            if (x0 == x1 && y0 == y1)
                break;
            int e2 = 2 * err;
            if (e2 >= dy) {
                err += dy;
                x0 += sx;
            }
            if (e2 <= dx) {
                err += dx;
                y0 += sy;
            }
        }
    }
}
