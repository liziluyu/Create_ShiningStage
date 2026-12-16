package com.shiningstage.create_shining_stage.camera;

import com.simibubi.create.foundation.blockEntity.behaviour.ValueBoxTransform;

import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Places the camera range value box on the face opposite the lens. */
public class CameraRangeValueBoxTransform extends ValueBoxTransform.Sided {
    @Override
    protected Vec3 getSouthLocation() {
        return new Vec3(0.5, 0.5, 15.5 / 16.0);
    }

    @Override
    protected boolean isSideActive(BlockState state, Direction direction) {
        return state.getValue(CameraBlock.FACING).getOpposite() == direction;
    }
}
