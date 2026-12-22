package com.corne.mirage.mixin;

import com.corne.mirage.render.Chams;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(LivingEntityRenderState.class)
public abstract class ModelColorMixin implements Chams.ColorState {
	@Unique private int mirage$tint=-1;
	@Override public void mirage$color(int color){mirage$tint=color;}
	@Override public int mirage$color(){return mirage$tint;}
}
