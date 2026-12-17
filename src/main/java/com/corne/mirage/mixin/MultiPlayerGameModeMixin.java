package com.corne.mirage.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import org.spongepowered.asm.mixin.Unique;
import com.corne.mirage.feature.AutoEat;
import com.corne.mirage.feature.BreachSwap;
import com.corne.mirage.feature.Combat;
import com.corne.mirage.feature.WTap;

import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

/**
 * Records that you threw a hit at an entity, so AimAssist can limit itself to targets you have engaged.
 * {@code attack(Player, Entity)} is the exact call the client makes when you left-click an entity (and the one
 * TriggerBot makes), so HEAD here fires once per real hit. Select the axe before vanilla syncs the slot.
 */
@Mixin(MultiPlayerGameMode.class)
public abstract class MultiPlayerGameModeMixin {
	@Unique private BreachSwap mirage$borrowed;

	@Inject(method = "releaseUsingItem", at = @At("HEAD"), cancellable = true)
	private void mirage$keepEating(Player player, CallbackInfo ci) {
		if (player instanceof net.minecraft.client.player.LocalPlayer local && AutoEat.eating(local)) ci.cancel();
	}

	@Inject(method = "attack", at = @At("HEAD"))
	private void mirage$recordHit(Player player, Entity target, CallbackInfo ci) {
		Combat.beforeAttack(player, target);
		Combat.onAttack(target);
		WTap.onAttack(player, target);
		mirage$borrowed = BreachSwap.begin(player, target);
	}

	@Inject(method = "attack", at = @At("RETURN"))
	private void mirage$restoreSword(Player player, Entity target, CallbackInfo ci) {
		BreachSwap swap = mirage$borrowed;
		mirage$borrowed = null;
		if (swap != null) swap.scheduleReturn();
		Combat.afterAttack();
	}
}
