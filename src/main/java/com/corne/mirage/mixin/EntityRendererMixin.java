package com.corne.mirage.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.corne.mirage.Mirage;
import com.corne.mirage.module.Modules;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

/**
 * AntiInvis — draw invisible <b>players</b> as if they were not invisible (the user's ask: "just draw the player
 * like if it wasn't invis", not a white box). At the tail of {@code EntityRenderer.createRenderState}, where the
 * render state is built and still tied to the entity, flip the invisibility flags off so the normal, fully
 * textured model draws:
 * <ul>
 *   <li>{@code state.isInvisible = false} — {@code isBodyVisible()} is {@code !isInvisible}, so the body draws
 *       with its real skin/armour instead of the bare invisible path.</li>
 *   <li>{@code LivingEntityRenderState.isInvisibleToPlayer = false} — drops the translucent "ghost" path a
 *       same-team invisible would take.</li>
 * </ul>
 *
 * <p>No tint and <b>no vanilla outline</b>: the glow outline is a full-screen post-process pass that crashes the
 * driver on 26.3 (why Mirage's other markers are gizmos), so revealing is a plain solid body in line of sight —
 * exactly a normal player. Your <em>own</em> body is left alone: forcing the local player to render while the
 * camera sits on its eyes is the one case that lags the frame rate (Skybase's measured finding).
 */
@Mixin(EntityRenderer.class)
public abstract class EntityRendererMixin {

	@Inject(method = "createRenderState(Lnet/minecraft/world/entity/Entity;F)Lnet/minecraft/client/renderer/entity/state/EntityRenderState;",
			at = @At("RETURN"))
	private void mirage$revealInvisible(Entity entity, float partialTick,
			CallbackInfoReturnable<EntityRenderState> cir) {
		if (!Modules.ANTIINVIS.enabled || !Mirage.cheatsActive()) {
			return;
		}
		if (!(entity instanceof Player) || entity == Minecraft.getInstance().player) {
			return; // players only, and never force-render your own body (first-person self is the lag case)
		}
		EntityRenderState state = cir.getReturnValue();
		if (!state.isInvisible) {
			return; // only reveal the ones that are actually hidden
		}
		state.isInvisible = false;
		if (state instanceof LivingEntityRenderState living) {
			living.isInvisibleToPlayer = false;
		}
	}
}
