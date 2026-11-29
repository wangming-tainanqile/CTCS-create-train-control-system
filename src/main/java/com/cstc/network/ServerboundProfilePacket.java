package com.cstc.network;

import com.cstc.CSTCMod;
import com.cstc.train.TrainModules;
import com.cstc.train.TrainProfile;
import com.cstc.train.TrainProfileStore;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Train;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.UUID;

/** Sent by the Train Computer screen when the player presses Apply. */
public record ServerboundProfilePacket(UUID trainId, float acceleration, float maxSpeedKmh,
                                       int startSound, int runSound, String customSoundId,
                                       int priority)
        implements CustomPacketPayload {

    public static final Type<ServerboundProfilePacket> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(CSTCMod.MODID, "train_profile"));

    public static final StreamCodec<RegistryFriendlyByteBuf, ServerboundProfilePacket> CODEC =
            CustomPacketPayload.codec(
                    (packet, buf) -> {
                        buf.writeUUID(packet.trainId());
                        buf.writeFloat(packet.acceleration());
                        buf.writeFloat(packet.maxSpeedKmh());
                        buf.writeVarInt(packet.startSound());
                        buf.writeVarInt(packet.runSound());
                        buf.writeUtf(packet.customSoundId() == null ? "" : packet.customSoundId());
                        buf.writeVarInt(packet.priority());
                    },
                    buf -> new ServerboundProfilePacket(buf.readUUID(), buf.readFloat(), buf.readFloat(),
                            buf.readVarInt(), buf.readVarInt(), buf.readUtf(), buf.readVarInt()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(ServerboundProfilePacket packet, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player))
            return;
        if (Create.RAILWAYS == null || Create.RAILWAYS.trains == null)
            return;
        Train train = Create.RAILWAYS.trains.get(packet.trainId);
        if (train == null)
            return;
        if (!playerNearTrain(player, train))
            return;

        boolean atpInstalled = TrainModules.hasAtp(train, player.level());
        TrainProfile old = TrainProfileStore.get(packet.trainId);
        float acceleration = atpInstalled ? Mth.clamp(packet.acceleration, 0.1F, 20.0F)
                : (old == null ? 3.0F : old.acceleration);
        float maxSpeed = atpInstalled ? Mth.clamp(packet.maxSpeedKmh, 5.0F, 400.0F)
                : (old == null ? 100.0F : old.maxSpeedKmh);

        TrainProfile profile = new TrainProfile(
                acceleration, maxSpeed,
                TrainProfile.StartSound.fromId(packet.startSound),
                TrainProfile.TrainSound.fromId(packet.runSound),
                packet.customSoundId, TrainProfile.clampPriority(packet.priority()));
        TrainProfileStore.set(packet.trainId, profile);

        String message = atpInstalled
                ? String.format("§a[CTCS] 参数已更新: 加速度 %.1f m/s², 最高速度 %.0f km/h, 优先级 %d, 起步音 %s, 运行音 %s",
                        profile.acceleration, profile.maxSpeedKmh, profile.priority,
                        profile.startSound, profile.runSound)
                : "§e[CTCS] 已更新声音设置；未检测到 ATP 模块，加速度/最高速度未修改。";
        player.sendSystemMessage(Component.literal(message));
    }

    /**
     * The old check demanded a station and a 64 block radius around it, which made
     * the computer unusable while sitting on the train. Accept either a nearby
     * carriage or the station the train is standing in.
     */
    private static boolean playerNearTrain(ServerPlayer player, Train train) {
        if (train.carriages != null) {
            for (com.simibubi.create.content.trains.entity.Carriage carriage : train.carriages) {
                if (carriage == null)
                    continue;
                var entity = carriage.anyAvailableEntity();
                if (entity != null && entity.level() == player.level()
                        && player.distanceToSqr(entity) <= 64.0 * 64.0)
                    return true;
            }
        }
        var station = train.getCurrentStation();
        if (station != null && station.getBlockEntityPos() != null) {
            net.minecraft.core.BlockPos pos = station.getBlockEntityPos();
            return player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) <= 64.0 * 64.0;
        }
        return false;
    }
}
