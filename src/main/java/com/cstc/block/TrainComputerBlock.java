package com.cstc.block;

import com.cstc.network.ClientboundOpenTrainComputerPacket;
import com.cstc.train.TrainModules;
import com.cstc.train.TrainProfile;
import com.cstc.train.TrainProfileStore;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.station.GlobalStation;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.network.PacketDistributor;

import javax.annotation.Nullable;
import java.util.UUID;

public class TrainComputerBlock extends HorizontalDirectionalBlock {

    public static final MapCodec<TrainComputerBlock> CODEC = simpleCodec(TrainComputerBlock::new);

    public TrainComputerBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH));
    }

    public TrainComputerBlock() {
        this(Properties.of()
                .mapColor(MapColor.COLOR_GRAY)
                .strength(2.5F)
                .sound(SoundType.METAL)
                .noOcclusion());
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(BlockStateProperties.HORIZONTAL_FACING);
    }

    @Nullable
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING,
                context.getHorizontalDirection().getOpposite());
    }

    @Override
    public InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                            Player player, BlockHitResult hit) {
        if (!level.isClientSide && player instanceof ServerPlayer serverPlayer) {
            UUID trainId = findTrainAtStation(level, pos);
            if (trainId == null) {
                player.displayClientMessage(
                        Component.translatable("chat.cstc.no_train_at_station"), true);
                return InteractionResult.CONSUME;
            }
            TrainProfile profile = TrainProfileStore.getOrCreate(trainId);
            String name = trainName(trainId);
            boolean atpInstalled = com.simibubi.create.Create.RAILWAYS != null
                    && com.simibubi.create.Create.RAILWAYS.trains != null
                    && TrainModules.hasAtp(com.simibubi.create.Create.RAILWAYS.trains.get(trainId), level);
            PacketDistributor.sendToPlayer(serverPlayer,
                    new ClientboundOpenTrainComputerPacket(trainId, name,
                            profile.acceleration, profile.maxSpeedKmh, profile.startSound.ordinal(),
                            profile.runSound.ordinal(), profile.customSoundId, atpInstalled,
                            profile.priority));
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    private static UUID findTrainAtStation(Level level, BlockPos pos) {
        if (Create.RAILWAYS == null || Create.RAILWAYS.trains == null)
            return null;
        UUID best = null;
        double bestDistance = 32.0 * 32.0;
        for (Train train : Create.RAILWAYS.trains.values()) {
            if (train.derailed || train.id == null)
                continue;
            GlobalStation station = train.getCurrentStation();
            if (station == null || station.getBlockEntityPos() == null)
                continue;
            double distance = pos.distSqr(station.getBlockEntityPos());
            if (distance < bestDistance) {
                bestDistance = distance;
                best = train.id;
            }
        }
        return best;
    }

    private static String trainName(UUID id) {
        if (Create.RAILWAYS != null && Create.RAILWAYS.trains != null) {
            Train train = Create.RAILWAYS.trains.get(id);
            if (train != null && train.name != null)
                return train.name.getString();
        }
        return id.toString();
    }
}
