package com.corne.mirage.mixin;

import com.corne.mirage.module.Modules;

import com.mojang.blaze3d.vertex.PoseStack;

import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Two client-only camera tweaks, both pure view-matrix maths with no packets (nothing a server can see):
 * <ul>
 *   <li><b>NoHurtCam</b> cancels {@code bobHurt}, the red damage tilt/shake when you take a hit.</li>
 *   <li><b>NoBob</b> cancels {@code bobView}, the walking hand/camera sway.</li>
 * </ul>
 * Both are cancelled at HEAD only while their module is on; flip the module off and the vanilla motion returns.
 */
@Mixin(GameRenderer.class)
public class GameRendererMixin {

	@Inject(method = "bobHurt", at = @At("HEAD"), cancellable = true)
	private void mirage$noHurtCam(CameraRenderState state, PoseStack pose, CallbackInfo ci) {
		if (Modules.NOHURTCAM.enabled) {
			ci.cancel();
		}
	}

	@Inject(method = "bobView", at = @At("HEAD"), cancellable = true)
	private void mirage$noBob(CameraRenderState state, PoseStack pose, CallbackInfo ci) {
		if (Modules.NOBOB.enabled) {
			ci.cancel();
		}
	}
}
