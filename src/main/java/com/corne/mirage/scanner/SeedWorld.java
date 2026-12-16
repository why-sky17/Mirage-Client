package com.corne.mirage.scanner;

import java.util.List;
import java.util.concurrent.CompletableFuture;

import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.RegistryDataLoader;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.VanillaPackResources;
import net.minecraft.server.packs.repository.ServerPacksSource;
import net.minecraft.tags.TagLoader;
import net.minecraft.server.packs.resources.MultiPackResourceManager;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterLists;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import net.minecraft.world.level.storage.LevelStorageSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Vanilla world generation, run locally from a seed you were given.
 *
 * <p>Everything here comes out of the seed and the client's own jar. Nothing is read from
 * the connected server - that is the whole point, because the server's block data is the
 * thing that may be falsified, while the seed plus vanilla generation is not.
 *
 * <h2>Why the registries are loaded, not built from code</h2>
 *
 * <p>An earlier version used {@code VanillaRegistries.createLookup()}, which builds the
 * builtin biome and noise data from datagen code. That is enough for terrain, but not for
 * structures: {@code Structure.generate} wants a real {@link RegistryAccess}, and jigsaw
 * structures look up template pools and processor lists through it.
 *
 * <p>The client jar ships the entire vanilla <em>data</em> pack - 65 biomes, 34
 * structures, 188 template pools, 40 processor lists, 20 structure sets, 7 noise settings
 * - because singleplayer runs an integrated server off it. So
 * {@link ServerPacksSource#createVanillaPackSource()} plus {@link RegistryDataLoader}
 * gives a genuine {@code RegistryAccess} built from the same JSON a server would read.
 *
 * <p>This also has to be <strong>one</strong> registry set, not two. {@code HolderSet}
 * membership compares holder identity, so the biome holders the generator hands out must
 * come from the same registry as the biome set a structure says it may spawn in. Two
 * providers would silently never match and every structure check would fail.
 *
 * <p>Loading is slow and allocates heavily, so it happens once, lazily, off the render
 * thread.
 */
public final class SeedWorld {

	private static final Logger LOGGER = LoggerFactory.getLogger(SkybaseClient.MOD_ID);

	private final long seed;
	private boolean nether;
	private SeedWorld netherWorld;

	public boolean isNether() { return nether; }

	/** Share one frozen registry load. Build the Nether sampler lazily on the ore worker. */
	public synchronized SeedWorld nether() {
		if (!ready()) {
			throw new IllegalStateException("Seed registries are not ready");
		}
		if (netherWorld == null) {
			SeedWorld other = new SeedWorld(seed, storage);
			other.nether = true;
			other.configure(registries, templates);
			netherWorld = other;
		}
		return netherWorld;
	}

	public net.minecraft.world.level.dimension.DimensionType dimensionType() {
		return registries.lookupOrThrow(Registries.DIMENSION_TYPE).getValueOrThrow(nether
				? net.minecraft.world.level.dimension.BuiltinDimensionTypes.NETHER
				: net.minecraft.world.level.dimension.BuiltinDimensionTypes.OVERWORLD);
	}

	/**
	 * Where the template manager should look for player-saved structures. Null in the mod -
	 * there is no world folder on a client connected to a server - which is what
	 * StructureTemplateManagerMixin makes survivable. The headless check passes a real one,
	 * because mixins are not applied outside the game.
	 */
	private final LevelStorageSource.LevelStorageAccess storage;

	private volatile RegistryAccess.Frozen registries;
	private volatile NoiseBasedChunkGenerator generator;
	private volatile MultiNoiseBiomeSource biomeSource;
	private volatile RandomState randomState;
	private volatile Climate.Sampler climateSampler;
	private volatile LevelHeightAccessor heights;
	private volatile StructureTemplateManager templates;
	private volatile boolean failed;
	private CompletableFuture<Void> warmup;

	public SeedWorld(long seed) {
		this(seed, null);
	}

	public SeedWorld(long seed, LevelStorageSource.LevelStorageAccess storage) {
		this.seed = seed;
		this.storage = storage;
	}

	public long seed() {
		return seed;
	}

	public boolean ready() {
		return generator != null; // published last, after all dependent fields
	}

	public boolean failed() {
		return failed;
	}

	/* ---- what the structure finder needs -------------------------------------------- */

	public RegistryAccess registryAccess() {
		return registries;
	}

	public NoiseBasedChunkGenerator generator() {
		return generator;
	}

	public MultiNoiseBiomeSource biomeSource() {
		return biomeSource;
	}

	public RandomState randomState() {
		return randomState;
	}

	/**
	 * The climate sampler the generator uses to answer "which biome is at this noise point".
	 *
	 * <p>26.3 removed {@code RandomState.sampler()}; the climate sampler is now built from the
	 * random state against a {@link SamplerContext}. The uncached context samples the same density
	 * functions a cached one would - it only forgoes the per-chunk buffer reuse vanilla uses for
	 * throughput, which the structure finder's handful of point queries does not need.
	 */
	public Climate.Sampler climateSampler() {
		return climateSampler;
	}

	/** Build bounds from the dimension type. */
	public LevelHeightAccessor heights() {
		return heights;
	}

	/** The dimension noise settings, for the surface rule carvers need. */
	public NoiseGeneratorSettings noiseSettings() {
		return registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.NOISE_SETTINGS)
				.getOrThrow(nether ? NoiseGeneratorSettings.NETHER : NoiseGeneratorSettings.OVERWORLD).value();
	}

	public StructureTemplateManager templates() {
		return templates;
	}

	/* ---- bootstrap ------------------------------------------------------------------ */

	/**
	 * Kick off registry loading. Safe to call repeatedly.
	 *
	 * <p>A previous failure is <strong>not</strong> final, because the usual reason for one
	 * is being called too early: at mod init there is no world yet and the load fails, while
	 * the same call on world join succeeds. So a failed attempt is retried rather than
	 * latched - an early failure used to leave the HUD reading {@code seed FAILED} for the
	 * rest of the session, with every seed feature dead until the seed was re-applied by
	 * hand.
	 */
	public synchronized void warmUp() {
		if (ready()) {
			return;
		}
		if (warmup != null && !warmup.isDone()) {
			return;
		}
		failed = false;
		warmup = CompletableFuture.runAsync(this::build);
	}

	private void build() {
		try {
			long t0 = System.currentTimeMillis();

			// The vanilla data pack, straight out of the client jar. No server involved.
			// 26.3 made VanillaPackResources a wrapper. Its asResourceManager() looks like the
			// server-data manager but is NOT: read out of the jar it builds a FallbackResourceManager
			// over PackType.CLIENT_RESOURCES (assets/...), so it exposes none of data/minecraft/worldgen
			// or the new 26.3 variant registries (cat_variant, cow_variant, painting_variant, ...),
			// and the registry load silently came up empty - the required-non-empty variant registries
			// then failed the whole load. So build the SERVER_DATA manager explicitly over the pack's
			// full resources, exactly as 26.2 did with MultiPackResourceManager(SERVER_DATA, vanilla).
			VanillaPackResources vanilla = ServerPacksSource.createVanillaPackSource();
			ResourceManager resources = new MultiPackResourceManager(
					PackType.SERVER_DATA, List.of(vanilla.fullResources()));

			// Static registries (blocks, items, ...) resolve the worldgen JSON references.
			RegistryAccess.Frozen statics =
					RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);

			// Tags have to be bound before the worldgen registries load, because the
			// worldgen JSON refers to them: an ancient city names #ancient_city_replaceable,
			// and without the tag data the load fails outright with "Missing tag".
			//
			// Which way round that happens depends on where we are. In a running game the
			// static registries are already frozen with their tags bound, and asking to load
			// them from resources throws "Invalid method used for tag loading" - so the
			// registries as they stand are what we want. Outside the game (the headless
			// check) nothing has bound them, and this two-step - the same one the server's
			// own WorldLoader does - is required. Try that, fall back to as-is.
			List<HolderLookup.RegistryLookup<?>> staticLookups;
			try {
				List<Registry.PendingTags<?>> pendingTags =
						TagLoader.loadTagsForExistingRegistries(resources, statics);
				staticLookups = TagLoader.buildUpdatedLookups(statics, pendingTags);
				// Binding them is a separate step, and leaving it out cost an afternoon.
				// buildUpdatedLookups only makes lookups for loading worldgen JSON; it does not
				// put the tags on the blocks. Until apply() runs, BlockState.is(#stone_ore_
				// replaceables) is false for every block in the game - so structures, which ask
				// about biome sets, worked perfectly while ore prediction placed exactly nothing
				// and reported no error at all. Vanilla's WorldLoader calls this too.
				pendingTags.forEach(Registry.PendingTags::apply);
			} catch (IllegalStateException alreadyBound) {
				LOGGER.debug("Tags already bound, using the registries as they are", alreadyBound);
				staticLookups = statics.listRegistries().toList();
			}

			// 26.3 renamed WORLDGEN_REGISTRIES -> WORLD_REGISTRIES (same list: the registries a
			// world is built from - biomes, structures, noise, template pools and the rest).
			RegistryAccess.Frozen loaded = RegistryDataLoader.load(
					resources, staticLookups, RegistryDataLoader.WORLD_REGISTRIES,
					Runnable::run).join();

			// Null level storage: there is no world folder here. A mixin makes the
			// constructor tolerate that - see StructureTemplateManagerMixin.
			StructureTemplateManager tm = new StructureTemplateManager(
					resources, storage, DataFixers.getDataFixer(), BuiltInRegistries.BLOCK);

			configure(loaded, tm);
			LOGGER.info("Seed world ready for {} in {} ms", seed, System.currentTimeMillis() - t0);
		} catch (Throwable t) {
			failed = true;
			LOGGER.error("Could not build seed world for {}", seed, t);
		}
	}

	private void configure(RegistryAccess.Frozen loaded, StructureTemplateManager tm) {
		Holder<NoiseGeneratorSettings> settings = loaded
				.lookupOrThrow(Registries.NOISE_SETTINGS)
				.getOrThrow(nether ? NoiseGeneratorSettings.NETHER : NoiseGeneratorSettings.OVERWORLD);
		MultiNoiseBiomeSource biomes = MultiNoiseBiomeSource.createFromPreset(
				loaded.lookupOrThrow(Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST)
						.getOrThrow(nether ? MultiNoiseBiomeSourceParameterLists.NETHER
						: MultiNoiseBiomeSourceParameterLists.OVERWORLD));
		NoiseBasedChunkGenerator gen = new NoiseBasedChunkGenerator(biomes, settings);
		// 26.3 RandomState.create now takes the NormalNoise lookup, the seed, then the settings
		// value - was (RegistryAccess, ResourceKey<NoiseGeneratorSettings>, seed).
		RandomState rs = RandomState.create(
				loaded.lookupOrThrow(Registries.NOISE), seed, settings.value());
		Climate.Sampler sampler = rs.createClimateSampler(SamplerContext.EMPTY_UNCACHED);
		registries = loaded;
		biomeSource = biomes;
		randomState = rs;
		climateSampler = sampler;
		// Nether chunks are 256 high even though noise fills only the lower 128.
		var type = dimensionType();
		heights = LevelHeightAccessor.create(type.minY(), type.height());
		templates = tm;
		generator = gen;
	}

	/* ---- terrain -------------------------------------------------------------------- */

	/**
	 * The column vanilla generation produces at this x/z - base terrain only, before any
	 * decoration. Comparing it against what the server actually sent is how player-built
	 * terrain shows up.
	 *
	 * @return null until {@link #warmUp()} has finished
	 */
	public NoiseColumn vanillaColumn(int x, int z, LevelHeightAccessor h) {
		NoiseBasedChunkGenerator gen = generator;
		RandomState rs = randomState;
		if (gen == null || rs == null) {
			return null;
		}
		return gen.getBaseColumn(x, z, h, rs);
	}

	/** The vanilla surface height at this x/z, or {@link Integer#MIN_VALUE} if not ready. */
	public int vanillaHeight(int x, int z, LevelHeightAccessor h) {
		NoiseBasedChunkGenerator gen = generator;
		RandomState rs = randomState;
		if (gen == null || rs == null) {
			return Integer.MIN_VALUE;
		}
		return gen.getBaseHeight(x, z, Heightmap.Types.WORLD_SURFACE_WG, h, rs);
	}
}
