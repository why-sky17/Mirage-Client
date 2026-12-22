package com.corne.mirage.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.corne.mirage.Mirage;
import com.corne.mirage.MirageConfig;
import com.corne.mirage.module.Modules;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;

/**
 * Reach. {@code entityInteractionRange()} is the distance {@code LocalPlayer.raycastHitResult} sweeps for an
 * entity to attack (verified by disassembly: the pick path calls it directly). Adding a little to the player's
 * value lets you hit from slightly further.
 *
 * <p><b>Match by UUID, not instance.</b> The mixin is on {@code Player} — the shared superclass of the client's
 * {@code LocalPlayer} and the integrated server's {@code ServerPlayer}. In singleplayer both exist in this JVM
 * and both validate the attack: if only the client copy's range is extended, the integrated server still checks
 * the hit against the un-extended server copy and <em>rejects</em> it, so reach does nothing. Comparing by UUID
 * extends both copies of <em>you</em>, so the hit lands. On a real multiplayer server only the client is modded,
 * so this still only reaches as far as that server will allow — exactly what the AC-risk note warns about.
 *
 * <p>Conservative on purpose — the extra defaults to 0.5 (~3.5 blocks), capped at +1.0 (4.0 total).
 */
@Mixin(Player.class)
public abstract class PlayerReachMixin {

	@Inject(method = "blockInteractionRange", at = @At("RETURN"), cancellable = true)
	private void mirage$blockReach(CallbackInfoReturnable<Double> cir) {
		Player self = (Player)(Object)this;
		var local = Minecraft.getInstance().player;
		if(local!=null && self.getUUID().equals(local.getUUID()) && com.corne.mirage.feature.Combat.reachAllowed(local))
			cir.setReturnValue(cir.getReturnValueD()+MirageConfig.blockExtra);
	}

	@Inject(method = "entityInteractionRange", at = @At("RETURN"), cancellable = true)
	private void mirage$reach(CallbackInfoReturnable<Double> cir) {
		Player self = (Player) (Object) this;
		Player local = Minecraft.getInstance().player;
		if (local == null || !self.getUUID().equals(local.getUUID())) {
			return;
		}
		if (com.corne.mirage.feature.Combat.reachAllowed(local)) {
			cir.setReturnValue(cir.getReturnValueD() + com.corne.mirage.Practice.reachExtra());
		}
	}
}
