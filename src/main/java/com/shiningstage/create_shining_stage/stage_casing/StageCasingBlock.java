package com.shiningstage.create_shining_stage.stage_casing;

import com.mojang.serialization.MapCodec;
import com.simibubi.create.content.equipment.wrench.IWrenchable;

import net.minecraft.world.level.block.Block;

/** A plain stage casing that also supports Create's sneak-wrench removal. */
public class StageCasingBlock extends Block implements IWrenchable {
    public static final MapCodec<StageCasingBlock> CODEC = simpleCodec(StageCasingBlock::new);

    public StageCasingBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }
}
