package com.corne.mirage.scanner;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.gizmos.TextGizmo;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LevelEvent;
import net.minecraft.world.level.block.TrialSpawnerBlock;
import net.minecraft.world.level.block.VaultBlock;
import net.minecraft.world.level.block.entity.TrialSpawnerBlockEntity;
import net.minecraft.world.level.block.entity.trialspawner.TrialSpawnerState;
import net.minecraft.world.level.block.entity.vault.VaultBlockEntity;
import net.minecraft.world.level.block.entity.vault.VaultState;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;
import org.slf4j.LoggerFactory;

/** Shared client-thread tracker. Predictions never supply activation or completion state. */
public final class TrialTracker {
	private TrialTracker() {}

	public static final int IDLE = 0xFF55D8FF, ACTIVE = 0xFFFF8533, LOOT = 0xFF65F390,
			SPENT = 0xFF98A7B9, MOB = 0xFFFF485E, VAULT = 0xFFFFD35A, OMINOUS = 0xFFC98AFF;
	private static ClientLevel level;
	private static boolean tracking, alerts, registered;
	private static int ticks;
	private static SeedWorld world;
	private static StructureFinder finder;
	private static final Set<BlockPos> blocks = new HashSet<>();
	private static final Map<BlockPos, Integer> rewards = new HashMap<>();
	private static final SpawnMatches matches = new SpawnMatches();
	private static final Set<UUID> trialMobs = new HashSet<>();
	private static History history;
	private static Path file;
	private record Attempt(BlockPos pos, Item key, int count, int tick) {}
	private static Attempt pending;

	public static void seed(SeedWorld root, SkybaseConfig config) {
		if (world == root) return;
		if (finder != null) finder.clear();
		world = root;
		finder = root == null ? null : new StructureFinder(config, true);
	}

	public static boolean isTrialMob(Entity e) {
		return e instanceof Mob && e.level() == level && trialMobs.contains(e.getUUID());
	}

	public static void arrival(int id, BlockPos pos) {
		if (!tracking || level != Minecraft.getInstance().level || !(level.getEntity(id) instanceof Mob mob)) return;
		UUID match = matches.arrive(pos, mob.getUUID(), ticks);
		if (match != null) trialMobs.add(match);
	}

	/** Pair the exact spawn cell in either packet order, consuming each event once. */
	public static final class SpawnMatches {
		private record Arrival(UUID uuid, int tick) {}
		private final Map<BlockPos, Integer> spawns = new HashMap<>();
		private final Map<BlockPos, Arrival> candidates = new HashMap<>();

		public UUID arrive(BlockPos pos, UUID uuid, int tick) {
			if (spawns.remove(pos) != null) return uuid;
			candidates.put(pos, new Arrival(uuid, tick));
			return null;
		}

		public UUID spawn(BlockPos pos, int tick) {
			var arrival = candidates.remove(pos);
			if (arrival != null) return arrival.uuid;
			spawns.put(pos, tick);
			return null;
		}

		public void expire(int tick) {
			spawns.values().removeIf(t -> tick - t > 6);
			candidates.values().removeIf(a -> tick - a.tick > 6);
		}

		void clear() {
			spawns.clear();
			candidates.clear();
		}
	}

	public static void event(int id, BlockPos pos) {
		if (level == null || level != Minecraft.getInstance().level) return;
		if (tracking && id == LevelEvent.PARTICLES_TRIAL_SPAWNER_SPAWN_MOB_AT) {
			UUID match = matches.spawn(pos, ticks);
			if (match != null) trialMobs.add(match);
		}
		if (alerts && id == LevelEvent.ANIMATION_TRIAL_SPAWNER_EJECT_ITEM
				&& rewards.put(pos, ticks) == null) {
			Minecraft.getInstance().gui.hud.setOverlayMessage(
					Component.literal("Trial loot dropped  " + pos.toShortString()).withColor(LOOT & 0xFFFFFF), false);
		}
	}

	private static void listen() {
		registered = true;
		UseBlockCallback.EVENT.register((player, scene, hand, hit) -> {
			if (scene != level || player != Minecraft.getInstance().player) return InteractionResult.PASS;
			var pos = hit.getBlockPos();
			var state = scene.getBlockState(pos);
			if (state.is(Blocks.VAULT) && state.getValue(VaultBlock.STATE) == VaultState.ACTIVE) {
				Item key = state.getValue(VaultBlock.OMINOUS) ? Items.OMINOUS_TRIAL_KEY : Items.TRIAL_KEY;
				if (player.getItemInHand(hand).is(key))
					pending = new Attempt(pos.immutable(), key, player.getInventory().countItem(key), ticks);
			}
			return InteractionResult.PASS;
		});
	}

	private static void load(Minecraft mc) {
		var server = mc.getSingleplayerServer();
		String scope = server != null ? server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize().toString()
				: mc.getCurrentServer() != null ? mc.getCurrentServer().ip : mc.getConnection().getConnection().getRemoteAddress().toString();
		String name = scope + "|" + level.dimension() + "|" + mc.player.getUUID();
		file = FabricLoader.getInstance().getConfigDir().resolve("trial-vaults")
				.resolve(UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8)) + ".txt");
		history = new History();
		try {
			history.read(file);
		} catch (IOException e) {
			LoggerFactory.getLogger(TrialTracker.class).warn("Cannot read trial history", e);
			file = null; // Never replace unreadable history with an empty set.
		}
	}

	/** One account, world and dimension. A vault never expires. A spawner can reset early. */
	public static final class History {
		private final Set<Long> used = new HashSet<>();
		private final Map<Long, Long> cooldowns = new HashMap<>();
		private boolean dirty;

		public boolean used(BlockPos pos) { return used.contains(pos.asLong()); }

		public boolean unlock(BlockPos pos, VaultState phase, boolean creative, int before, int after) {
			if (phase != VaultState.UNLOCKING && phase != VaultState.EJECTING) return false;
			if (!creative && after >= before) return false;
			dirty |= used.add(pos.asLong());
			return true;
		}

		public boolean cooling(BlockPos pos, long now) {
			return cooldowns.getOrDefault(pos.asLong(), 0L) > now;
		}

		public void observe(BlockPos pos, TrialSpawnerState state, long now) {
			long key = pos.asLong();
			switch (state) {
				case WAITING_FOR_REWARD_EJECTION, EJECTING_REWARD, COOLDOWN -> {
					// Vanilla does not sync cooldownEndsAt. Never restart on repeated observations.
					if (cooldowns.putIfAbsent(key, now + 36_000L) == null) dirty = true;
				}
				default -> dirty |= cooldowns.remove(key) != null;
			}
		}

		public void read(Path path) throws IOException {
			if (Files.notExists(path)) return;
			for (String line : Files.readAllLines(path)) {
				String[] fields = line.split(" ");
				if (fields.length != 2) continue;
				try {
					long pos = Long.parseLong(fields[0]);
					if (fields[1].startsWith("s:")) cooldowns.put(pos, Long.parseLong(fields[1].substring(2)));
					else if (fields[1].equals("used") || Long.parseLong(fields[1]) > 0) {
						// Legacy positive timestamps are proof of use, even after expiry.
						used.add(pos);
					}
				} catch (NumberFormatException ignored) {}
			}
		}

		public void save(Path path) throws IOException {
			if (!dirty || path == null) return;
			Files.createDirectories(path.getParent());
			var lines = new ArrayList<String>();
			used.forEach(pos -> lines.add(pos + " used"));
			cooldowns.forEach((pos, until) -> lines.add(pos + " s:" + until));
			Path tmp = Files.createTempFile(path.getParent(), "trial-", ".tmp");
			try {
				Files.write(tmp, lines);
				Files.move(tmp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
				dirty = false;
			} finally {
				Files.deleteIfExists(tmp);
			}
		}
	}

	/** One through-wall label per view, using wWaypoints 0.9.1 facing-only angles. */
	public static final class CooldownFocus {
		private static final double MAX_RANGE = 250;
		private final Vec3 eye, forward, player;
		private BlockPos target;
		private double best = Math.cos(Math.toRadians(9)), distance;
		private long remaining;

		public CooldownFocus(Vec3 eye, Vec3 forward) {
			this(eye, forward, eye);
		}

		public CooldownFocus(Vec3 eye, Vec3 forward, Vec3 player) {
			this.player = player;
			this.eye = eye;
			this.forward = forward.normalize();
		}

		public void consider(History history, BlockPos pos, long now) {
			long left = history.cooldowns.getOrDefault(pos.asLong(), 0L) - now;
			if (left <= 0 || left > 36_000L) return;
			Vec3 centre = Vec3.atCenterOf(pos);
			if (centre.distanceToSqr(player) > MAX_RANGE * MAX_RANGE) return;
			Vec3 delta = centre.subtract(eye);
			double range = delta.length();
			if (range < 0.01 || range > MAX_RANGE) return;
			double dot = forward.dot(delta) / range;
			if (dot < best || (dot == best && range >= distance)) return;
			target = pos;
			best = dot;
			distance = range;
			remaining = left;
		}

		public void collect() {
			if (target == null) return;
			double degrees = Math.toDegrees(Math.acos(Math.min(1, best)));
			int alpha = (int) Math.round(255 * Math.clamp((9 - degrees) / 4, 0, 1));
			if (alpha == 0) return;
			long seconds = (remaining + 19) / 20;
			String text = String.format(java.util.Locale.ROOT, "~%02d:%02d", seconds / 60, seconds % 60);
			float scale = (float) Math.clamp(distance * 0.0525, 0.325, 10.0);
			var style = TextGizmo.Style.forColorAndCentered((alpha << 24) | 0xE2EEFF).withScale(scale);
			Gizmos.billboardText(text, Vec3.atCenterOf(target).add(0, 0.95 + scale, 0), style).setAlwaysOnTop();
		}
	}

	private static void confirm(Minecraft mc) {
		Attempt a = pending;
		if (a == null) return;
		if (ticks - a.tick > 60) { pending = null; return; }
		var state = level.getBlockState(a.pos);
		if (!state.is(Blocks.VAULT)) return;
		if (history.unlock(a.pos, state.getValue(VaultBlock.STATE), mc.player.getAbilities().instabuild,
				a.count, mc.player.getInventory().countItem(a.key))) pending = null;
	}

	private static int retryAt;
	private static void flush() {
		if (history == null || ticks < retryAt) return;
		try {
			history.save(file);
		} catch (IOException e) {
			retryAt = ticks + 100;
			LoggerFactory.getLogger(TrialTracker.class).warn("Cannot save trial history", e);
		}
	}

	private static void scan(Minecraft mc) {
		blocks.clear();
		var centre = mc.player.chunkPosition();
		int r = mc.options.getEffectiveRenderDistance() + 1;
		for (int x = centre.x() - r; x <= centre.x() + r; x++)
			for (int z = centre.z() - r; z <= centre.z() + r; z++) {
				if (!level.getChunkSource().hasChunk(x, z)) continue;
				level.getChunk(x, z).getBlockEntities().forEach((pos, be) -> {
					if (be instanceof TrialSpawnerBlockEntity || be instanceof VaultBlockEntity) blocks.add(pos);
				});
			}
	}

	public static int colour(TrialSpawnerState state) {
		return switch (state) {
			case ACTIVE -> ACTIVE;
			case WAITING_FOR_REWARD_EJECTION, EJECTING_REWARD -> LOOT;
			case COOLDOWN -> SPENT;
			default -> IDLE;
		};
	}

	public record VaultFilter(boolean normal, boolean ominous) {
		public boolean visible(boolean isOminous, History history, BlockPos pos) {
			return (isOminous ? ominous : normal) && !history.used(pos);
		}
	}

	public static void tick(Minecraft mc, boolean spawners, boolean mobs, boolean normalVaults,
			boolean ominousVaults, boolean lootAlerts, boolean classify) {
		boolean vaults = normalVaults || ominousVaults;
		if (!registered) listen();
		ticks++;
		ClientLevel next = mc.player == null ? null : mc.level;
		if (level != next) {
			retryAt = 0;
			flush();
			level = next;
			blocks.clear(); rewards.clear(); history = null; pending = null; file = null;
			tracking = false;
			if (finder != null) finder.clear();
		}
		if (!tracking || !(classify || mobs)) {
			trialMobs.clear(); matches.clear();
		}
		tracking = level != null && (classify || mobs);
		alerts = level != null && lootAlerts;
		if (retryAt != 0 && ticks >= retryAt) { retryAt = 0; flush(); }
		if (level == null || (!tracking && !spawners && !vaults && !alerts && pending == null)) {
			if (finder != null && finder.enabled()) finder.toggle();
			blocks.clear();
			rewards.clear();
			return;
		}
		rewards.values().removeIf(t -> ticks - t > 200);
		matches.expire(ticks);
		long now = level.getGameTime();
		if (history == null && (pending != null || spawners || vaults)) load(mc);
		confirm(mc);

		boolean predict = (spawners || vaults) && level.dimension() == Level.OVERWORLD;
		if (finder != null) {
			if (finder.enabled() != predict) finder.toggle();
			if (predict) finder.maybeScan(world, mc.player.blockPosition(), false);
		}
		var marks = new ArrayList<Esp.AabbVolume>();
		if (tracking && !trialMobs.isEmpty()) {
			Set<UUID> present = new HashSet<>();
			for (Entity e : level.entitiesForRendering()) {
				if (!isTrialMob(e) || !e.isAlive()) continue;
				present.add(e.getUUID());
				if (mobs) marks.add(new Esp.AabbVolume(e.getBoundingBox(), MOB));
			}
			trialMobs.retainAll(present);
		}
		if (spawners || vaults) {
			var filter = new VaultFilter(normalVaults, ominousVaults);
			var camera = mc.gameRenderer.mainCamera();
			var focus = spawners && !mc.gui.hud.isHidden()
					? new CooldownFocus(camera.position(), new Vec3(camera.forwardVector()), mc.player.position()) : null;
			if (ticks % 10 == 0) scan(mc);
			for (BlockPos pos : blocks) {
				if (!level.getChunkSource().hasChunk(pos.getX() >> 4, pos.getZ() >> 4)) continue;
				var state = level.getBlockState(pos);
				if (spawners && state.is(Blocks.TRIAL_SPAWNER)) {
					var phase = state.getValue(TrialSpawnerBlock.STATE);
					history.observe(pos, phase, now);
					if (focus != null && phase == TrialSpawnerState.COOLDOWN) focus.consider(history, pos, now);
					marks.add(new Esp.AabbVolume(new AABB(pos), colour(phase)));
				}
				if (vaults && state.is(Blocks.VAULT)) {
					boolean ominous = state.getValue(VaultBlock.OMINOUS);
					if (filter.visible(ominous, history, pos))
						marks.add(new Esp.AabbVolume(new AABB(pos), ominous ? OMINOUS : VAULT));
				}
			}
			if (predict && finder != null) for (var chamber : finder.found()) for (var site : chamber.sites()) {
				BlockPos pos = site.pos();
				if (level.getChunkSource().hasChunk(pos.getX() >> 4, pos.getZ() >> 4) || pos.distSqr(mc.player.blockPosition()) > 192 * 192) continue;
				if (site.vault() ? !filter.visible(site.ominous(), history, pos) : !spawners) continue;
				int tint = site.vault() ? (site.ominous() ? OMINOUS : VAULT)
						: (history.cooling(pos, now) ? SPENT : IDLE);
				if (focus != null && !site.vault()) focus.consider(history, pos, now);
				marks.add(new Esp.AabbVolume(new AABB(pos).deflate(0.18), tint));
			}
			if (focus != null && focus.target != null) {
				try (var collecting = mc.collectPerTickGizmos()) {
					focus.collect();
				}
			}
		}
		flush();
		Esp.submitAabbVolumes(marks);
	}
}
