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

/**
 * Moves the rendering camera when freecam is on. Injected at TAIL of {@code Camera.update(DeltaTracker)} — the
 * once-per-frame camera update — so vanilla has already applied the player's rotation and only the position is
 * replaced, which leaves mouse-look working. {@code setPosition(Vec3)} is protected, so it is shadowed.
 */
@Mixin(Camera.class)
public abstract class CameraMixin {

	@Shadow
	protected abstract void setPosition(Vec3 pos);

	@Shadow protected abstract void setRotation(float yaw,float pitch);

	@Inject(method = "update", at = @At("TAIL"))
	private void mirage$freecam(DeltaTracker delta, CallbackInfo ci) {
		var mc = Minecraft.getInstance();
		if (mc.isSameThread()) {
			com.corne.mirage.feature.Combat.updateAxe(mc);
			com.corne.mirage.feature.BreachSwap.tick(mc);
		}
		com.corne.mirage.feature.AutoCombat.camera(mc,this::setRotation);
		if (Freecam.active()) {
			Freecam.frame(Minecraft.getInstance());
			setPosition(Freecam.position());
		}
	}
}
