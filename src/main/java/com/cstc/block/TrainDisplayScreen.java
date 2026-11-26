package com.cstc.block;

import com.cstc.network.ClientboundDisplayPacket;
import com.cstc.network.ServerboundDisplayRefreshPacket;
import com.cstc.train.AtpStatus;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.UUID;

/** Screen version of the ICE3-style dashboard, rendered from a server snapshot. */
public class TrainDisplayScreen extends Screen {

    private static final int WIDTH = 330;
    private static final int HEIGHT = 210;
    private static final int CYAN = 0xFF59D7FF;
    private static final int WHITE = 0xFFFFFFFF;
    private static final int MUTED = 0xFF8FA6BD;
    private static final int GREEN = 0xFF4CE07A;
    private static final int AMBER = 0xFFFFC857;
    private static final int RED = 0xFFFF4B4B;
    private static final AtpStatus.Zone[] ZONES = AtpStatus.Zone.values();

    private final UUID trainId;
    private float speedKmh;
    private String trainName = "—";
    private double throttle;
    private float configuredMaxKmh = 100F;
    private float limitKmh = Float.MAX_VALUE;
    private AtpStatus.Zone atpZone = AtpStatus.Zone.CLEAR;
    private float atpDistance;
    private boolean atpInstalled;

    public TrainDisplayScreen(ClientboundDisplayPacket packet) {
        super(Component.translatable("gui.cstc.train_display"));
        this.trainId = packet.trainId();
        updateFrom(packet);
    }

    public void updateFrom(ClientboundDisplayPacket packet) {
        this.speedKmh = packet.speedKmh();
        this.trainName = packet.trainName() == null || packet.trainName().isEmpty()
                ? "—" : packet.trainName();
        this.throttle = packet.throttle();
        this.configuredMaxKmh = packet.configuredMaxKmh();
        this.limitKmh = packet.limitKmh();
        this.atpInstalled = packet.atpInstalled();
        this.atpDistance = packet.atpDistance();
        int zone = packet.atpZone();
        this.atpZone = zone >= 0 && zone < ZONES.length ? ZONES[zone] : AtpStatus.Zone.CLEAR;
    }

    @Override
    protected void init() {
        super.init();
        int left = (width - WIDTH) / 2;
        int top = (height - HEIGHT) / 2;
        addRenderableWidget(Button.builder(Component.translatable("gui.cstc.close"), b -> onClose())
                .bounds(left + WIDTH - 76, top + HEIGHT - 26, 64, 18).build());
    }

    @Override
    public void tick() {
        super.tick();
        if (minecraft != null && minecraft.level != null && minecraft.level.getGameTime() % 5 == 0) {
            PacketDistributor.sendToServer(new ServerboundDisplayRefreshPacket(trainId,
                    ClientboundDisplayPacket.SPEED));
        }
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        int left = (width - WIDTH) / 2;
        int top = (height - HEIGHT) / 2;
        g.fill(left, top, left + WIDTH, top + HEIGHT, 0xFF0A111B);
        g.fill(left + 1, top + 1, left + WIDTH - 1, top + HEIGHT - 1, 0xFF14283D);
        g.fill(left + 10, top + 28, left + WIDTH - 10, top + 29, CYAN);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        int left = (width - WIDTH) / 2;
        int top = (height - HEIGHT) / 2;

        g.drawString(font, Component.translatable("gui.cstc.train_display"), left + 12, top + 10, WHITE, false);
        g.drawString(font, "§b" + trainName, left + WIDTH - 100, top + 10, WHITE, false);

        int cx = left + 90;
        int cy = top + 112;
        for (int i = 0; i <= 30; i++) {
            double t = i / 30.0;
            double a = Math.toRadians(135 + 270 * t);
            int inner = i % 5 == 0 ? 58 : 64;
            int color = t > 0.82 ? RED : (t > 0.65 ? AMBER : CYAN);
            line(g, cx + (int) (Math.cos(a) * inner), cy + (int) (Math.sin(a) * inner),
                    cx + (int) (Math.cos(a) * 74), cy + (int) (Math.sin(a) * 74), color, i % 5 == 0 ? 2 : 1);
        }
        double scaleMax = Math.max(120.0, configuredMaxKmh * 1.25F);
        double ratio = Math.max(0, Math.min(1, speedKmh / scaleMax));
        double na = Math.toRadians(135 + 270 * ratio);
        line(g, cx, cy, cx + (int) (Math.cos(na) * 62), cy + (int) (Math.sin(na) * 62),
                ratio > 0.82 ? RED : WHITE, 2);
        g.fill(cx - 3, cy - 3, cx + 3, cy + 3, CYAN);

        g.drawString(font, String.format("%3.0f", speedKmh), left + 182, top + 82, WHITE, false);
        g.drawString(font, "km/h", left + 182, top + 98, MUTED, false);
        g.drawString(font, "LIMIT " + String.format("%.0f",
                        limitKmh < Float.MAX_VALUE ? limitKmh : configuredMaxKmh) + " km/h",
                left + 182, top + 116, CYAN, false);

        String atpText;
        int atpColor = GREEN;
        if (!atpInstalled) {
            atpText = "ATP 未安装模块";
            atpColor = MUTED;
        } else {
            atpText = switch (atpZone) {
                case SLOWDOWN -> String.format("ATP 减速 %.0fm", atpDistance);
                case EMERGENCY -> String.format("ATP 紧急制动 %.0fm", atpDistance);
                case STOP -> "ATP 停车保护";
                default -> "ATP 正常 / 前方空闲";
            };
            if (atpZone == AtpStatus.Zone.SLOWDOWN || atpZone == AtpStatus.Zone.EMERGENCY)
                atpColor = atpZone == AtpStatus.Zone.EMERGENCY ? RED : AMBER;
        }
        g.drawString(font, atpText, left + 12, top + HEIGHT - 46, atpColor, false);
        g.drawString(font, String.format("THR %.0f%%", throttle * 100),
                left + WIDTH - 70, top + HEIGHT - 46, MUTED, false);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static void line(GuiGraphics g, int x0, int y0, int x1, int y1, int color, int thickness) {
        int dx = Math.abs(x1 - x0), dy = -Math.abs(y1 - y0);
        int sx = x0 < x1 ? 1 : -1, sy = y0 < y1 ? 1 : -1, err = dx + dy;
        while (true) {
            g.fill(x0, y0, x0 + thickness, y0 + thickness, color);
            if (x0 == x1 && y0 == y1) break;
            int e2 = 2 * err;
            if (e2 >= dy) { err += dy; x0 += sx; }
            if (e2 <= dx) { err += dx; y0 += sy; }
        }
    }
}
