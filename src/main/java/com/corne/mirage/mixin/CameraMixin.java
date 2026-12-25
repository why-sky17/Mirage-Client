package com.corne.mirage.mixin;

import com.corne.mirage.feature.Freecam;

import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Move Freecam after vanilla alignment, before the camera calculates FOV and terrain visibility. */
@Mixin(Camera.class)
public abstract class CameraMixin {

	@Shadow
	protected abstract void setPosition(Vec3 pos);

	@Shadow protected abstract void setRotation(float yaw,float pitch);

	@Inject(method = "update", at = @At("TAIL"))
	private void mirage$cameraActions(DeltaTracker delta, CallbackInfo ci) {
		var mc = Minecraft.getInstance();
		if (mc.isSameThread()) {
            com.corne.mirage.feature.VillagerCycle.frame();
			com.corne.mirage.feature.Combat.updateAxe(mc);
			com.corne.mirage.feature.BreachSwap.tick(mc);
		}
		com.corne.mirage.feature.AutoCombat.camera(mc,this::setRotation);
        com.corne.mirage.feature.PotionRun.camera(mc,this::setRotation);
	}

	@Inject(method = "alignWithEntity", at = @At("TAIL"))
	private void mirage$freecam(CallbackInfo ci) {
		if (Freecam.active()) {
			Freecam.frame(Minecraft.getInstance());
			setRotation(Freecam.yaw(),Freecam.pitch());
			setPosition(Freecam.position());
		}
	}
}
