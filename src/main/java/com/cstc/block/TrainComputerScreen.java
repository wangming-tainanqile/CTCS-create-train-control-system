package com.cstc.block;

import com.cstc.network.ClientboundOpenTrainComputerPacket;
import com.cstc.network.ServerboundProfilePacket;
import com.cstc.train.TrainProfile;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.Locale;
import java.util.UUID;

/** Standalone screen opened by the Train Computer block. */
public class TrainComputerScreen extends Screen {

    private static final int WIDTH = 292;
    private static final int HEIGHT = 250;

    private final UUID trainId;
    private final String trainName;
    private final float initialAcceleration;
    private final float initialMaxSpeed;
    private final boolean atpInstalled;
    private final int initialPriority;

    private EditBox accelerationField;
    private EditBox speedField;
    private EditBox priorityField;
    private Button startSoundButton;
    private Button runSoundButton;
    private EditBox customSoundField;
    private int selectedStartSound;
    private int selectedRunSound;
    private final String initialCustomSound;
    private String status = "";

    private int leftPos;
    private int topPos;

    public TrainComputerScreen(ClientboundOpenTrainComputerPacket packet) {
        super(Component.translatable("gui.cstc.train_computer"));
        this.trainId = packet.trainId();
        this.trainName = packet.trainName();
        this.initialAcceleration = packet.acceleration();
        this.initialMaxSpeed = packet.maxSpeedKmh();
        this.selectedStartSound = packet.startSound();
        this.selectedRunSound = packet.runSound();
        this.initialCustomSound = packet.customSoundId() == null ? "" : packet.customSoundId();
        this.atpInstalled = packet.atpInstalled();
        this.initialPriority = packet.priority();
    }

    @Override
    protected void init() {
        super.init();
        leftPos = (width - WIDTH) / 2;
        topPos = (height - HEIGHT) / 2;

        accelerationField = new EditBox(font, leftPos + 126, topPos + 48, 140, 18, Component.literal(""));
        accelerationField.setValue(String.format(Locale.ROOT, "%.1f", initialAcceleration));
        accelerationField.setMaxLength(8);
        accelerationField.setFilter(text -> text.isEmpty() || text.matches("[0-9]*\\.?[0-9]*"));
        accelerationField.setEditable(atpInstalled);
        addRenderableWidget(accelerationField);

        speedField = new EditBox(font, leftPos + 126, topPos + 76, 140, 18, Component.literal(""));
        speedField.setValue(String.format(Locale.ROOT, "%.0f", initialMaxSpeed));
        speedField.setMaxLength(8);
        speedField.setFilter(text -> text.isEmpty() || text.matches("[0-9]*\\.?[0-9]*"));
        speedField.setEditable(atpInstalled);
        addRenderableWidget(speedField);

        startSoundButton = Button.builder(startSoundLabel(), b -> {
                    selectedStartSound = (selectedStartSound + 1) % 3;
                    startSoundButton.setMessage(startSoundLabel());
                })
                .bounds(leftPos + 126, topPos + 104, 140, 20).build();
        addRenderableWidget(startSoundButton);

        runSoundButton = Button.builder(runSoundLabel(), b -> {
                    selectedRunSound = (selectedRunSound + 1) % 5;
                    runSoundButton.setMessage(runSoundLabel());
                })
                .bounds(leftPos + 126, topPos + 132, 140, 20).build();
        addRenderableWidget(runSoundButton);

        customSoundField = new EditBox(font, leftPos + 126, topPos + 160, 140, 18, Component.literal(""));
        customSoundField.setValue(initialCustomSound);
        customSoundField.setMaxLength(80);
        customSoundField.setHint(Component.literal("minecraft:ambient.cave"));
        addRenderableWidget(customSoundField);

        priorityField = new EditBox(font, leftPos + 126, topPos + 188, 140, 18, Component.literal(""));
        priorityField.setValue(String.valueOf(initialPriority));
        priorityField.setMaxLength(2);
        priorityField.setFilter(text -> text.isEmpty() || text.matches("[0-9]{1,2}"));
        priorityField.setEditable(atpInstalled);
        addRenderableWidget(priorityField);

        addRenderableWidget(Button.builder(Component.translatable("gui.cstc.apply"), b -> apply())
                .bounds(leftPos + 32, topPos + HEIGHT - 28, 100, 22).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.cstc.close"), b -> onClose())
                .bounds(leftPos + WIDTH - 132, topPos + HEIGHT - 28, 100, 22).build());
    }

    private Component startSoundLabel() {
        String key = switch (TrainProfile.StartSound.fromId(selectedStartSound)) {
            case DIESEL -> "gui.cstc.sound.diesel";
            case ELECTRIC -> "gui.cstc.sound.electric";
            case NONE -> "gui.cstc.sound.none";
        };
        return Component.translatable(key);
    }

    private Component runSoundLabel() {
        return switch (TrainProfile.TrainSound.fromId(selectedRunSound)) {
            case VANILLA -> Component.translatable("gui.cstc.runsound.vanilla");
            case ELECTRIC -> Component.translatable("gui.cstc.sound.electric");
            case DIESEL -> Component.translatable("gui.cstc.sound.diesel");
            case STEAM -> Component.translatable("gui.cstc.sound.steam");
            case CUSTOM -> Component.translatable("gui.cstc.runsound.custom");
        };
    }

    private void apply() {
        float acceleration;
        float speed;
        int priority;
        try {
            acceleration = Float.parseFloat(accelerationField.getValue().trim());
            speed = Float.parseFloat(speedField.getValue().trim());
            priority = Integer.parseInt(priorityField.getValue().trim());
        } catch (NumberFormatException e) {
            status = "§c" + Component.translatable("gui.cstc.invalid_number").getString();
            return;
        }
        if (acceleration <= 0 || speed <= 0 || priority < 0 || priority > 9) {
            status = "§c" + Component.translatable("gui.cstc.invalid_number").getString();
            return;
        }
        PacketDistributor.sendToServer(new ServerboundProfilePacket(
                trainId, acceleration, speed, selectedStartSound, selectedRunSound,
                customSoundField.getValue().trim(), priority));
        status = "§a" + Component.translatable("gui.cstc.sent").getString();
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        g.fill(leftPos, topPos, leftPos + WIDTH, topPos + HEIGHT, 0xFF0E1622);
        g.fill(leftPos + 1, topPos + 1, leftPos + WIDTH - 1, topPos + HEIGHT - 1, 0xFF18293C);
        g.fill(leftPos + 8, topPos + 30, leftPos + WIDTH - 8, topPos + 31, 0xFF59D7FF);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        g.drawString(font, Component.translatable("gui.cstc.train_computer"), leftPos + 12, topPos + 10, 0xFFFFFF, false);
        g.drawString(font, "§7" + trainName, leftPos + 12, topPos + 42, 0x59D7FF, false);
        g.drawString(font, Component.translatable("gui.cstc.acceleration"), leftPos + 12, topPos + 52, 0xFFFFFF, false);
        g.drawString(font, "m/s²", leftPos + 272, topPos + 52, 0x8FA6BD, false);
        g.drawString(font, Component.translatable("gui.cstc.max_speed"), leftPos + 12, topPos + 80, 0xFFFFFF, false);
        g.drawString(font, "km/h", leftPos + 272, topPos + 80, 0x8FA6BD, false);
        g.drawString(font, Component.translatable("gui.cstc.start_sound"), leftPos + 12, topPos + 108, 0xFFFFFF, false);
        g.drawString(font, Component.translatable("gui.cstc.run_sound"), leftPos + 12, topPos + 136, 0xFFFFFF, false);
        g.drawString(font, Component.translatable("gui.cstc.custom_sound"), leftPos + 12, topPos + 164, 0xFFFFFF, false);
        g.drawString(font, Component.translatable("gui.cstc.priority"), leftPos + 12, topPos + 192, 0xFFFFFF, false);
        if (!atpInstalled)
            g.drawString(font, "§c" + Component.translatable("gui.cstc.atp_not_installed").getString(),
                    leftPos + 12, topPos + HEIGHT - 46, 0xFFFFFF, false);
        if (!status.isEmpty())
            g.drawString(font, status, leftPos + 12, topPos + HEIGHT - 36, 0xFFFFFF, false);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
