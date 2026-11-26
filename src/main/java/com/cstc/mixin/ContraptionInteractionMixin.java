package com.cstc.mixin;

import com.cstc.block.StationDisplayBlock;
import com.cstc.block.TrainDisplayBlock;
import com.cstc.network.DisplayPackets;
import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.simibubi.create.content.contraptions.Contraption;
import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import com.simibubi.create.content.trains.entity.Train;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.neoforged.neoforge.network.PacketDistributor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Makes right-clicking a display block assembled onto a train open its screen.
 *
 * Create's client handler only forwards the click to the server when
 * {@code handlePlayerInteraction} returns {@code true}. On the client we must
 * therefore acknowledge the click; on the server we build and send the packet.
 * Detecting the block from the contraption's captured block map avoids relying
 * on interaction-behaviour registration order.
 */
@Mixin(AbstractContraptionEntity.class)
public class ContraptionInteractionMixin {

    @Inject(method = "handlePlayerInteraction", at = @At("HEAD"), cancellable = true)
    private void cstc$openDisplayOnTrain(Player player, BlockPos localPos, Direction side,
                                         InteractionHand hand, CallbackInfoReturnable<Boolean> cir) {
        AbstractContraptionEntity self = (AbstractContraptionEntity) (Object) this;
        if (!(self instanceof CarriageContraptionEntity carriageEntity))
            return;

        Contraption contraption = self.getContraption();
        if (contraption == null)
            return;
        StructureTemplate.StructureBlockInfo info = contraption.getBlocks().get(localPos);
        if (info == null)
            return;
        BlockState state = info.state();
        boolean station = state.getBlock() instanceof StationDisplayBlock;
        boolean speed = state.getBlock() instanceof TrainDisplayBlock;
        if (!station && !speed)
            return;

        // Client: acknowledge so Create forwards the interaction to the server.
        if (player.level().isClientSide) {
            cir.setReturnValue(true);
            return;
        }

        // Server: send the full data snapshot that opens/refreshes the screen.
        if (!(player instanceof ServerPlayer serverPlayer))
            return;
        Carriage carriage = carriageEntity.getCarriage();
        Train train = carriage == null ? null : carriage.train;
        if (train == null)
            return;
        PacketDistributor.sendToPlayer(serverPlayer,
                station ? DisplayPackets.station(train, player.level())
                        : DisplayPackets.speed(train, player.level()));
        cir.setReturnValue(true);
    }
}
