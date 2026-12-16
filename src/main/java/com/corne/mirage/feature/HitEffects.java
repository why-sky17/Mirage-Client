package com.corne.mirage.feature;

import com.corne.mirage.MirageConfig;
import com.corne.mirage.module.Modules;
import java.util.WeakHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/** Damage, crit and enchanted-crit notifications can all describe the same swing. */
public final class HitEffects {
	private static final Bursts<Entity> bursts = new Bursts<>();

	private HitEffects() {}

	public static boolean replaces(ParticleOptions particle) {
		return Modules.HIT_EFFECTS.enabled && (particle == ParticleTypes.CRIT || particle == ParticleTypes.ENCHANTED_HIT);
	}

	public static void burst(Entity target, boolean critical) {
		var mc = Minecraft.getInstance();
		if (!Modules.HIT_EFFECTS.enabled || mc.level == null || mc.level != target.level()) return;
		Burst effect = bursts.begin(target, mc.level.getGameTime(), critical);
		if (effect == Burst.NONE) return;
		var center = target.getBoundingBox().getCenter();
		var random = target.getRandom();
		if (effect != Burst.NORMAL) {
			// A bright tilted halo with eight longer spokes. A late crit adds only this layer.
			for (int i = 0; i < 32; i++) {
				double angle = i * Math.PI / 16;
				double x = Math.cos(angle), z = Math.sin(angle);
				boolean ray = i % 4 == 0;
				double speed = ray ? 0.19 : 0.075;
				spark(mc, center.add(x * 0.43, z * 0.28, z * 0.43), x * speed, z * speed * 0.65, z * speed,
						ray ? 0.9f : 0.25f, ray ? 1.15f : 1.7f, ray ? 7 : 10, ray);
			}
			if (effect == Burst.UPGRADE) return;
		}
		for (int i = 0; i < 22; i++) {
			double angle = (i + random.nextDouble()) * (2 * Math.PI / 22);
			double x = Math.cos(angle), z = Math.sin(angle), y = random.nextDouble() - 0.4;
			double radius = Math.min(0.55, target.getBbWidth() * 0.46);
			spark(mc, center.add(x * radius, y * Math.min(1, target.getBbHeight() * 0.6), z * radius),
					x * 0.105, y * 0.19, z * 0.105, i % 4 == 0 ? 0.48f : 0f, 1.35f, 8 + random.nextInt(5), false);
		}
	}

	static void spark(Minecraft mc, Vec3 pos, double vx, double vy, double vz,
			float highlight, float size, int lifetime, boolean bright) {
		var particle = mc.particleEngine.createParticle(bright ? ParticleTypes.END_ROD : ParticleTypes.REVERSE_PORTAL,
				pos.x, pos.y, pos.z, vx, vy, vz);
		if (particle instanceof SingleQuadParticle spark) {
			int rgb = MirageConfig.themeColor;
			spark.setColor(tint(rgb >> 16, highlight), tint(rgb >> 8, highlight), tint(rgb, highlight));
			spark.setLifetime(lifetime);
			spark.scale(size);
		}
	}

	private static float tint(int channel, float highlight) {
		return highlight + (channel & 255) / 255f * (1 - highlight);
	}

	public enum Burst { NORMAL, CRIT, UPGRADE, NONE }

	public static final class Bursts<T> {
		private record Seen(long tick, boolean critical) {}
		private final WeakHashMap<T, Seen> last = new WeakHashMap<>();

		public Burst begin(T target, long tick, boolean critical) {
			Seen previous = last.get(target);
			if (previous != null && tick >= previous.tick && tick - previous.tick <= 2) {
				if (!critical || previous.critical) return Burst.NONE;
				last.put(target, new Seen(previous.tick, true));
				return Burst.UPGRADE;
			}
			last.put(target, new Seen(tick, critical));
			return critical ? Burst.CRIT : Burst.NORMAL;
		}
	}
}
