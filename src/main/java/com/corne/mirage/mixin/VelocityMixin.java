package com.corne.mirage.mixin;

import java.util.Random;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import com.corne.mirage.Mirage;
import com.corne.mirage.MirageConfig;
import com.corne.mirage.module.Modules;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * Velocity (anti-knockback). On a server the knockback you take arrives as a motion packet, and
 * {@code ClientPacketListener.handleSetEntityMotion} applies it with {@code entity.lerpMotion(movement)}
 * (verified by disassembly). Redirecting that one call lets us scale the motion — but only when it is the local
 * player's own knockback, so nothing else about the world's physics changes.
 *
 * <p>Conservative on purpose. The kept fraction defaults to 80%/90% (a small reduction, not a flat zero) and is
 * jittered a few percent per hit, because taking exactly no knockback every time is the obvious anticheat tell.
 * Full cancel (0%) is available but is what the module's AC-risk note warns against.
 */
@Mixin(ClientPacketListener.class)
public abstract class VelocityMixin {

	private static final Random MIRAGE_RNG = new Random();

	@Redirect(method = "handleSetEntityMotion",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;lerpMotion(Lnet/minecraft/world/phys/Vec3;)V"))
	private void mirage$velocity(Entity entity, Vec3 motion) {
		if (Mirage.active(Modules.VELOCITY) && entity == Minecraft.getInstance().player
				&& (entity.onGround() ? MirageConfig.velGround : MirageConfig.velAir)
				&& (!MirageConfig.velSkipLiquid || !entity.isInWater() && !entity.isInLava())
				&& (!MirageConfig.velSkipSneak || !entity.isShiftKeyDown())) {
			double h = frac(MirageConfig.velHorizontal);
			double v = frac(MirageConfig.velVertical);
			entity.lerpMotion(new Vec3(motion.x * h, motion.y * v, motion.z * h));
		} else {
			entity.lerpMotion(motion);
		}
	}

	/** Percent-kept to a fraction, with a small per-hit jitter so the reduction is never a flat constant. */
	private static double frac(int percent) {
		double f = percent / 100.0;
		if (MirageConfig.velJitter) {
			f += (MIRAGE_RNG.nextDouble() - 0.5) * 0.10; // +/- 5%
		}
		return Math.max(0.0, Math.min(1.0, f));
	}
}
