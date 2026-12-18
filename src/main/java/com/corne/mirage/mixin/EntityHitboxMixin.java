package com.corne.mirage.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.corne.mirage.Mirage;
import com.corne.mirage.MirageConfig;
import com.corne.mirage.feature.TrialTargets;
import com.corne.mirage.module.Modules;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;

/**
 * Hitboxes. {@code getPickRadius()} is the amount an entity's bounding box is inflated by when a ray is tested
 * against it (verified: {@code ProjectileUtil} reads it during the entity hit scan). Adding a little makes
 * entities slightly easier to click onto.
 *
 * <p>The local player is excluded (you do not pick yourself), and the inflation defaults to a tiny 0.10. Beyond
 * a small value the server sees you "hit" empty space beside the model — a miss to it, and a flag — which is why
 * the module warns and the value is capped low.
 */
@Mixin(Entity.class)
public abstract class EntityHitboxMixin {

	@Inject(method = "getPickRadius", at = @At("RETURN"), cancellable = true)
	private void mirage$hitbox(CallbackInfoReturnable<Float> cir) {
		Entity self = (Entity) (Object) this;
		Entity local = Minecraft.getInstance().player;
		// Never inflate either copy of yourself (client or integrated-server), so nothing picks you more easily.
		if (local != null && self.getUUID().equals(local.getUUID())) {
			return;
		}
		if (Mirage.active(Modules.HITBOX) && self.level().isClientSide()
				&& (com.corne.mirage.Practice.testPlayers() ? self instanceof net.minecraft.world.entity.player.Player
                        : TrialTargets.matches(MirageConfig.hitboxTargets, self))) {
			cir.setReturnValue((float) (cir.getReturnValueF() + com.corne.mirage.Practice.hitboxExtra()));
		}
	}
}
