package com.cstc.block;

import com.cstc.network.ClientboundOpenTrainComputerPacket;
import com.cstc.train.TrainModules;
import com.cstc.train.TrainProfile;
import com.cstc.train.TrainProfileStore;
import com.simibubi.create.api.behaviour.interaction.MovingInteractionBehaviour;
import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import com.simibubi.create.content.trains.entity.Train;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Opens the train computer screen when a computer assembled into a train is
 * right-clicked. This is what makes per-carriage tuning reachable while riding:
 * the screen edits the profile of the train you are actually sitting on.
 */
public class TrainComputerInteractionBehaviour extends MovingInteractionBehaviour {

    @Override
    public boolean handlePlayerInteraction(Player player, InteractionHand hand, BlockPos localPos,
                                           AbstractContraptionEntity contraptionEntity) {
        if (!(contraptionEntity instanceof CarriageContraptionEntity carriageEntity))
            return false;

        // Create only talks to the server when this returns true on the client.
        if (player.level().isClientSide)
            return true;

        Train train = carriageEntity.getCarriage() == null ? null : carriageEntity.getCarriage().train;
        if (train == null || train.id == null || !(player instanceof ServerPlayer serverPlayer))
            return false;

        TrainProfile profile = TrainProfileStore.getOrCreate(train.id);
        boolean atpInstalled = TrainModules.hasAtp(train, player.level());
        String name = train.name != null ? train.name.getString() : train.id.toString();
        PacketDistributor.sendToPlayer(serverPlayer,
                new ClientboundOpenTrainComputerPacket(train.id, name,
                        profile.acceleration, profile.maxSpeedKmh,
                        profile.startSound.ordinal(), profile.runSound.ordinal(),
                        profile.customSoundId, atpInstalled, profile.priority));
        return true;
    }
}
