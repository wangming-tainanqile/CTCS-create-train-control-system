package com.cstc.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.material.MapColor;

/** A module block that must be assembled into a train to unlock ATP features. */
public class AtpModuleBlock extends Block {

    public static final MapCodec<AtpModuleBlock> CODEC = simpleCodec(AtpModuleBlock::new);

    public AtpModuleBlock(Properties properties) {
        super(properties);
    }

    public AtpModuleBlock() {
        this(Properties.of()
                .mapColor(MapColor.COLOR_CYAN)
                .strength(2.0F)
                .sound(SoundType.METAL));
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }
}
