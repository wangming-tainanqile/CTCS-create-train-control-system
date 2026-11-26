package com.cstc.block;

import com.cstc.CSTCMod;
import com.cstc.network.ClientboundDisplayPacket;
import com.cstc.network.ServerboundDisplayRefreshPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Shows the next station and remaining track distance, with a non-intervening ATP warning. */
public class StationDisplayScreen extends Screen {

    private static final int WIDTH = 320;
    private static final int HEIGHT = 170;
    private static final Map<UUID, Boolean> LAST_ALERT = new HashMap<>();

    private final UUID trainId;
    private String stationName = "—";
    private float stationDistance = -1F;
    private boolean stationAlert;

    public StationDisplayScreen(ClientboundDisplayPacket packet) {
        super(Component.translatable("gui.cstc.station_display"));
        this.trainId = packet.trainId();
        updateFrom(packet);
    }

    public void updateFrom(ClientboundDisplayPacket packet) {
        this.stationName = packet.stationName() == null || packet.stationName().isEmpty()
                ? "—" : packet.stationName();
        this.stationDistance = packet.stationDistance();
        this.stationAlert = packet.stationAlert();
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
                    ClientboundDisplayPacket.STATION));
        }
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        int left = (width - WIDTH) / 2;
        int top = (height - HEIGHT) / 2;
        g.fill(left, top, left + WIDTH, top + HEIGHT, 0xFF0A111B);
        g.fill(left + 1, top + 1, left + WIDTH - 1, top + HEIGHT - 1, 0xFF14283D);
        g.fill(left + 10, top + 28, left + WIDTH - 10, top + 29, 0xFF4CE07A);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        int left = (width - WIDTH) / 2;
        int top = (height - HEIGHT) / 2;

        g.drawString(font, Component.translatable("gui.cstc.station_display"), left + 12, top + 10, 0xFFFFFFFF, false);

        g.drawString(font, Component.translatable("gui.cstc.next_station", stationName),
                left + 16, top + 48, 0xFF59D7FF, false);

        String distance = stationDistance < 0
                ? "—" : String.format("%.0f", Math.max(0, stationDistance));
        g.drawString(font, Component.translatable("gui.cstc.track_remaining", distance),
                left + 16, top + 74, 0xFFFFFFFF, false);

        boolean flash = stationAlert && (System.currentTimeMillis() / 280) % 2 == 0;
        if (flash) {
            g.fill(left + 8, top + 104, left + WIDTH - 8, top + 132, 0x80FF4B4B);
            g.drawString(font, Component.translatable("gui.cstc.atp_approaching_station"),
                    left + 16, top + 112, 0xFFFFFFFF, true);
            if (!Boolean.TRUE.equals(LAST_ALERT.put(trainId, true))) {
                Minecraft.getInstance().getSoundManager()
                        .play(SimpleSoundInstance.forUI(CSTCMod.STATION_ALERT.get(), 1.0F, 1.0F));
            }
        } else if (!stationAlert) {
            LAST_ALERT.put(trainId, false);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
