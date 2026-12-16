package com.corne.mirage.mixin;

import com.corne.mirage.feature.HitEffects;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ParticleEngine.class)
public abstract class HitEffectsMixin {
	// Both LocalPlayer.crit/magicCrit and ClientPacketListener.handleAnimate use this overload.
	@Inject(method = "createTrackingEmitter(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/core/particles/ParticleOptions;)V",
			at = @At("HEAD"), cancellable = true)
	private void mirage$replaceCrit(Entity target, ParticleOptions particle, CallbackInfo ci) {
		if (HitEffects.replaces(particle)) {
			HitEffects.burst(target, true);
			ci.cancel();
		}
	}
}
