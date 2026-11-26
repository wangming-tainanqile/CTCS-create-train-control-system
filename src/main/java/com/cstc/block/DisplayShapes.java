package com.cstc.block;

import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Collision and selection boxes matching the 2px thin panel model, so the
 * screen does not behave like a full block (that mismatch is what looked like
 * "walking through" the panel).
 */
public final class DisplayShapes {

    private static final VoxelShape NORTH = Block.box(0, 0, 0, 16, 16, 2);
    private static final VoxelShape SOUTH = Block.box(0, 0, 14, 16, 16, 16);
    private static final VoxelShape WEST = Block.box(0, 0, 0, 2, 16, 16);
    private static final VoxelShape EAST = Block.box(14, 0, 0, 16, 16, 16);

    private DisplayShapes() {
    }

    public static VoxelShape of(BlockState state) {
        Direction facing = state.getOptionalValue(HorizontalDirectionalBlock.FACING).orElse(Direction.NORTH);
        return switch (facing) {
            case SOUTH -> SOUTH;
            case WEST -> WEST;
            case EAST -> EAST;
            default -> NORTH;
        };
    }
}
