package com.corne.mirage.mixin;

import com.corne.mirage.render.RenderCheats;
import com.corne.mirage.render.Chams;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Per-frame hook for the through-wall render cheats (Chams/ESP/Tracers/NameTags/Hitboxes/AntiInvis).
 *
 * <p>{@code finalizeGizmoCollection()} runs once per frame on the render thread and drains the per-frame gizmo
 * collector into the geometry that actually gets drawn this frame. Injecting at its HEAD lets us submit fresh
 * gizmos — at interpolated entity positions and from the live camera — right before they are collected, which
 * is what makes the markers track smoothly instead of stuttering at tick resolution. See {@link RenderCheats}.
 */
@Mixin(LevelRenderer.class)
public class LevelRendererMixin {
	@Shadow @Final private GameRenderer gameRenderer;
	@Shadow @Final private EntityRenderDispatcher entityRenderDispatcher;
	@Shadow @Final private LevelRenderState levelRenderState;
	@Unique private final Chams mirage$chams = new Chams();

	@Inject(method = "render", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
			target = "Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher$PreparedFrame;close()V"))
	private void mirage$drawChams(CallbackInfo ci) {
		mirage$chams.draw(gameRenderer, entityRenderDispatcher, levelRenderState);
	}

	@Inject(method = "close", at = @At("HEAD"))
	private void mirage$closeChams(CallbackInfo ci) { mirage$chams.close(); }

	@Inject(method = "finalizeGizmoCollection", at = @At("HEAD"))
	private void mirage$submitRenderCheats(CallbackInfo ci) {
		RenderCheats.submitPerFrame(Minecraft.getInstance());
	}
}
