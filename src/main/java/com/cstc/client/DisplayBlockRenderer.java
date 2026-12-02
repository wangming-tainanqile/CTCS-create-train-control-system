package com.cstc.client;

import com.cstc.block.DisplayBlockEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Draws the live train/station data directly on the screen face. Works for
 * world-placed blocks and for blocks assembled into a train, since Create
 * renders contraption block entities through the standard renderer.
 *
 * <p>Screen space is 32 x 32 units (one block face), origin at the top-left,
 * with {@code y} growing downwards. Every line stays inside that box so the
 * text never bleeds past the panel edge.
 */
public class DisplayBlockRenderer implements BlockEntityRenderer<DisplayBlockEntity> {

    /** The screen is lit by itself, so the text stays readable at night. */
    private static final int FULL_BRIGHT = 0xF000F0;

    private static final int CYAN = 0x7CE8FF;
    private static final int WHITE = 0xFFFFFF;
    private static final int MUTED = 0x93A9BE;
    private static final int GREEN = 0x5CF08A;
    private static final int AMBER = 0xFFC857;
    private static final int RED = 0xFF5C5C;

    public DisplayBlockRenderer(BlockEntityRendererProvider.Context context) {
    }

    @Override
    public void render(DisplayBlockEntity be, float partialTick, PoseStack ms,
                       MultiBufferSource buffer, int light, int overlay) {
        BlockState state = be.getBlockState();
        Direction facing = state.getOptionalValue(HorizontalDirectionalBlock.FACING).orElse(Direction.NORTH);

        ms.pushPose();
        ms.translate(0.5, 0.5, 0.5);
        float yaw = switch (facing) {
            case NORTH -> 180F;
            case SOUTH -> 0F;
            case WEST -> -90F;
            case EAST -> 90F;
            default -> 0F;
        };
        ms.mulPose(Axis.YP.rotationDegrees(yaw));
        // Surface of the 2px-thick panel, nudged just outside the block so it never z-fights.
        ms.translate(-0.5, -0.5, 0.502);

        float scale = 1F / 32F;
        ms.scale(scale, scale, scale);
        ms.translate(0, 32, 0);
        ms.scale(1, -1, 1);

        Font font = Minecraft.getInstance().font;
        long millis = net.minecraft.Util.getMillis();

        if (!be.hasData) {
            text(font, ms, buffer, "CSTC", 16, 10, 0.9F, CYAN);
            text(font, ms, buffer, "NO SIGNAL", 16, 20, 0.55F, MUTED);
            ms.popPose();
            return;
        }

        if (be.getScreenType() == DisplayBlockEntity.STATION) {
            renderStationScreen(font, ms, buffer, be, millis);
        } else {
            renderTrainScreen(font, ms, buffer, be, millis);
        }
        ms.popPose();
    }

    private void renderTrainScreen(Font font, PoseStack ms, MultiBufferSource buffer,
                                   DisplayBlockEntity be, long millis) {
        // 1. Speed, large and centred.
        String speed = String.format("%.0f", be.speedKmh);
        text(font, ms, buffer, speed, 13.5F, 0.5F, 1.35F, WHITE);
        text(font, ms, buffer, "km/h", 26F, 9.5F, 0.35F, MUTED);

        // 2. Limit + ATP state on one compact line.
        boolean overLimit = be.limitKmh < Float.MAX_VALUE && be.speedKmh > be.limitKmh + 1F;
        String limit = be.limitKmh < Float.MAX_VALUE
                ? String.format("LIM %.0f", be.limitKmh)
                : (be.configuredMax > 0 ? String.format("LIM %.0f", be.configuredMax) : "LIM --");
        String line = limit + " " + atpShort(be);
        text(font, ms, buffer, line, 16F, 12F, 0.45F, overLimit ? RED : atpColor(be, millis));

        // 3. Next station name (or NO ROUTE).
        String station = be.stationName == null || be.stationName.isEmpty()
                ? "NO ROUTE" : "> " + trim(be.stationName, 5);
        text(font, ms, buffer, station, 16F, 16.5F, 0.45F, WHITE);

        // 4. Distance to that station.
        String distance = be.stationDistance >= 0
                ? String.format("%.0f m", be.stationDistance) : "-- m";
        text(font, ms, buffer, distance, 16F, 21F, 0.6F,
                be.stationAlert ? blink(millis, RED, AMBER) : GREEN);

        // 5. Track left before the next junction / end of line.
        boolean lineEnd = be.junctionDistance >= 0 && be.junctionDistance < 0.5F;
        String junction = be.junctionDistance < 0 ? "JCT --"
                : (lineEnd ? "JCT END" : String.format("JCT %.0f m", be.junctionDistance));
        text(font, ms, buffer, junction, 16F, 26F, 0.42F, lineEnd ? AMBER : CYAN);
    }

    private void renderStationScreen(Font font, PoseStack ms, MultiBufferSource buffer,
                                     DisplayBlockEntity be, long millis) {
        text(font, ms, buffer, "NEXT STATION", 16, 0.5F, 0.5F, CYAN);

        String name = be.stationName == null || be.stationName.isEmpty()
                ? "--" : trim(be.stationName, 4);
        text(font, ms, buffer, name, 16, 7F, 0.75F, WHITE);

        String distance = be.stationDistance >= 0
                ? String.format("%.0f m", be.stationDistance) : "-- m";
        text(font, ms, buffer, distance, 16, 15.5F, 1.1F,
                be.stationAlert ? blink(millis, RED, AMBER) : GREEN);

        boolean lineEnd = be.junctionDistance >= 0 && be.junctionDistance < 0.5F;
        String junction = be.junctionDistance < 0 ? "JCT --"
                : (lineEnd ? "JCT END" : String.format("JCT %.0f m", be.junctionDistance));
        text(font, ms, buffer, junction, 16, 25F, 0.42F, lineEnd ? AMBER : CYAN);
    }

    private static String atpShort(DisplayBlockEntity be) {
        if (!be.atpInstalled)
            return "OFF";
        // Braking is safety-critical: never hide it behind a right-of-way tag.
        if (be.atpZone >= 2)
            return "BRK";
        if (be.yielding)
            return "YLD";
        if (be.passingAside)
            return "SIDE";
        if (be.atpZone == 1)
            return "SLOW";
        return "OK";
    }

    private static int atpColor(DisplayBlockEntity be, long millis) {
        if (!be.atpInstalled)
            return MUTED;
        if (be.atpZone >= 2)
            return blink(millis, RED, AMBER);
        if (be.yielding)
            return blink(millis, AMBER, MUTED);
        if (be.passingAside)
            return blink(millis, AMBER, CYAN);
        if (be.atpZone == 1)
            return AMBER;
        return GREEN;
    }

    /** Blinks roughly twice per second for warning states. */
    private static int blink(long millis, int a, int b) {
        return millis / 350L % 2L == 0L ? a : b;
    }

    private static String trim(String s, int max) {
        if (s == null || s.isEmpty())
            return "--";
        String flat = s.replace('\n', ' ').trim();
        return flat.length() > max ? flat.substring(0, max) : flat;
    }

    /**
     * Centered text. {@code yFromTop} is the distance from the top edge of the
     * screen in screen units; the flipped Y axis makes the glyphs run downwards.
     */
    private static void text(Font font, PoseStack ms, MultiBufferSource buffer, String value,
                             float cx, float yFromTop, float scale, int rgb) {
        int color = 0xFF000000 | (rgb & 0xFFFFFF);
        ms.pushPose();
        ms.translate(cx, yFromTop, 0);
        ms.scale(scale, scale, scale);
        float width = font.width(value);
        font.drawInBatch(value, -width / 2F, 0, color, false, ms.last().pose(), buffer,
                Font.DisplayMode.NORMAL, 0, FULL_BRIGHT);
        ms.popPose();
    }

    @Override
    public boolean shouldRenderOffScreen(DisplayBlockEntity be) {
        return false;
    }

    @Override
    public int getViewDistance() {
        return 96;
    }
}
