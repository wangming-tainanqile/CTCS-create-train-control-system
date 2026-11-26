package com.cstc.block;

import com.cstc.CSTCMod;
import com.cstc.train.TrainLookup;
import com.mojang.serialization.MapCodec;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Train;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.level.BlockGetter;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * A thin wall-mounted screen showing live train data (speed, limit, ATP, next
 * station). Place it on a wall or assemble it into a train; the data is drawn
 * straight onto the block face, no GUI is needed.
 */
public class TrainDisplayBlock extends HorizontalDirectionalBlock implements EntityBlock {

    public static final MapCodec<TrainDisplayBlock> CODEC = simpleCodec(TrainDisplayBlock::new);

    public TrainDisplayBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH));
    }

    public TrainDisplayBlock() {
        this(Properties.of().mapColor(MapColor.COLOR_CYAN).strength(2.0F).sound(SoundType.METAL).noOcclusion());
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
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new DisplayBlockEntity(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state,
                                                                BlockEntityType<T> type) {
        if (level.isClientSide)
            return null;
        return (lvl, pos, st, be) -> {
            if (be instanceof DisplayBlockEntity display)
                DisplayBlockEntity.serverTick(lvl, pos, st, display);
        };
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
        if (!level.isClientSide) {
            UUID trainId = TrainLookup.findTrainForDisplay(level, pos);
            if (trainId == null) {
                player.displayClientMessage(Component.translatable("chat.cstc.no_train_at_station"), true);
                return InteractionResult.CONSUME;
            }
            if (level.getBlockEntity(pos) instanceof DisplayBlockEntity display) {
                display.setTrainId(trainId);
                display.sync();
            }
            Train train = Create.RAILWAYS != null && Create.RAILWAYS.trains != null
                    ? Create.RAILWAYS.trains.get(trainId) : null;
            String name = train != null && train.name != null ? train.name.getString() : "Train";
            player.displayClientMessage(Component.translatable("chat.cstc.display_bound", name), true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return DisplayShapes.of(state);
    }

    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos,
                                        CollisionContext context) {
        return DisplayShapes.of(state);
    }
}
