package com.corne.mirage.mixin;

import com.corne.mirage.render.Chams;
import java.util.ArrayList;
import net.minecraft.client.renderer.block.MovingBlockRenderState;
import java.util.List;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(LevelRenderState.class)
public abstract class ChamsFrameMixin implements Chams.Frame {
	@Unique private final List<BlockEntityRenderState> mirage$special = new ArrayList<>();
	@Override public List<BlockEntityRenderState> mirage$special(){return mirage$special;}
	@Unique private final List<MovingBlockRenderState> mirage$blocks = new ArrayList<>();
	@Override public List<MovingBlockRenderState> mirage$blocks(){return mirage$blocks;}
	@Unique private final List<EntityRenderState> mirage$chams = new ArrayList<>();
	@Override public List<EntityRenderState> mirage$models() { return mirage$chams; }
}
