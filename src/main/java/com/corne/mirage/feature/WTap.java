package com.corne.mirage.feature;

import com.corne.mirage.Mirage;
import com.corne.mirage.MirageConfig;
import com.corne.mirage.module.Modules;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.entity.player.Player;

/** Snapshot sprint before vanilla attacks. Never latch a key or carry a tap across respawns. */
public final class WTap {
	private static final WeakHashMap<LocalPlayer, Tap> taps = new WeakHashMap<>();

	private WTap() {}

	public static void cancel() { taps.clear(); }

	public static void onAttack(Player player, Entity target) {
		if (player instanceof LocalPlayer local && target instanceof LivingEntity && target != player
				&& player.isSprinting() && local.input.hasForwardImpulse() && Mirage.active(Modules.WTAP)
				&& (!MirageConfig.tapGround || player.onGround())
				&& (!MirageConfig.tapWeapon || Combat.weapon(player.getMainHandItem()))
				&& (!MirageConfig.tapAllies || !player.isAlliedTo(target))
				&& TrialTargets.matches(MirageConfig.tapTargets,target)) {
			taps.computeIfAbsent(local, ignored -> new Tap()).arm(target.getUUID(), player.tickCount,AutoPlan.ping(local));
		}
	}

	public static void confirm(LocalPlayer player, Entity target) {
		Tap tap = taps.get(player);
		if (tap != null) tap.confirm(target.getUUID(), player.tickCount);
	}

	public static Input input(Minecraft mc, Input keys) {
		LocalPlayer p = mc.player;
		Tap tap = taps.get(p);
		if (tap == null) return keys;
		if (!Mirage.active(Modules.WTAP) || mc.gui.screen() != null || Freecam.active() || !p.isAlive()
				|| p.isSpectator() || p.isPassenger() || p.isUsingItem() || p.isSwimming() || p.getAbilities().flying) {
			taps.remove(p);
			return keys;
		}
		Input result = tap.next(keys, p.tickCount);
		if (tap.target == null) taps.remove(p);
		return result;
	}

	public static final class Tap {
		private UUID target;
		private int armedAt,window;
		private boolean confirmed;
		private int resumeAt = -1;

		public void arm(UUID id, int tick) { arm(id,tick,0); }

		public void arm(UUID id,int tick,int ping) {
			if (confirmed) return;
			target = id;
			armedAt = tick;
			window=10+AutoPlan.latencyTicks(ping);
		}

		public void confirm(UUID id, int tick) {
			if (id.equals(target) && tick - armedAt <= window) confirmed = true;
		}

		public Input next(Input keys, int tick) {
			if (!keys.forward() || keys.backward() || keys.shift() || (!confirmed && tick - armedAt > window)) {
				target = null;
				confirmed = false;
				resumeAt = -1;
				return keys;
			}
			if (!confirmed) return keys;
			if(resumeAt<0)resumeAt=tick+MirageConfig.tapTicks;
			boolean restore = tick>=resumeAt;
			if (restore) {
				target = null;
				confirmed = false;
				resumeAt = -1;
			}
			return new Input(restore, false, keys.left(), keys.right(), keys.jump(), false, restore);
		}
	}
}
