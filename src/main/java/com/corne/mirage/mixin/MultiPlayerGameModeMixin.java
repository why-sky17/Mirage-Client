package com.corne.mirage.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import org.spongepowered.asm.mixin.Unique;
import com.corne.mirage.feature.AutoEat;
import com.corne.mirage.feature.AutoCombat;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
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
	@Unique private Item mirage$item;
	@Unique private BlockPos mirage$placement;

	@Inject(method = "useItemOn", at = @At("HEAD"), cancellable = true)
	private void mirage$beforeUse(LocalPlayer player, InteractionHand hand, BlockHitResult hit,
			CallbackInfoReturnable<InteractionResult> ci) {
		mirage$item=null;
		if(AutoCombat.busy(player)){
			ci.setReturnValue(InteractionResult.FAIL);
			return;
		}
		if(hand!=InteractionHand.MAIN_HAND)return;
		Item item=player.getMainHandItem().getItem();
		if(item!=Items.RAIL && item!=Items.RESPAWN_ANCHOR && item!=Items.END_CRYSTAL)return;
		if(item==Items.END_CRYSTAL && !AutoCombat.allowCrystal(player,hit.getBlockPos())){
			ci.setReturnValue(InteractionResult.FAIL);
			return;
		}
		mirage$item=item;
		BlockPos pos=hit.getBlockPos();
		mirage$placement=item==Items.END_CRYSTAL?pos.above():
				player.level().getBlockState(pos).canBeReplaced()?pos:pos.relative(hit.getDirection());
	}

	@Inject(method = "useItemOn", at = @At("RETURN"))
	private void mirage$afterUse(LocalPlayer player, InteractionHand hand, BlockHitResult hit,
			CallbackInfoReturnable<InteractionResult> ci) {
		if(mirage$item!=null && ci.getReturnValue().consumesAction())AutoCombat.placed(player,mirage$item,mirage$placement);
		mirage$item=null;
	}

	@Inject(method = "releaseUsingItem", at = @At("HEAD"), cancellable = true)
	private void mirage$keepEating(Player player, CallbackInfo ci) {
		if ((com.corne.mirage.Practice.holding("autocart") && player.getUseItem().is(net.minecraft.world.item.Items.BOW)) || AutoCombat.keepDrawing(player)
                || AutoCombat.keepCharging(player) || player instanceof LocalPlayer local && AutoEat.eating(local)) ci.cancel();
		else AutoCombat.release(player);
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
		AutoCombat.hit(player,target);
	}
}
