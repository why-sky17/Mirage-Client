package com.corne.mirage.feature;

import com.corne.mirage.Mirage;
import com.corne.mirage.MirageConfig;
import com.corne.mirage.module.Modules;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Gated combat helpers. All three only run when the gate is ACTIVE (the caller checks), i.e. never on a blacklisted
 * server — the whole client is scoped to looking the part on the user's own SMP, not to a real competitive edge.
 *
 * <ul>
 *   <li><b>TriggerBot</b> — swings for you only once your crosshair is already on a living target and your attack is
 *       charged. No aim help.</li>
 *   <li><b>ShieldBreaker</b> — when <em>you</em> land a hit on a player who is actively blocking, it swaps your held
 *       sword to a hotbar axe so the same hit can disable the shield. It never attacks for you; you throw every hit.</li>
 *   <li><b>AimAssist</b> — a <em>soft</em> pull toward a selected target inside a tight FOV cone, by a configurable
 *       fraction of the remaining angle per tick. Never a hard lock: it nudges, you still aim.</li>
 * </ul>
 */
public final class Combat {

	/**
	 * AimAssist only helps against targets you have actually hit. {@code lastHit} maps an entity's UUID to the
	 * wall-clock time of your most recent hit on them; an entry older than {@link #HIT_MEMORY_MS} is forgotten, so
	 * if you stop hitting someone for 20s they are no longer a target. Written from {@code MultiPlayerGameModeMixin}
	 * (the attack call) and read in {@link #aimAssist}; both run on the client thread.
	 */
	private static final Map<UUID, Long> lastHit = new HashMap<>();
	private static final long HIT_MEMORY_MS = 20_000L;

	private Combat() {
	}

	private static long comboUntil;
	private static int comboPlayer;
	public static boolean reachAllowed(Player player){
		return Mirage.active(Modules.REACH) && (!MirageConfig.reachSprint || player.isSprinting())
				&& (!MirageConfig.reachCombo || player.getId()==comboPlayer && System.nanoTime()<comboUntil);
	}
	public static net.minecraft.world.phys.AABB pickBox(Entity e,net.minecraft.world.phys.AABB box){
		var local=Minecraft.getInstance().player;
		if(local==null || e==local || !e.level().isClientSide() || !Mirage.active(Modules.HITBOX))return box;
		if(com.corne.mirage.Practice.testPlayers()){
			return e instanceof Player?box.inflate(com.corne.mirage.Practice.hitboxExtra()):box;
		}
		if(!TrialTargets.matches(MirageConfig.hitboxTargets,e)
				|| MirageConfig.hbDistance>0 && local.distanceToSqr(e)>MirageConfig.hbDistance*MirageConfig.hbDistance)return box;
		var stack=local.getMainHandItem();
		if(MirageConfig.hbWeapon && !weapon(stack))return box;
		return box.inflate(box.getXsize()*MirageConfig.hitboxExtra/.6,
				box.getYsize()*MirageConfig.hbHeight/1.8,box.getZsize()*MirageConfig.hitboxExtra/.6);
	}

	public static void onAttack(Entity target) {
		if((target instanceof Player || target instanceof Mob) && Minecraft.getInstance().player!=null){
			comboPlayer=Minecraft.getInstance().player.getId();
			comboUntil=System.nanoTime()+1_000_000_000L;
		}
		if (!Mirage.active(Modules.AIMASSIST)) return;
		if ((target instanceof Player || target instanceof Mob) && !(target instanceof LocalPlayer)) {
			lastHit.put(target.getUUID(), System.currentTimeMillis());
		}
	}

	private static UUID tracking;
	private static double yawPull, pitchPull;

	public static void clearTargets() {
		comboUntil=0;
		lastHit.clear();
		tracking = null;
	}

	public static void tick(Minecraft mc) {
		LocalPlayer p = mc.player;
		if (p == null || mc.gameMode == null || mc.level == null || p.isSpectator()) {
			return;
		}
		if (Mirage.active(Modules.AUTO_TOTEM)) {
			AutoTotem.tick(mc, p);
			if (mc.gui.screen() instanceof net.minecraft.client.gui.screens.inventory.InventoryScreen) return;
		}
		if(Freecam.active() || VillagerCycle.running() || AutoCombat.occupied(p)){tracking=null;return;}
		triggerBot(mc, p);
		aimAssist(mc, p);
	}

	// ----- TriggerBot: a fully-charged swing when the crosshair already rests on a living target -----

	// Lead inside the visible box only. Keep actual crosshair, FOV and range gates.
	private static Vec3 predictedCenter(LocalPlayer p,LivingEntity target){
		double limit=Math.min(.18,target.getBoundingBox().getXsize()*.3);
		var step=target.position().subtract(target.getPosition(0f));
		return target.position().add(AutoPlan.leadMotion(step,AutoPlan.ping(p),0,limit));
	}

	private static void triggerBot(Minecraft mc, LocalPlayer p) {
		if (!Modules.TRIGGERBOT.enabled || Modules.locked(Modules.TRIGGERBOT) || p.isUsingItem()
				|| MirageConfig.triggerWeapon && !weapon(p.getMainHandItem())
				|| MirageConfig.triggerHold && !mc.options.keyAttack.isDown()) {
			return;
		}
		Entity target = mc.crosshairPickEntity;
		if (!(target instanceof LivingEntity living) || living == p || !living.isAlive()
				|| !TrialTargets.matches(MirageConfig.triggerTargets,living)
				|| MirageConfig.triggerAllies && p.isAlliedTo(living)
				|| MirageConfig.triggerShield && living.isBlocking()
				|| MirageConfig.triggerInvis && living.isInvisible()
				|| MirageConfig.triggerRange>0 && (p.distanceTo(living)>MirageConfig.triggerRange/10.0
					|| p.position().distanceTo(predictedCenter(p,living))>MirageConfig.triggerRange/10.0)) {
			return;
		}
		if (p.getAttackStrengthScale(0.0f) < 1.0f) {
			return; // only a full-charge hit, like a normal click
		}
		// Mirror the normal click's single swing. Game mode already resets attack strength.
		var animation = p.getMainHandItem().getAttackAnimation();
		mc.gameMode.attack(p, target);
		p.swing(net.minecraft.world.InteractionHand.MAIN_HAND, animation, false);
	}

	// ----- ShieldBreaker: swap the held sword to a hotbar axe while you hit a blocking player -----

	// Vanilla synchronizes the selected slot at the start of attack(), before sending the hit.
	public static void beforeAttack(Player attacker, Entity target) {
		if (!(attacker instanceof LocalPlayer p) || !Mirage.active(Modules.SHIELDBREAKER)
				|| p.isSpectator() || p.isUsingItem() || !(target instanceof Player other)
				|| other == p || !other.isAlive() || !other.isBlocking() || !isSword(p.getMainHandItem())) return;
		Vec3 facing = other.getViewVector(1.0f);
		if (!CombatAngles.facesAttacker(facing.x, facing.z, p.getX() - other.getX(), p.getZ() - other.getZ())) return;
		var expected=predictedCenter(p,other);
		if (!CombatAngles.facesAttacker(facing.x, facing.z, p.getX()-expected.x, p.getZ()-expected.z)) return;
		int axe = findHotbarAxe(p);
		if (axe < 0) return;
		int previous = p.getInventory().getSelectedSlot();
		p.getInventory().setSelectedSlot(axe);
		heldAxe = new AxeHold(p, previous, axe, System.nanoTime(), p.getInventory().getItem(previous).getItem());
		com.corne.mirage.hud.MirageHud.axeSelected(axe);
	}

	private static AxeHold heldAxe;

	private record AxeHold(LocalPlayer owner, int previous, int axe, long start, net.minecraft.world.item.Item sword) {}

	public static void afterAttack() {
		if (heldAxe != null && MirageConfig.axeHoldMs == 0) updateAxe(Minecraft.getInstance());
	}

	public static void updateAxe(Minecraft mc) {
		AxeHold hold = heldAxe;
		if (hold == null) return;
		var p = mc.player;
		if (p != hold.owner || p.level() != mc.level || !p.isAlive() || p.isSpectator()) {
			heldAxe = null;
			return;
		}
		var inv = p.getInventory();
		if (inv.getSelectedSlot() != hold.axe || inv.getItem(hold.previous).getItem() != hold.sword) {
			heldAxe = null;
			return;
		}
		if (System.nanoTime() - hold.start < MirageConfig.axeHoldMs * 1_000_000L && Mirage.active(Modules.SHIELDBREAKER)) return;
		heldAxe = null;
		inv.setSelectedSlot(hold.previous);
	}

	static boolean weapon(ItemStack stack) {
		return isSword(stack) || stack.is(h->h.is(ItemTags.AXES)) || stack.is(net.minecraft.world.item.Items.MACE)
				|| stack.is(net.minecraft.world.item.Items.TRIDENT);
	}

	static boolean isSword(ItemStack stack) {
		return !stack.isEmpty() && stack.is(h -> h.is(ItemTags.SWORDS));
	}

	private static int findHotbarAxe(LocalPlayer p) {
		for (int slot = 0; slot < net.minecraft.world.entity.player.Inventory.SELECTION_SIZE; slot++) {
			ItemStack s = p.getInventory().getItem(slot);
			if (!s.isEmpty() && s.is(h -> h.is(ItemTags.AXES))) {
				return slot;
			}
		}
		return -1;
	}

	// ----- AimAssist: a soft, FOV-limited pull toward an engaged target -----

	private static void aimAssist(Minecraft mc, LocalPlayer p) {
		UUID previous = tracking;
		tracking = null;
		if (!Modules.AIMASSIST.enabled) {
			lastHit.clear(); // off means off — forget everything, so flipping it on starts clean
			return;
		}
		if (p.isUsingItem() || mc.gui.screen() != null || mc.getCameraEntity() != p
				|| MirageConfig.aimWeapon && !weapon(p.getMainHandItem())
				|| MirageConfig.aimHold && !mc.options.keyAttack.isDown()) {
			return;
		}
		// Forget anyone you haven't hit in the last 20s — they stop being a target.
		long now = System.currentTimeMillis();
		lastHit.values().removeIf(t -> now - t > HIT_MEMORY_MS);
		if (lastHit.isEmpty()) {
			return; // nothing you've engaged recently, so nothing to assist
		}

		double fov = MirageConfig.aimFov;
		double range = MirageConfig.aimRange;
		Vec3 eye = p.getEyePosition(1.0f);
		float curYaw = p.getYRot();
		float curPitch = p.getXRot();

		double bestAngle = fov;
		double yawStep = 0, pitchStep = 0;
		for (Entity e : mc.level.entitiesForRendering()) {
			if (!(e instanceof LivingEntity other) || other == p || !other.isAlive() || other.isSpectator()
					|| MirageConfig.aimAllies && p.isAlliedTo(other)
					|| !lastHit.containsKey(other.getUUID()) || !TrialTargets.matches(MirageConfig.aimTargets, other)
					|| p.distanceTo(other) > range) continue;

			AABB bb = other.getBoundingBox();
			double inset = Math.min(0.25, bb.getYsize() * 0.15);
			double top = pitchTo(eye, new Vec3(other.getX(), bb.maxY - inset, other.getZ()));
			double bottom = pitchTo(eye, new Vec3(other.getX(), bb.minY + inset, other.getZ()));
			// Score the same correction we would apply. A chest-level aim needs no pitch change.
			double pitch = CombatAngles.pitchDelta(curPitch, top, bottom);
			double actualYaw = Mth.wrapDegrees(yawTo(eye, other.position()) - curYaw);
			if(Math.hypot(actualYaw,pitch)>=fov)continue;
			double yaw = Mth.wrapDegrees(yawTo(eye, predictedCenter(p,other)) - curYaw);
			double angle = Math.hypot(yaw, pitch);
			if (angle < bestAngle && p.hasLineOfSight(other)) {
				tracking = other.getUUID();
				bestAngle = angle;
				yawStep = yaw;
				pitchStep = pitch;
			}
		}
		if (tracking == null) return;
		boolean continuing = tracking.equals(previous);
		double strength = MirageConfig.aimStrength;
		yawPull = CombatAngles.ease(continuing ? yawPull : 0, yawStep * strength);
		pitchPull = CombatAngles.ease(continuing ? pitchPull : 0, pitchStep * strength);
		if (yawPull != 0) p.setYRot(curYaw + (float) yawPull);
		if (pitchPull != 0) p.setXRot(Mth.clamp(curPitch + (float) pitchPull, -90.0f, 90.0f));
	}

	private static double yawTo(Vec3 eye, Vec3 point) {
		double dx = point.x - eye.x;
		double dz = point.z - eye.z;
		return Math.toDegrees(Math.atan2(dz, dx)) - 90.0;
	}

	private static double pitchTo(Vec3 eye, Vec3 point) {
		double dx = point.x - eye.x;
		double dy = point.y - eye.y;
		double dz = point.z - eye.z;
		double horiz = Math.sqrt(dx * dx + dz * dz);
		return -Math.toDegrees(Math.atan2(dy, horiz));
	}
}
