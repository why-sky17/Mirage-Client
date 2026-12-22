package com.corne.mirage.mixin;

import com.corne.mirage.render.Chams;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.util.ARGB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LivingEntityRenderer.class)
public abstract class ModelTintMixin {
	@ModifyExpressionValue(method="submit",at=@At(value="INVOKE",
			target="Lnet/minecraft/client/renderer/entity/LivingEntityRenderer;getModelTint(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;)I"))
	private int mirage$surface(int original,LivingEntityRenderState state){
		int tint=((Chams.ColorState)state).mirage$color();
		return tint==-1?original:ARGB.multiply(original,tint);
	}
}
