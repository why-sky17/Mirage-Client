package com.corne.mirage.scanner;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.VaultBlock;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.pools.SinglePoolElement;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.util.RandomSource;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.placement.ConcentricRingsStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.StructurePlacement;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Structures located from the seed alone.
 *
 * <h2>Two steps, cheap one first</h2>
 *
 * <p><strong>Placement</strong> decides which chunks a structure may start in. It is pure
 * arithmetic on the seed plus the structure set's spacing and salt
 * ({@link StructurePlacement#isStructureChunk}), so a whole radius can be swept for every
 * structure type in a few thousand integer operations. It rejects the overwhelming
 * majority of chunks.
 *
 * <p><strong>Generation</strong> then runs for real on the handful that survive.
 * {@link Structure#generate} does the biome check (a structure may only start in the
 * biomes it declares, so placement alone over-reports) and, for jigsaw structures,
 * assembles the actual piece tree — which is what yields a true
 * {@link BoundingBox} rather than a guessed one. That matters twice over: the box is what
 * gets drawn, and it is also what {@link BaseFinder} uses to tell structure loot from a
 * player's chests.
 *
 * <p>Generation is the expensive half, so it only ever runs behind the placement filter,
 * off-thread, and the result is cached until the seed, the radius, the enabled set or the
 * player's chunk moves.
 *
 * <p>Use the generator and biome sampler for the current dimension.
 */
public final class StructureFinder {

	private static final Logger LOGGER = LoggerFactory.getLogger(SkybaseClient.MOD_ID);

	/**
	 * Config key to the structure ids it covers. A config entry is one line in the menu but
	 * often several registry entries - "village" is five biome variants, "mineshaft" is two -
	 * and the id is matched by prefix, so {@code village_} picks up all of them.
	 */
	private static final Map<String, String[]> IDS = new LinkedHashMap<>();

	static {
		IDS.put("village", new String[]{"village_"});
		IDS.put("mineshaft", new String[]{"mineshaft"});
		IDS.put("stronghold", new String[]{"stronghold"});
		IDS.put("fortress", new String[]{"fortress"});
		IDS.put("bastion", new String[]{"bastion_remnant"});
		IDS.put("monument", new String[]{"monument"});
		IDS.put("mansion", new String[]{"mansion"});
		IDS.put("outpost", new String[]{"pillager_outpost"});
		IDS.put("ancient_city", new String[]{"ancient_city"});
		IDS.put("trial_chamber", new String[]{"trial_chambers"});
		IDS.put("desert_pyramid", new String[]{"desert_pyramid"});
		IDS.put("shipwreck", new String[]{"shipwreck"});
	}

	/** One located structure. The box is the real generated extent, not an estimate. */
	public record Found(String key, String label, BoundingBox box, ChunkPos start, List<TrialSite> sites) {

		public BlockPos centre() {
			return box.getCenter();
		}
	}

	public record TrialSite(BlockPos pos, boolean vault, boolean ominous) {}

	// Use vanilla's rotated template coordinates. Piece centres can be several blocks off.
	private static List<TrialSite> trialSites(SeedWorld world, StructureStart start) {
		List<TrialSite> result = new ArrayList<>();
		for (var piece : start.getPieces()) {
			if (!(piece instanceof PoolElementStructurePiece pool)
					|| !(pool.getElement() instanceof SinglePoolElement single)) continue;
			var id = single.getTemplateLocation();
			if (id == null) continue;
			var template = world.templates().get(id).orElse(null);
			if (template == null) continue;
			var settings = new StructurePlaceSettings().setRotation(pool.getRotation());
			for (var info : template.filterBlocks(pool.getPosition(), settings, Blocks.TRIAL_SPAWNER))
				result.add(new TrialSite(info.pos(), false, false));
			for (var info : template.filterBlocks(pool.getPosition(), settings, Blocks.VAULT))
				result.add(new TrialSite(info.pos(), true, info.state().getValue(VaultBlock.OMINOUS)));
		}
		return List.copyOf(result);
	}

	private final boolean trialOnly;
	private final SkybaseConfig config;

	private volatile List<Found> found = List.of();
	private volatile boolean scanning;
	private volatile String error = "";

	/** Per-key candidate and hit counts from the last scan, for the headless check. */
	private volatile Map<String, int[]> counts = Map.of();

	public Map<String, int[]> counts() {
		return counts;
	}

	/** Built once per seed from the generator; holds the per-structure-set placements. */
	private ChunkGeneratorStructureState state;
	private Map<String, List<Holder<Structure>>> byKey;
	private SeedWorld stateWorld;
	private boolean enabled;
	private volatile long revision;
	private boolean lastNether;

	public boolean enabled() { return enabled; }

	public void toggle() {
		enabled = !enabled;
		if (!enabled) clear();
	}

	/** What the cached result was computed for, so an unchanged situation does no work. */
	private String lastScan = "";

	/** Generated boxes and known-empty chunks, keyed by structure and chunk. */
	private final Map<String, Found> cache = new ConcurrentHashMap<>();
	private final Set<String> misses = ConcurrentHashMap.newKeySet();

	public StructureFinder(SkybaseConfig config) {
		this(config, false);
	}

	public StructureFinder(SkybaseConfig config, boolean trialOnly) {
		this.trialOnly = trialOnly;
		this.config = config;
	}

	public List<Found> found() {
		return found;
	}

	public boolean scanning() {
		return scanning;
	}

	public String error() {
		return error;
	}

	public synchronized void clear() {
		revision++;
		error = "";
		found = List.of();
		lastScan = "";
	}

	/** Just the structures switched on in the menu — these are the ones drawn and listed. */
	public List<Found> shown() {
		List<Found> out = new ArrayList<>();
		for (Found f : found) {
			if (config.structureOn(f.key())) {
				out.add(f);
			}
		}
		return out;
	}

	/** One outline per enabled start. Colour changes never invalidate generation. */
	public List<Esp.Outline> outlines(BlockPos from, int maxBlocks) {
		double limit = (double) maxBlocks * maxBlocks;
		List<Esp.Outline> out = new ArrayList<>();
		for (Found f : found) {
			if (!config.structureOn(f.key()) || f.centre().distSqr(from) > limit) continue;
			BoundingBox b = f.box();
			// maxX/maxY/maxZ are inclusive block coordinates; +1 encloses the last block.
			out.add(new Esp.Outline(b.minX(), b.minY(), b.minZ(),
					b.maxX() + 1, b.maxY() + 1, b.maxZ() + 1, config.structureColorArgb(f.key())));
		}
		return out;
	}

	/**
	 * Should the base finder ignore what is at this position?
	 *
	 * <p>True when it sits inside a located structure that is switched <em>off</em>. That is
	 * the whole point of the toggle: a chest in a village is generated loot, not somebody's
	 * base, so with villages off it should not score. With villages on, you asked to see
	 * villages, so their contents are left alone.
	 */
	public boolean suppresses(BlockPos pos) {
		for (Found f : found) {
			if (!config.structureOn(f.key()) && f.box().isInside(pos)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * How many registry entries each config key resolved to, once a scan has set up.
	 *
	 * <p>Worth checking rather than assuming: the keys are matched to structure ids by
	 * prefix, so a key that matches nothing - a renamed id, a typo - would simply never be
	 * scanned, and the only symptom would be a structure that never appears.
	 */
	public Map<String, Integer> resolved() {
		Map<String, Integer> out = new LinkedHashMap<>();
		Map<String, List<Holder<Structure>>> map = byKey;
		if (map == null) {
			return out;
		}
		for (String key : IDS.keySet()) {
			out.put(key, map.getOrDefault(key, List.of()).size());
		}
		return out;
	}

	/** The located structure containing this position, or null. */
	public Found containing(BlockPos pos) {
		for (Found f : found) {
			if (f.box().isInside(pos)) {
				return f;
			}
		}
		return null;
	}

	/* ---- scanning ------------------------------------------------------------------- */

	/**
	 * Scan around a position if anything relevant has changed. Cheap to call every tick:
	 * it fingerprints the situation and returns immediately when the cache still applies.
	 */
	public synchronized void maybeScan(SeedWorld root, BlockPos playerPos, boolean nether) {
		if (lastNether != nether) {
			clear();
			lastNether = nether;
		}
		if (!enabled || root == null || !root.ready() || scanning) return;
		int radius = trialOnly ? 16 : Math.clamp(config.structureRadiusChunks(), 4, 32);
		int cx = playerPos.getX() >> 4, cz = playerPos.getZ() >> 4;
		String fingerprint = root.seed() + "|" + nether + "|" + cx + "|" + cz + "|" + radius;
		if (fingerprint.equals(lastScan)) return;
		lastScan = fingerprint;
		long request = revision;
		scanning = true;
		Thread worker = new Thread(null, () -> {
			try {
				var result = scan(nether ? root.nether() : root, cx, cz, radius, request);
				synchronized (this) {
					if (revision == request) {
						found = result;
						error = "";
					}
				}
			} catch (Throwable t) {
				synchronized (this) {
					if (revision == request) error = t.getClass().getSimpleName();
				}
				LOGGER.error("Structure scan failed", t);
			} finally {
				scanning = false;
			}
		}, "skybase-structures", 4L << 20);
		worker.setDaemon(true);
		worker.start();
	}

	private List<Found> scan(SeedWorld world, int cx, int cz, int radius, long request) {
		setUp(world);
		List<Found> out = new ArrayList<>();
		Map<String, int[]> tally = new LinkedHashMap<>();
		Map<Holder<Structure>, String> keys = new LinkedHashMap<>();
		byKey.forEach((key, holders) -> holders.forEach(h -> keys.put(h, key)));
		// 26.3 ChunkGenerator.createStructures chooses one weighted entry per set.
		// Rolling each type independently would draw both a fortress and a bastion.
		for (var holder : state.possibleStructureSets()) {
			if (revision != request) return List.of();
			StructureSet set = holder.value();
			if (set.structures().stream().noneMatch(e -> keys.containsKey(e.structure()))) continue;
			for (ChunkPos pos : candidates(set.placement(), cx, cz, radius)) {
				if (revision != request) return List.of();
				var choices = new ArrayList<>(set.structures());
				WorldgenRandom random = new WorldgenRandom(new LegacyRandomSource(0L));
				random.setLargeFeatureSeed(world.seed(), pos.x(), pos.z());
				int weight = choices.stream().mapToInt(StructureSet.StructureSelectionEntry::weight).sum();
				while (!choices.isEmpty()) {
					int index = 0, roll = random.nextInt(weight);
					while ((roll -= choices.get(index).weight()) >= 0) index++;
					var choice = choices.remove(index);
					weight -= choice.weight();
					String key = keys.get(choice.structure());
					if (key == null) continue;
					int[] seen = tally.computeIfAbsent(key, k -> new int[2]);
					seen[0]++;
					Found f = tryGenerate(world, choice.structure(), pos, key, label(key));
					if (f != null) {
						seen[1]++;
						out.add(f);
						break;
					}
				}
			}
		}
		counts = Map.copyOf(tally);
		return List.copyOf(out);
	}

	/**
	 * Vanilla 26.3 ring sequence, without asking ModernFix for a server executor
	 * on the client. Fork every time to preserve the sequence, but only sample
	 * biomes for starts that could reach the search square after the 112-block shift.
	 */
	public static List<ChunkPos> nearbyRings(SeedWorld world, ConcentricRingsStructurePlacement rings,
			int cx, int cz, int radius) {
		List<ChunkPos> result = new ArrayList<>();
		RandomSource random = RandomSource.create(world.seed());
		double angle = random.nextDouble() * Math.PI * 2;
		int spread = rings.spread(), ring = 0, index = 0;
		int spacing = rings.distance();
		for (int i = 0; i < rings.count(); i++) {
			double distance = (4 + 6 * ring) * spacing + (random.nextDouble() - 0.5) * (spacing * 2.5);
			int x = (int) Math.round(Math.cos(angle) * distance);
			int z = (int) Math.round(Math.sin(angle) * distance);
			var fork = random.fork();
			if (Math.abs(x - cx) <= radius + 7 && Math.abs(z - cz) <= radius + 7) {
				var biome = world.biomeSource().findBiomeHorizontal(x * 16 + 8, 0, z * 16 + 8,
						112, rings.preferredBiomes()::contains, fork, world.randomState());
				if (biome != null) {
					x = biome.getFirst().getX() >> 4;
					z = biome.getFirst().getZ() >> 4;
				}
				if (Math.abs(x - cx) <= radius && Math.abs(z - cz) <= radius) result.add(new ChunkPos(x, z));
			}
			angle += Math.PI * 2 / spread;
			if (++index == spread) {
				index = 0;
				ring++;
				spread = Math.min(spread + 2 * spread / (ring + 1), rings.count() - i);
				angle += random.nextDouble() * Math.PI * 2;
			}
		}
		return result;
	}

	/** Restrict every placement, including stronghold rings, to the search square. */
	private List<ChunkPos> candidates(StructurePlacement placement, int centreX, int centreZ,
			int radius) {
		if (placement instanceof ConcentricRingsStructurePlacement rings) {
			return nearbyRings(stateWorld, rings, centreX, centreZ, radius);
		}
		List<ChunkPos> out = new ArrayList<>();
		for (int x = centreX - radius; x <= centreX + radius; x++) {
			for (int z = centreZ - radius; z <= centreZ + radius; z++) {
				if (placement.isStructureChunk(state, x, z)) {
					out.add(new ChunkPos(x, z));
				}
			}
		}
		return out;
	}

	/**
	 * Run the real generation for one candidate chunk. Returns null when the structure does
	 * not actually belong here — most often because the biome is wrong, which is the check
	 * placement cannot do.
	 */
	private Found tryGenerate(SeedWorld world, Holder<Structure> holder, ChunkPos pos,
			String key, String label) {
		// Generation is by far the expensive half, and its answer depends only on the seed
		// and the chunk - so once asked, never ask again. Without this, every chunk boundary
		// the player crosses re-runs the whole candidate set, which for the stronghold rings
		// alone was about a second of CPU each time.
		// Keyed by the STRUCTURE id, not the config key. The five village variants share one
		// placement, so they are offered the same chunks: keying by "village" let the first
		// variant to fail its biome check mark the chunk a miss for the other four, and no
		// village ever generated anywhere.
		String cacheKey = holder.unwrapKey().map(k -> k.identifier().toString()).orElse(key)
				+ "@" + pos.x() + "," + pos.z();
		Found hit = cache.get(cacheKey);
		if (hit != null) {
			return hit;
		}
		if (misses.contains(cacheKey)) {
			return null;
		}

		Structure structure = holder.value();
		try {
			// 26.3 inserted a Climate.Sampler before the RandomState: the biome validity check
			// a structure runs now takes the sampler explicitly rather than reading it off the
			// random state (RandomState.sampler() is gone).
			StructureStart start = structure.generate(
					holder,
					world.isNether() ? Level.NETHER : Level.OVERWORLD,
					world.registryAccess(),
					world.generator(),
					world.biomeSource(),
					world.climateSampler(),
					world.randomState(),
					world.templates(),
					world.seed(),
					pos,
					0,
					world.heights(),
					structure.biomes()::contains);
			if (start == null || !start.isValid()) {
				misses.add(cacheKey);
				return null;
			}
			// StructureStart inflates terrain-adapted structures by 12 blocks on every
			// side. Enclose the actual pieces, including their outermost blocks.
			BoundingBox pieces = BoundingBox.encapsulatingBoxes(start.getPieces().stream()
					.map(piece -> piece.getBoundingBox()).toList()).orElseThrow();
			Found f = new Found(key, label, pieces, pos,
					key.equals("trial_chamber") ? trialSites(world, start) : List.of());
			cache.put(cacheKey, f);
			return f;
		} catch (Throwable t) {
			// One structure type failing must not take the whole scan down.
			misses.add(cacheKey);
			LOGGER.warn("Could not generate {} at {}", key, pos, t);
			return null;
		}
	}

	/** Resolve the config keys to structure holders, once per seed. */
	private void setUp(SeedWorld world) {
		if (stateWorld == world) {
			return;
		}
		// 26.3 added a ChunkPos (the world-spawn centre the concentric-ring placements measure
		// from) and takes a HolderLookup for the structure sets. Spawn is 0,0 here, as vanilla
		// defaults it before a real spawn is chosen.
		stateWorld = null;
		state = ChunkGeneratorStructureState.createForNormal(
				world.randomState(), world.seed(), ChunkPos.ZERO, world.biomeSource(),
				world.registryAccess().lookupOrThrow(Registries.STRUCTURE_SET));

		cache.clear();
		misses.clear();

		Map<String, List<Holder<Structure>>> map = new LinkedHashMap<>();
		world.registryAccess().lookupOrThrow(Registries.STRUCTURE).listElements()
				.forEach(holder -> {
					String path = holder.key().identifier().getPath();
					for (Map.Entry<String, String[]> e : IDS.entrySet()) {
						for (String prefix : e.getValue()) {
							if (trialOnly && !e.getKey().equals("trial_chamber")) continue;
							if (path.startsWith(prefix)) {
								map.computeIfAbsent(e.getKey(), k -> new ArrayList<>())
										.add(holder);
								return;
							}
						}
					}
				});
		byKey = map;
		stateWorld = world;
		LOGGER.info("Structure placements ready for seed {}", world.seed());
	}

	/** "ancient_city" to "Ancient city". */
	static String label(String key) {
		String s = key.replace('_', ' ');
		return Character.toUpperCase(s.charAt(0)) + s.substring(1);
	}
}
