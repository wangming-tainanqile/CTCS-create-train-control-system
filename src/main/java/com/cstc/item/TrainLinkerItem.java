package com.cstc.item;

import com.cstc.block.AtpModuleBlock;
import com.cstc.block.DisplayBlockEntity;
import com.cstc.block.StationDisplayBlock;
import com.cstc.block.TrainDisplayBlock;
import com.cstc.train.AtpLinkStore;
import com.cstc.block.DisplayBlockEntity;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Train;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import java.util.UUID;

/**
 * Wiring tool for the display chain:
 * <pre>
 *   right click ATP module  -> selects the module
 *   right click a train     -> links that module to the train
 *   right click a screen    -> the screen now shows that train
 * </pre>
 * Right clicking the same module again clears the link.
 */
public class TrainLinkerItem extends Item {

    public TrainLinkerItem() {
        super(new Item.Properties().stacksTo(1));
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        Player player = context.getPlayer();
        if (player == null)
            return InteractionResult.PASS;
        if (level.isClientSide)
            return InteractionResult.SUCCESS;

        BlockPos pos = context.getClickedPos();
        BlockState state = level.getBlockState(pos);

        if (state.getBlock() instanceof AtpModuleBlock) {
            return selectModule(level, player, pos);
        }
        if (state.getBlock() instanceof TrainDisplayBlock || state.getBlock() instanceof StationDisplayBlock) {
            return connectScreen(level, player, pos);
        }

        AtpLinkStore.clearSelection(player);
        message(player, "§7[CTCS] 选择已清除", true);
        return InteractionResult.CONSUME;
    }

    private InteractionResult selectModule(Level level, Player player, BlockPos pos) {
        if (pos.equals(AtpLinkStore.selectedAtp(player)) && AtpLinkStore.trainFor(level, pos) != null) {
            AtpLinkStore.unlink(level, pos);
            AtpLinkStore.clearSelection(player);
            message(player, "§e[CTCS] 已断开该 ATP 模块与列车的连接", true);
            return InteractionResult.CONSUME;
        }

        // Allows the reverse order: pick the train first, then the module.
        UUID pendingTrain = AtpLinkStore.selectedTrain(player);
        if (pendingTrain != null) {
            AtpLinkStore.link(level, pos, pendingTrain);
            AtpLinkStore.selectAtp(player, pos);
            message(player, "§a[CTCS] ATP 模块已连接到列车 " + trainName(pendingTrain)
                    + "，现在右击显示屏", true);
            return InteractionResult.CONSUME;
        }

        AtpLinkStore.selectAtp(player, pos);
        UUID linked = AtpLinkStore.trainFor(level, pos);
        if (linked != null) {
            message(player, "§b[CTCS] ATP 模块已绑定列车 " + trainName(linked)
                    + "，现在右击显示屏", true);
        } else {
            message(player, "§b[CTCS] 已选中 ATP 模块，接下来右击列车完成绑定", true);
        }
        return InteractionResult.CONSUME;
    }

    private InteractionResult connectScreen(Level level, Player player, BlockPos pos) {
        if (!(level.getBlockEntity(pos) instanceof DisplayBlockEntity display))
            return InteractionResult.PASS;

        UUID trainId = resolveTrain(level, player, pos);
        if (trainId == null) {
            message(player, "§c[CTCS] 没有可连接的列车：先右击 ATP 模块，再右击列车", true);
            return InteractionResult.CONSUME;
        }
        display.setTrainId(trainId);
        display.sync();
        message(player, "§a[CTCS] 显示屏已连接到列车 " + trainName(trainId), true);
        return InteractionResult.CONSUME;
    }

    /** Explicit selection wins, then the linked module, then the closest train. */
    private UUID resolveTrain(Level level, Player player, BlockPos screenPos) {
        UUID selected = AtpLinkStore.selectedTrain(player);
        if (selected != null)
            return selected;

        BlockPos module = AtpLinkStore.selectedAtp(player);
        if (module != null) {
            UUID linked = AtpLinkStore.trainFor(level, module);
            if (linked != null)
                return linked;
        }
        return DisplayBlockEntity.findTrainForDisplay(level, screenPos);
    }

    private static String trainName(UUID id) {
        if (Create.RAILWAYS != null && Create.RAILWAYS.trains != null) {
            Train train = Create.RAILWAYS.trains.get(id);
            if (train != null && train.name != null)
                return train.name.getString();
        }
        return id.toString().substring(0, 8);
    }

    private static void message(Player player, String text, boolean actionBar) {
        player.displayClientMessage(Component.literal(text).withStyle(ChatFormatting.RESET), actionBar);
    }
}
