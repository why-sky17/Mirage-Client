package com.corne.mirage.feature;

import com.corne.mirage.module.Modules;
import java.util.ArrayDeque;
import java.util.WeakHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityEvent;
import net.minecraft.world.phys.Vec3;

/** Match the server's death event to its most recent damage cause, including projectiles. */
public final class KillEffects {
	private static final Credit<Entity> credit = new Credit<>();
	private static final ArrayDeque<Spiral> active = new ArrayDeque<>();
	private record Spiral(Vec3 base, long start) {}
	private static ClientLevel world;

	private KillEffects() {}

	public static void damage(Entity target, boolean local) {
		if (Modules.KILL_EFFECTS.enabled) credit.damage(target, local, target.level().getGameTime());
	}

	public static void event(Entity target, byte event) {
		if (target == null || !Modules.KILL_EFFECTS.enabled) return;
		long now = target.level().getGameTime();
		if (event == EntityEvent.PROTECTED_FROM_DEATH) credit.damage(target, false, now);
		if (event != EntityEvent.DEATH || !credit.consume(target, now)) return;
		if (active.size() >= 8) active.removeFirst();
		active.addLast(new Spiral(target.position(), now));
	}

	public static void tick(Minecraft mc) {
		if (mc.level != world || !Modules.KILL_EFFECTS.enabled) {
			world = mc.level;
			active.clear();
			credit.hits.clear();
		}
		if (world == null || active.isEmpty()) return;
		long now = world.getGameTime();
		active.removeIf(s -> now < s.start || now - s.start >= 14);
		for (var s : active) {
			int age = (int) (now - s.start);
			// Two narrowing strands converge in a small star above the defeated entity.
			for (int i = 0; i < 6; i++) {
				double t = (age + (i / 2) / 3.0) / 14;
				double angle = 3 * Math.PI * t + (i % 2) * Math.PI;
				double r = 0.72 * (1 - t);
				Vec3 point = s.base.add(r * Math.cos(angle), 0.1 + t * 2.45, r * Math.sin(angle));
				HitEffects.spark(mc, point, 0, 0.055, 0, i % 2 == 0 ? 0.1f : 0.55f, 1.65f, 9, false);
			}
			if (age == 13) for (int i = 0; i < 12; i++) {
				double angle = i * Math.PI / 6;
				HitEffects.spark(mc, s.base.add(0, 2.55, 0), Math.cos(angle) * 0.11, i % 2 == 0 ? 0.06 : -0.06,
						Math.sin(angle) * 0.11, 0.7f, 1.1f, 9, true);
			}
		}
	}

	public static final class Credit<T> {
		private final WeakHashMap<T, Long> hits = new WeakHashMap<>();

		public void damage(T target, boolean local, long tick) {
			if (local) hits.put(target, tick);
			else hits.remove(target);
		}

		public boolean consume(T target, long tick) {
			Long last = hits.remove(target);
			return last != null && tick >= last && tick - last <= 4;
		}
	}
}
