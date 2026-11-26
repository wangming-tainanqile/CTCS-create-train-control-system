package com.cstc.block;

import com.cstc.network.DisplayPackets;
import com.simibubi.create.api.behaviour.interaction.MovingInteractionBehaviour;
import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import com.simibubi.create.content.trains.entity.Train;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.network.PacketDistributor;

/** Lets players right-click a display block that has been assembled into a train. */
public class DisplayInteractionBehaviour extends MovingInteractionBehaviour {

    private final boolean station;

    public DisplayInteractionBehaviour(boolean station) {
        this.station = station;
    }

    @Override
    public boolean handlePlayerInteraction(Player player, InteractionHand hand, BlockPos localPos,
                                           AbstractContraptionEntity contraptionEntity) {
        if (!(contraptionEntity instanceof CarriageContraptionEntity carriageEntity))
            return false;

        // Create only forwards the click to the server when this returns true.
        // On the client, acknowledge it so the server-side call can open the screen.
        if (player.level().isClientSide)
            return true;

        Train train = carriageEntity.getCarriage() == null ? null : carriageEntity.getCarriage().train;
        if (train == null || !(player instanceof ServerPlayer serverPlayer))
            return false;
        PacketDistributor.sendToPlayer(serverPlayer,
                station ? DisplayPackets.station(train, player.level())
                        : DisplayPackets.speed(train, player.level()));
        return true;
    }
}
