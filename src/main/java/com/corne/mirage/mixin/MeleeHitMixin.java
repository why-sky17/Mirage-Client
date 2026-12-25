package com.corne.mirage.mixin;

import com.corne.mirage.feature.WTap;
import com.corne.mirage.feature.HitEffects;
import com.corne.mirage.feature.AutoLog;
import com.corne.mirage.feature.KillEffects;
import com.corne.mirage.module.Modules;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundDamageEventPacket;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
public abstract class MeleeHitMixin {
    @Inject(method = "handleExplosion", at = @At("TAIL"))
    private void mirage$cartBlast(net.minecraft.network.protocol.game.ClientboundExplodePacket packet, CallbackInfo ci) {
        com.corne.mirage.feature.CartArmor.explosion(packet.center());
    }

	@Inject(method = "handleDamageEvent", at = @At("TAIL"))
	private void mirage$meleeHit(ClientboundDamageEventPacket packet, CallbackInfo ci) {
		if (!Modules.WTAP.enabled && !Modules.HIT_EFFECTS.enabled && !Modules.KILL_EFFECTS.enabled) return;
		var mc = Minecraft.getInstance();
		var player = mc.player;
		if (player == null || mc.level == null) return;
		if (!(mc.level.getEntity(packet.entityId()) instanceof LivingEntity target) || target == player) return;
		boolean local = packet.sourceCauseId() == player.getId();
		KillEffects.damage(target, local);
		if (!local || packet.sourceDirectId() != player.getId()) return;
		if (!packet.sourceType().is(DamageTypes.PLAYER_ATTACK) && !packet.sourceType().is(DamageTypes.MACE_SMASH)) return;
		if (Modules.WTAP.enabled) WTap.confirm(player, target);
		HitEffects.burst(target, false);
	}

	@Inject(method = "handleEntityEvent", at = @At("TAIL"))
	private void mirage$killEffect(ClientboundEntityEventPacket packet, CallbackInfo ci) {
		var level = Minecraft.getInstance().level;
		if (level == null) return;
		var entity = packet.getEntity(level);
		if (packet.getEventId() == net.minecraft.world.entity.EntityEvent.PROTECTED_FROM_DEATH
				&& entity != null && entity == Minecraft.getInstance().player) AutoLog.popped(Minecraft.getInstance());
		if (Modules.KILL_EFFECTS.enabled) KillEffects.event(entity, packet.getEventId());
	}
}
