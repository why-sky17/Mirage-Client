package com.corne.mirage.scanner.seed;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import com.corne.mirage.scanner.SeedWorld;

import it.unimi.dsi.fastutil.ints.IntArraySet;
import it.unimi.dsi.fastutil.ints.IntSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.Registry;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.FeatureSorter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainerFactory;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.NoiseSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.RandomSupport;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.feature.AbstractOreFeature;
import net.minecraft.world.level.levelgen.material.rule.MaterialRule;
import net.minecraft.world.level.levelgen.placement.FeaturePlacer;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;

/**
 * Ore positions from the seed alone, by running vanilla's real terrain + decoration steps with
 * no server behind them. This is the 26.3 port of the 26.2 {@code SeedOres}; the design notes
 * (why every number here is read from the jar rather than guessed, why carvers matter, why
 * writes are bucketed by target chunk) live in {@code ../skybase-client-26.2}'s copy and are not
 * repeated. <b>This file is the delta: how 26.3 made the pipeline reach again.</b>
 *
 * <h2>26.3 restructured terrain gen behind one method that wants a server</h2>
 *
 * <p>26.3 folded {@code fillFromNoise}, {@code buildSurface} and {@code applyCarvers} — all
 * public on 26.2, all called directly by the 26.2 predictor — into a single public
 * {@code NoiseBasedChunkGenerator.buildTerrain(..., WorldGenRegion, ...)}, and
 * {@code WorldGenRegion}'s constructor needs a real {@code ServerLevel}. A surface read of that
 * is "the server-less trick is dead", which is why SeedRay was dropped. It is wrong: the three
 * steps still exist as <b>private</b> instance methods on the generator, and none of the three
 * that SeedRay needs takes a {@code WorldGenRegion}:
 *
 * <pre>
 *   private NoiseChunk createNoiseChunk(ChunkAccess, StructureManager, Blender, RandomState, NoiseSettings)
 *   private void       doFill(NoiseChunk, ChunkAccess)
 *   private void       buildSurface(ChunkAccess, NoiseChunk, RandomState, BiomeManager, Set<Holder<Biome>>, MaterialRule)
 *   private void       generateCarvers(ChunkAccess, Blender, NoiseChunk, RandomState, BiomeManager, WorldGenRegion, MaterialRule)
 * </pre>
 *
 * <p>{@code generateCarvers} <em>takes</em> a region, but read instruction-for-instruction out of
 * the jar it only dereferences it inside an {@code if (region != null)} branch — the one that
 * reads a neighbour chunk's {@code carverBiome}. With {@code region == null} it falls through to
 * the private {@code getBiomeGenerationSettingsForCarver}, runs the whole carve-to-mask loop, and
 * runs {@code applyCarvingMask} unchanged. So passing <b>null</b> gives real carvers with no
 * server — exactly the "one departure" the 26.2 carve loop made by hand, now done by vanilla.
 *
 * <h2>Reflection, not a mixin — because the harness has no mixins</h2>
 *
 * <p>These four are private, so an in-game {@code @Invoker} mixin would reach them. But the
 * headless {@code dev/SeedCheck} harness — the only proof this works, and the thing that caught
 * every real bug on 1.21.11 and 26.2 — runs with <b>no mixins applied</b>, so an {@code @Invoker}
 * would be absent there and the proof could never run. Reflection ({@code setAccessible}) reaches
 * the same private methods identically in the game and in the harness, needs no {@code mixins.json}
 * entry, and keeps this whole feature inside {@code seed/}. The method handles are looked up once,
 * and a lookup that fails throws at construction with the method's name — a 26.4 that renames one
 * fails <em>loudly</em> here rather than silently predicting nothing.
 */
public final class SeedOres {

	/** A block written by vanilla decoration, with the position it landed at. */
	public record Placed(BlockPos pos, BlockState state) {
	}

	/* ---- the private 26.3 worldgen steps, reached by reflection ---------------------- */

	private static final Method CREATE_NOISE_CHUNK;
	private static final Method DO_FILL;
	private static final Method BUILD_SURFACE;
	private static final Method GENERATE_CARVERS;

	static {
		try {
			Class<?> g = net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator.class;
			CREATE_NOISE_CHUNK = g.getDeclaredMethod("createNoiseChunk",
					ChunkAccess.class, StructureManager.class, Blender.class,
					RandomState.class, NoiseSettings.class);
			DO_FILL = g.getDeclaredMethod("doFill", NoiseChunk.class, ChunkAccess.class);
			BUILD_SURFACE = g.getDeclaredMethod("buildSurface",
					ChunkAccess.class, NoiseChunk.class, RandomState.class,
					BiomeManager.class, Set.class, MaterialRule.class);
			GENERATE_CARVERS = g.getDeclaredMethod("generateCarvers",
					ChunkAccess.class, Blender.class, NoiseChunk.class, RandomState.class,
					BiomeManager.class, WorldGenRegion.class, MaterialRule.class);
			CREATE_NOISE_CHUNK.setAccessible(true);
			DO_FILL.setAccessible(true);
			BUILD_SURFACE.setAccessible(true);
			GENERATE_CARVERS.setAccessible(true);
		} catch (NoSuchMethodException apiChanged) {
			// Loud on purpose: a renamed worldgen method must fail here, not predict nothing.
			throw new IllegalStateException(
					"SeedRay: a 26.3 NoiseBasedChunkGenerator worldgen method is gone - "
							+ "the terrain API changed and SeedOres needs porting", apiChanged);
		}
	}

	/** How many chunks of generated terrain to keep. A sliding window, not a world. */
	private int terrainWindow = 96;

	private final SeedWorld world;

	private GenLevel level;
	private StructureManager structures;
	private PalettedContainerFactory palettes;
	private Registry<Biome> biomeRegistry;
	private List<FeatureSorter.StepFeatureData> featuresPerStep;
	private Set<Holder<Biome>> possible;
	private NoiseSettings noiseSettings;
	private MaterialRule materialRule;

	/** Finished ore, per chunk. Small - positions and states only - so it is kept. */
	private final Map<Long, List<Placed>> oresByChunk = new ConcurrentHashMap<>();
	private final Map<Long, List<BlockPos>> pockets = new ConcurrentHashMap<>();
	private static final Direction[] SIDES = Direction.values();

	public List<BlockPos> lavaIn(int cx, int cz) {
		return pockets.getOrDefault(ChunkPos.pack(cx, cz), List.of());
	}

	public boolean predictsLava(BlockPos p) {
		return lavaIn(p.getX() >> 4, p.getZ() >> 4).contains(p);
	}

	/** Consume local components completely. Only explore the neighbouring terrain
	 * while a component can still be a pocket, so an ocean never floods the worker. */
	private List<BlockPos> smallPockets(Set<BlockPos> remaining, int cx, int cz) {
		List<BlockPos> result = new ArrayList<>();
		List<BlockPos> queue = new ArrayList<>();
		Set<BlockPos> external = new HashSet<>();
		while (!remaining.isEmpty()) {
			queue.clear();
			external.clear();
			BlockPos first = remaining.iterator().next();
			remaining.remove(first);
			queue.add(first);
			boolean joinsPool = false;
			for (int i = 0; i < queue.size(); i++) {
				BlockPos p = queue.get(i);
				for (Direction side : SIDES) {
					BlockPos n = p.relative(side);
					if ((n.getX() >> 4) == cx && (n.getZ() >> 4) == cz) {
						if (remaining.remove(n)) {
							queue.add(n);
						} else if (queue.size() <= 16 && external.contains(p) && !queue.contains(n)
								&& level.getBlockState(n).is(Blocks.LAVA)) {
							// The path left the chunk and re-entered an already discarded pool.
							joinsPool = true;
						}
					} else if (queue.size() <= 16 && level.getBlockState(n).is(Blocks.LAVA) && external.add(n)) {
						queue.add(n);
					}
				}
			}
			if (!joinsPool && queue.size() <= 16) {
				for (BlockPos p : queue) if (!external.contains(p)) result.add(p);
			}
		}
		return List.copyOf(result);
	}

	/** Terrain, least-recently-used first. Access order, so eviction follows the sweep. */
	private final LinkedHashMap<Long, ProtoChunk> terrain =
			new LinkedHashMap<>(128, 0.75F, true);

	private boolean placeEverything = true;

	public SeedOres(SeedWorld world) {
		this.world = world;
	}

	void placeEverything(boolean all) {
		this.placeEverything = all;
	}

	private boolean biomeCheck = true;

	void biomeCheck(boolean on) {
		this.biomeCheck = on;
	}

	/** Diagnostics, so "no ore here" can be told apart from "nothing ran". */
	private int attempted;
	private int placed;
	private int failed;
	private int biomesSeen;
	private int carved;
	private Exception lastError;

	public String diagnostics() {
		return "biomes=" + biomesSeen + " carved=" + carved
				+ " featuresAttempted=" + attempted + " placed=" + placed
				+ " failed=" + failed
				+ (lastError == null ? "" : " firstError=" + lastError);
	}

	/** What the generated terrain actually looks like, so "no ore" can be traced to "no rock". */
	public String terrainSample(int cx, int cz) {
		ProtoChunk chunk = terrain.get(ChunkPos.pack(cx, cz));
		if (chunk == null) {
			return "no terrain cached for " + cx + ", " + cz;
		}
		StringBuilder sb = new StringBuilder("terrain at " + cx + "," + cz + ":");
		for (int y : new int[] {-60, -32, -8, 0, 16, 48, 64, 100}) {
			sb.append(' ').append(y).append('=')
					.append(net.minecraft.core.registries.BuiltInRegistries.BLOCK
							.getKey(chunk.getBlockState(new BlockPos((cx << 4) + 8, y, (cz << 4) + 8))
									.getBlock()).getPath());
		}
		return sb.toString();
	}

	/**
	 * How much of the predicted surface agrees with the real one. Compares the first solid block
	 * from the top of the decorated prediction against the first solid block in the real chunk -
	 * same world on both sides. In-game only (needs a loaded {@link LevelChunk}).
	 */
	public synchronized SeedProof.Terrain terrainMatch(LevelChunk real) {
		ChunkPos pos = real.getPos();
		ProtoChunk predicted = terrain.get(ChunkPos.pack(pos.x(), pos.z()));
		if (predicted == null) {
			return new SeedProof.Terrain(0, 0);
		}
		int bottom = real.getMinY();
		int columns = 0;
		int close = 0;
		BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
		for (int dx = 0; dx < 16; dx += 4) {
			for (int dz = 0; dz < 16; dz += 4) {
				int wx = (pos.x() << 4) + dx;
				int wz = (pos.z() << 4) + dz;
				int from = Math.min(real.getMaxY(),
						real.getHeight(Heightmap.Types.MOTION_BLOCKING, dx, dz) + 1);
				int there = solidTop(real, cursor, wx, wz, from, bottom);
				if (there == Integer.MIN_VALUE) {
					continue;
				}
				int here = solidTop(predicted, cursor, wx, wz,
						Math.min(real.getMaxY(), there + 16), bottom);
				columns++;
				if (here != Integer.MIN_VALUE && Math.abs(here - there) <= 4) {
					close++;
				}
			}
		}
		return new SeedProof.Terrain(columns, close);
	}

	/** The decorated prediction for one chunk, or null once it has been evicted. */
	public synchronized ProtoChunk terrainAt(int cx, int cz) {
		return terrain.get(ChunkPos.pack(cx, cz));
	}

	/** First block from {@code from} downwards that is neither air nor fluid. */
	private static int solidTop(BlockGetter chunk, BlockPos.MutableBlockPos cursor,
			int wx, int wz, int from, int bottom) {
		for (int y = from; y >= bottom; y--) {
			BlockState state = chunk.getBlockState(cursor.set(wx, y, wz));
			if (!state.isAir() && state.getFluidState().isEmpty()) {
				return y;
			}
		}
		return Integer.MIN_VALUE;
	}

	private void ensureSetUp() {
		if (level != null) {
			return;
		}
		palettes = PalettedContainerFactory.create(world.registryAccess());
		biomeRegistry = world.registryAccess().lookupOrThrow(Registries.BIOME);
		// 26.3 removed RandomState.sampler(); the climate sampler is built from the random state
		// and is what the biome manager and the terrain steps resolve biomes through.
		level = new GenLevel(world.seed(), world.registryAccess(), world.generator(),
				world.heights(), world.climateSampler(), world.dimensionType());
		// generateStructures = false: this predicts ore, and structure pieces would need a
		// StructureCheck with a world folder. With it off, the Beardifier short-circuits on an
		// empty start list and never touches the null StructureCheck below it.
		structures = new StructureManager(level, new WorldOptions(world.seed(), false, false), null);
		possible = new HashSet<>(world.generator().getBiomeSource().possibleBiomes());
		noiseSettings = world.noiseSettings().noiseSettings();
		materialRule = world.noiseSettings().materialRule().value();
		featuresPerStep = FeatureSorter.buildFeaturesPerStep(
				List.copyOf(world.generator().getBiomeSource().possibleBiomes()),
				holder -> holder.value().getGenerationSettings().features(),
				true);
	}

	/** Ore predicted for a chunk, or null when it has not been worked out yet. */
	public List<Placed> oresIn(int cx, int cz) {
		return oresByChunk.get(ChunkPos.pack(cx, cz));
	}

	public boolean hasChunk(int cx, int cz) {
		return oresByChunk.containsKey(ChunkPos.pack(cx, cz));
	}

	/** Is this exact position one the seed says holds ore? (Asked when the player breaks a block.) */
	public boolean predictsOreAt(BlockPos pos) {
		List<Placed> here = oresByChunk.get(
				ChunkPos.pack(pos.getX() >> 4, pos.getZ() >> 4));
		if (here == null) {
			return false;
		}
		for (Placed p : here) {
			if (p.pos().equals(pos)) {
				return true;
			}
		}
		return false;
	}

	public int chunksDone() {
		return oresByChunk.size();
	}

	public void clear() {
		oresByChunk.clear();
		pockets.clear();
		terrain.clear();
		level = null;
	}

	private void runOrigin(int ox, int oz) {
		ChunkPos origin = new ChunkPos(ox, oz);

		for (int dx = -1; dx <= 1; dx++) {
			for (int dz = -1; dz <= 1; dz++) {
				terrainFor(new ChunkPos(ox + dx, oz + dz));
			}
		}

		decorate(origin);
	}

	/**
	 * Read the finished ore out of a chunk, once every origin that could write into it has run.
	 * The chunk itself is the record, because {@code OreFeature} writes into sections through a
	 * {@code BulkSectionAccess} and never calls {@code setBlock} - a write-recorder cannot see it.
	 */
	private void finalizeChunk(int cx, int cz) {
		long key = ChunkPos.pack(cx, cz);
		if (oresByChunk.containsKey(key)) {
			return;
		}
		ProtoChunk chunk = terrain.get(key);
		if (chunk == null) {
			return;
		}
		List<Placed> found = new ArrayList<>();
		Set<BlockPos> lava = world.isNether() ? new java.util.LinkedHashSet<>() : null;
		LevelChunkSection[] sections = chunk.getSections();
		int minSection = chunk.getMinSectionY();
		for (int i = 0; i < sections.length; i++) {
			LevelChunkSection section = sections[i];
			if (section == null || section.hasOnlyAir()) {
				continue;
			}
			int baseY = (minSection + i) << 4;
			for (int y = 0; y < 16; y++) {
				for (int z = 0; z < 16; z++) {
					for (int x = 0; x < 16; x++) {
						var state = section.getBlockState(x, y, z);
						if (lava != null && state.is(Blocks.LAVA)) {
							lava.add(new BlockPos((cx << 4) + x, baseY + y, (cz << 4) + z));
						} else if (OreKeys.keyOf(state.getBlock()) != null) {
							found.add(new Placed(
									new BlockPos((cx << 4) + x, baseY + y, (cz << 4) + z), state));
						}
					}
				}
			}
		}
		if (lava != null) pockets.put(key, smallPockets(lava, cx, cz));
		oresByChunk.put(key, found);
	}

	/**
	 * Generate every chunk in a radius, row by row, so a chunk is only read once all nine of its
	 * surrounding origins have contributed to it. Keeps the terrain window to a few rows.
	 */
	public synchronized void generateArea(int cx, int cz, int radius) {
		// A completed origin is only useful while the terrain it wrote to survives.
		// Keep finished ore, but replay all nine contributors for each newly exposed
		// chunk on fresh terrain. Shared contributors run just once per sweep.
		Set<Long> needed = new HashSet<>();
		for (int x = cx - radius; x <= cx + radius; x++) {
			for (int z = cz - radius; z <= cz + radius; z++) {
				if (!hasChunk(x, z)) {
					ChunkPos.rangeClosed(new ChunkPos(x, z), 1).forEach(p -> needed.add(p.pack()));
				}
			}
		}
		if (needed.isEmpty()) {
			return;
		}
		terrain.clear();
		level = null;
		ensureSetUp();
		terrainWindow = Math.max(96, 4 * (2 * radius + 5));
		for (int oz = cz - radius - 1; oz <= cz + radius + 1; oz++) {
			for (int ox = cx - radius - 1; ox <= cx + radius + 1; ox++) {
				if (Thread.currentThread().isInterrupted()) {
					return;
				}
				if (needed.contains(ChunkPos.pack(ox, oz))) {
					runOrigin(ox, oz);
				}
			}
			int finished = oz - 1;
			if (finished >= cz - radius && finished <= cz + radius) {
				for (int fx = cx - radius; fx <= cx + radius; fx++) {
					finalizeChunk(fx, finished);
				}
			}
		}
	}

	/**
	 * Noise terrain, surface rules and carvers for one chunk, via the private 26.3 steps.
	 *
	 * <p>Surface matters: it is what makes deepslate deepslate (the noise step alone leaves every
	 * deep ore as its stone variant). Carvers matter twice over - they remove ore a cave took, and
	 * they make the air-exposure discard rolls come out the way vanilla's did.
	 */
	private ProtoChunk terrainFor(ChunkPos pos) {
		ProtoChunk cached = terrain.get(pos.pack());
		if (cached != null) {
			return cached;
		}
		var gen = world.generator();
		RandomState rs = world.randomState();
		ProtoChunk proto = new ProtoChunk(pos, UpgradeData.EMPTY, world.heights(), palettes, null);
		// 26.3's fillBiomesFromNoise takes a BiomeResolver (the sampler is folded into it), where
		// 26.2 took (resolver, sampler). Build the resolver from the climate sampler.
		proto.fillBiomesFromNoise(
				gen.getBiomeSource().createResolver(world.climateSampler()));
		proto.setPersistedStatus(ChunkStatus.BIOMES);
		level.put(proto);

		try {
			NoiseChunk nc = (NoiseChunk) CREATE_NOISE_CHUNK.invoke(
					gen, proto, structures, Blender.empty(), rs, noiseSettings);
			DO_FILL.invoke(gen, nc, proto);
			BUILD_SURFACE.invoke(gen, proto, nc, rs, level.getBiomeManager(), possible, materialRule);

			int solidBefore = countSolid(proto);
			// region == null: generateCarvers only touches the region to read a neighbour's
			// carverBiome, and falls back to getBiomeGenerationSettingsForCarver when it is null -
			// then runs the carve loop and applyCarvingMask exactly as a real region would.
			GENERATE_CARVERS.invoke(gen, proto, Blender.empty(), nc, rs,
					level.getBiomeManager(), null, materialRule);
			carved += Math.max(0, solidBefore - countSolid(proto));
			// 26.3 renamed ChunkStatus.NOISE -> TERRAIN and folded carving into the terrain step,
			// so there is no CARVERS status any more; the finished terrain chunk is TERRAIN.
			proto.setPersistedStatus(ChunkStatus.TERRAIN);
		} catch (ReflectiveOperationException e) {
			Throwable cause = e.getCause() != null ? e.getCause() : e;
			failed++;
			if (lastError == null) {
				lastError = cause instanceof Exception ex ? ex : new RuntimeException(cause);
			}
		}

		terrain.put(pos.pack(), proto);
		while (terrain.size() > terrainWindow) {
			Long oldest = terrain.keySet().iterator().next();
			terrain.remove(oldest);
			level.remove(oldest);
		}
		return proto;
	}

	/** Non-air blocks in a chunk's sections - the before/after carving count proves carvers ran. */
	private static int countSolid(ProtoChunk proto) {
		int n = 0;
		for (LevelChunkSection section : proto.getSections()) {
			if (section == null || section.hasOnlyAir()) {
				continue;
			}
			for (int y = 0; y < 16; y++) {
				for (int z = 0; z < 16; z++) {
					for (int x = 0; x < 16; x++) {
						if (!section.getBlockState(x, y, z).isAir()) {
							n++;
						}
					}
				}
			}
		}
		return n;
	}

	/**
	 * Vanilla's {@code applyBiomeDecoration}, read out of the jar and replicated so the ore-only
	 * differential pass (which vanilla's method cannot do) stays possible. The feature index is
	 * the global, sorted, cross-biome one from {@link FeatureSorter}; the per-feature seed is
	 * {@code setFeatureSeed(decorationSeed, index, step)}. 26.3 moved the biome-checked placement
	 * off {@code PlacedFeature} onto {@link FeaturePlacer} - same seeds, same filter.
	 */
	private void decorate(ChunkPos chunkPos) {
		BlockPos origin = SectionPos.of(chunkPos, level.getMinSectionY()).origin();
		WorldgenRandom random =
				new WorldgenRandom(new XoroshiroRandomSource(RandomSupport.generateUniqueSeed()));
		long decorationSeed = random.setDecorationSeed(world.seed(), origin.getX(),
				origin.getZ());
		FeaturePlacer placer = new FeaturePlacer(level, world.generator());

		Set<Holder<Biome>> inRange = new HashSet<>();
		ChunkPos.rangeClosed(chunkPos, 1).forEach(p -> {
			ChunkAccess chunk = level.chunkAt(p);
			if (chunk == null) {
				return;
			}
			for (LevelChunkSection section : chunk.getSections()) {
				section.getBiomes().getAll(inRange::add);
			}
		});
		int beforeRetain = inRange.size();
		inRange.retainAll(possible);
		biomesSeen = inRange.size();
		if (beforeRetain > 0 && inRange.isEmpty()) {
			lastError = new IllegalStateException("biome holders do not match possibleBiomes() - "
					+ beforeRetain + " in chunk, 0 after intersect");
		}

		int steps = Math.max(GenerationStep.Decoration.values().length, featuresPerStep.size());
		for (int step = 0; step < steps; step++) {
			if (step >= featuresPerStep.size()) {
				continue;
			}
			FeatureSorter.StepFeatureData data = featuresPerStep.get(step);
			IntSet indices = new IntArraySet();
			for (Holder<Biome> biome : inRange) {
				List<HolderSet<PlacedFeature>> lists =
						biome.value().getGenerationSettings().features();
				if (step >= lists.size()) {
					continue;
				}
				for (Holder<PlacedFeature> holder : lists.get(step)) {
					indices.add(data.indexMapping().applyAsInt(holder.value()));
				}
			}
			int[] sorted = indices.toIntArray();
			Arrays.sort(sorted);
			for (int index : sorted) {
				// Reset first, always: this is what makes skipping the non-ore features free.
				random.setFeatureSeed(decorationSeed, index, step);
				PlacedFeature feature = data.features().get(index);
				if (!placeEverything && !placesOre(feature)) {
					continue;
				}
				attempted++;
				try {
					boolean ok = biomeCheck
							? placer.placeWithBiomeCheck(feature, random, origin)
							: placer.place(feature, random, origin);
					if (ok) {
						placed++;
					}
				} catch (Exception featureNeededAServer) {
					failed++;
					if (lastError == null) {
						lastError = featureNeededAServer;
					}
				}
			}
		}
	}

	/**
	 * Asked of the data, so a new ore in a future version is covered without a code change. 26.3
	 * deleted {@code Feature.ORE}/{@code ConfiguredFeature}; {@code getFeatures()} now yields
	 * {@code Holder<Feature>}, and every ore feature extends {@link AbstractOreFeature}
	 * ({@code OreFeature} and {@code ScatteredOreFeature}).
	 */
	private static boolean placesOre(PlacedFeature feature) {
		return feature.getFeatures()
				.anyMatch(h -> h.value() instanceof AbstractOreFeature);
	}
}
