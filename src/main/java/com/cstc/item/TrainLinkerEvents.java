package com.cstc.item;

import com.cstc.CSTCMod;
import com.cstc.train.AtpLinkStore;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import com.simibubi.create.content.trains.entity.Train;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/** Lets the linker item bind an ATP module to a train by right-clicking the train itself. */
@EventBusSubscriber(modid = CSTCMod.MODID)
public final class TrainLinkerEvents {

    private TrainLinkerEvents() {
    }

    @SubscribeEvent
    public static void onEntityInteract(PlayerInteractEvent.EntityInteract event) {
        if (!(event.getItemStack().getItem() instanceof TrainLinkerItem))
            return;
        if (!(event.getTarget() instanceof CarriageContraptionEntity carriage))
            return;

        event.setCanceled(true);
        if (event.getLevel().isClientSide)
            return;

        Player player = event.getEntity();
        Train train = carriage.getCarriage() == null ? null : carriage.getCarriage().train;
        if (train == null || train.id == null) {
            player.displayClientMessage(Component.literal("§c[CTCS] 这节车厢没有连接列车"), true);
            return;
        }

        String name = train.name != null ? train.name.getString() : train.id.toString().substring(0, 8);
        AtpLinkStore.selectTrain(player, train.id);

        BlockPos module = AtpLinkStore.selectedAtp(player);
        if (module == null) {
            player.displayClientMessage(Component.literal(
                    "§b[CTCS] 已选中列车 " + name + "，现在右击 ATP 模块"), true);
            return;
        }

        AtpLinkStore.link(event.getLevel(), module, train.id);
        player.displayClientMessage(Component.literal(
                "§a[CTCS] ATP 模块已连接到列车 " + name + "，现在右击显示屏"), true);
    }
}
