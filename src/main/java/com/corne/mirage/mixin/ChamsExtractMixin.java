package com.corne.mirage.mixin;

import com.corne.mirage.render.Chams;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelExtractor.class)
public abstract class ChamsExtractMixin {
	@Inject(method = "extractVisibleEntities", at = @At("TAIL"))
	private void mirage$extractChams(Camera camera, Frustum frustum, DeltaTracker delta,
			LevelRenderState state, CallbackInfo ci) {
		Chams.extract(camera, frustum, delta, state);
	}
}
