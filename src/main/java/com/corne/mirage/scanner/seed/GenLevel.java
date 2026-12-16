package com.corne.mirage.scanner.seed;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.function.Supplier;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.attribute.EnvironmentAttribute;
import net.minecraft.world.attribute.EnvironmentAttributeReader;
import net.minecraft.world.attribute.SpatialAttributeInterpolator;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.BiomeResolver;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkSource;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.storage.LevelData;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * A {@link WorldGenLevel} with no server behind it, backed by a handful of generated
 * {@link ProtoChunk}s and recording every block vanilla writes into it.
 *
 * <h2>Why this class has to exist</h2>
 *
 * <p>Ore positions are not derivable from the seed by arithmetic. They are produced by the
 * <b>decoration</b> step, which is vanilla code that wants somewhere to place blocks — a
 * {@code WorldGenLevel}. The only implementation in the game is {@code WorldGenRegion}, whose
 * constructor demands a {@code ServerLevel}, and a client connected to a server has none. So
 * either this stub exists or ore prediction is guesswork, and the project notes are explicit
 * that <b>guessed ore positions must not ship</b>: plausible-but-wrong means digging and
 * finding nothing, on camera.
 *
 * <p>Nothing here approximates worldgen. Vanilla's own {@code PlacedFeature},
 * {@code OreFeature} and placement modifiers run unmodified; this class only answers their
 * questions about the world and writes down what they decide.
 *
 * <h2>Writes are bucketed, not clipped</h2>
 *
 * <p>An ore vein seeded in one chunk routinely lands partly in the next one — that is why a
 * vein looks continuous across a chunk border. Vanilla allows this because
 * {@code WorldGenRegion} spans a neighbourhood, not one chunk. So this level holds a
 * <b>3×3 block of chunks</b> and permits writes anywhere inside it; the caller keeps the
 * writes it cares about and discards the rest. Clipping to the centre chunk instead would
 * shave the overhanging end off every vein, and those holes would look exactly like a
 * prediction that is slightly wrong.
 *
 * <p>Writes go directly into the proto chunk because
 * features read back what they placed — an ore feature checks what is already at a position
 * before replacing it, so a write-only sink would let two veins occupy the same blocks.
 *
 * <h2>What is deliberately a stub</h2>
 *
 * <p>Sounds, particles, game events, entity collision and difficulty are no-ops: decoration
 * never consults them for ores, and a wrong answer is cheaper than a fake one. {@link #getLevel()}
 * returns {@code null} on purpose — anything that genuinely needs a {@code ServerLevel} cannot
 * be served honestly here, so it throws and {@link SeedOres} drops that one feature rather than
 * the whole chunk.
 */
public final class GenLevel implements WorldGenLevel {

	private final long seed;
	private final DimensionType dimension;
	private final RegistryAccess registries;
	private final NoiseBasedChunkGenerator generator;
	private final LevelHeightAccessor heights;
	private final BiomeManager biomeManager;
	private final Climate.Sampler sampler;
	private final BiomeResolver resolver;
	private final WorldBorder border = new WorldBorder();
	private final RandomSource random = RandomSource.create();

	private final Map<Long, ProtoChunk> chunks = new HashMap<>();
	private final BlockState air = Blocks.AIR.defaultBlockState();

	public GenLevel(long seed, RegistryAccess registries, NoiseBasedChunkGenerator generator,
			LevelHeightAccessor heights, Climate.Sampler sampler, DimensionType dimension) {
		this.dimension = dimension;
		this.seed = seed;
		this.registries = registries;
		this.generator = generator;
		this.heights = heights;
		this.sampler = sampler;
		// 26.3 moved getNoiseBiome(x,y,z) onto BiomeResolver; the sampler-bound resolver from the
		// biome source answers the uncached-noise-biome queries the BiomeManager makes.
		this.resolver = generator.getBiomeSource().createResolver(sampler);
		// Exactly what WorldGenRegion does: the level itself is the noise source, so the lookup
		// goes through the chunks that were filled from noise, and the zoom seed is OBFUSCATED.
		// Passing the raw seed here moves the fuzzy quart offset, which silently shifts the biome
		// BiomeFilter sees near every biome boundary - ore in a biome that cannot host it.
		this.biomeManager = new BiomeManager(this, BiomeManager.obfuscateSeed(seed));
	}

	/** Put a generated chunk into the neighbourhood this level exposes. */
	public void put(ProtoChunk chunk) {
		chunks.put(chunk.getPos().pack(), chunk);
	}

	public ProtoChunk chunkAt(ChunkPos pos) {
		return chunks.get(pos.pack());
	}

	/** Drop a chunk as the terrain window slides past it. */
	public void remove(long chunkKey) {
		chunks.remove(chunkKey);
	}

	// --- the two methods this whole class is for ----------------------------------------

	@Override
	public boolean setBlock(BlockPos pos, BlockState state, int flags, int recursion) {
		ProtoChunk chunk = chunks.get(ChunkPos.pack(pos.getX() >> 4, pos.getZ() >> 4));
		if (chunk == null || heights.isOutsideBuildHeight(pos.getY())) {
			return false;
		}
		chunk.setBlockState(pos, state, flags);
		return true;
	}

	@Override
	public BlockState getBlockState(BlockPos pos) {
		ProtoChunk chunk = chunks.get(ChunkPos.pack(pos.getX() >> 4, pos.getZ() >> 4));
		if (chunk == null || heights.isOutsideBuildHeight(pos.getY())) {
			return air;
		}
		return chunk.getBlockState(pos);
	}

	/**
	 * Vanilla asks this before writing, and answers false outside its region. Ours is the 3x3
	 * that was loaded: a feature reaching past it is a feature whose write vanilla would have
	 * made in a chunk we are not looking at, and the caller sweeps every chunk anyway.
	 */
	@Override
	public boolean ensureCanWrite(BlockPos pos) {
		return chunks.containsKey(ChunkPos.pack(pos.getX() >> 4, pos.getZ() >> 4));
	}

	// --- reads that have real answers ---------------------------------------------------

	@Override
	public FluidState getFluidState(BlockPos pos) {
		return getBlockState(pos).getFluidState();
	}

	@Override
	public ChunkAccess getChunk(int cx, int cz, ChunkStatus status, boolean required) {
		ProtoChunk chunk = chunks.get(ChunkPos.pack(cx, cz));
		if (chunk == null && required) {
			throw new IllegalStateException("chunk " + cx + ", " + cz + " is outside the seed window");
		}
		return chunk;
	}

	@Override
	public boolean hasChunk(int cx, int cz) {
		return chunks.containsKey(ChunkPos.pack(cx, cz));
	}

	@Override
	public int getHeight(Heightmap.Types type, int x, int z) {
		ProtoChunk chunk = chunks.get(ChunkPos.pack(x >> 4, z >> 4));
		if (chunk == null) {
			return getMinY();
		}
		return chunk.getHeight(type, x & 15, z & 15) + 1;
	}

	@Override
	public BlockPos getHeightmapPos(Heightmap.Types type, BlockPos pos) {
		return new BlockPos(pos.getX(), getHeight(type, pos.getX(), pos.getZ()), pos.getZ());
	}

	@Override
	public boolean isStateAtPosition(BlockPos pos, Predicate<BlockState> test) {
		return test.test(getBlockState(pos));
	}

	@Override
	public boolean isFluidAtPosition(BlockPos pos, Predicate<FluidState> test) {
		return test.test(getFluidState(pos));
	}

	@Override
	public long getSeed() {
		return seed;
	}

	@Override
	public RegistryAccess registryAccess() {
		return registries;
	}

	@Override
	public BiomeManager getBiomeManager() {
		return biomeManager;
	}

	@Override
	public Holder<Biome> getUncachedNoiseBiome(int x, int y, int z) {
		return resolver.getNoiseBiome(x, y, z);
	}

	@Override
	public DimensionType dimensionType() {
		return dimension;
	}

	@Override
	public int getSeaLevel() {
		return generator.getSeaLevel();
	}

	@Override
	public int getHeight() {
		return heights.getHeight();
	}

	@Override
	public int getMinY() {
		return heights.getMinY();
	}

	@Override
	public RandomSource getRandom() {
		return random;
	}

	@Override
	public boolean isClientSide() {
		return false;
	}

	@Override
	public FeatureFlagSet enabledFeatures() {
		return FeatureFlags.VANILLA_SET;
	}

	@Override
	public WorldBorder getWorldBorder() {
		return border;
	}

	// --- honest no-ops: decoration does not consult these for ores ----------------------

	@Override
	public boolean removeBlock(BlockPos pos, boolean moving) {
		return setBlock(pos, air, 3, 512);
	}

	@Override
	public boolean destroyBlock(BlockPos pos, boolean drop, Entity breaker, int recursion) {
		return setBlock(pos, air, 3, recursion);
	}

	@Override
	public BlockEntity getBlockEntity(BlockPos pos) {
		ProtoChunk chunk = chunks.get(ChunkPos.pack(pos.getX() >> 4, pos.getZ() >> 4));
		return chunk == null ? null : chunk.getBlockEntity(pos);
	}

	@Override
	public <T extends BlockEntity> Optional<T> getBlockEntity(BlockPos pos, BlockEntityType<T> type) {
		return Optional.ofNullable(type.getBlockEntity(this, pos));
	}

	/** No entities are generated here, so nothing can see any. */
	@Override
	public List<net.minecraft.world.entity.player.Player> players() {
		return List.of();
	}

	@Override
	public <T extends Entity> List<T> getEntities(
			net.minecraft.world.level.entity.EntityTypeTest<Entity, T> test, AABB box,
			Predicate<? super T> filter) {
		return List.of();
	}

	@Override
	public List<Entity> getEntities(Entity except, AABB box, Predicate<? super Entity> filter) {
		return List.of();
	}

	// Lighting and tint belong to rendering, which never happens here. Decoration does not
	// read light - that is a server-side light engine's job and runs after generation.

	@Override
	public net.minecraft.world.level.lighting.LevelLightEngine getLightEngine() {
		return null;
	}

	// Scheduled ticks are real: a feature that places water schedules a fluid tick, and
	// vanilla routes those into the proto chunk being generated. Same wrapper vanilla uses.

	@Override
	public net.minecraft.world.ticks.LevelTickAccess<net.minecraft.world.level.block.Block>
			getBlockTicks() {
		return new net.minecraft.world.ticks.WorldGenTickAccess<>(pos -> {
			ProtoChunk chunk = chunks.get(ChunkPos.pack(pos.getX() >> 4, pos.getZ() >> 4));
			return chunk == null ? null : chunk.getBlockTicks();
		});
	}

	@Override
	public net.minecraft.world.ticks.LevelTickAccess<net.minecraft.world.level.material.Fluid>
			getFluidTicks() {
		return new net.minecraft.world.ticks.WorldGenTickAccess<>(pos -> {
			ProtoChunk chunk = chunks.get(ChunkPos.pack(pos.getX() >> 4, pos.getZ() >> 4));
			return chunk == null ? null : chunk.getFluidTicks();
		});
	}

	@Override
	public EnvironmentAttributeReader environmentAttributes() {
		return EnvironmentAttributeReader.EMPTY;
	}

	@Override
	public int getSkyDarken() {
		return 0;
	}

	@Override
	public long nextSubTickCount() {
		return 0L;
	}

	@Override
	public List<VoxelShape> getEntityCollisions(Entity entity, AABB box) {
		return List.of();
	}

	@Override
	public net.minecraft.world.level.BlockGetter getChunkForCollisions(int cx, int cz) {
		return chunks.get(ChunkPos.pack(cx, cz));
	}

	@Override
	public void playSound(Entity source, BlockPos pos, SoundEvent sound, SoundSource category,
			float volume, float pitch) {
	}

	@Override
	public void addParticle(ParticleOptions particle, double x, double y, double z,
			double vx, double vy, double vz) {
	}

	@Override
	public void levelEvent(Entity source, int type, BlockPos pos, int data) {
	}

	@Override
	public void gameEvent(Holder<GameEvent> event, Vec3 at, GameEvent.Context context) {
	}

	@Override
	public void setCurrentlyGenerating(Supplier<String> what) {
	}

	/**
	 * Null on purpose, and the one place this stub refuses to pretend. Nothing that truly needs
	 * a {@code ServerLevel} can be answered here, so it throws where it is used and
	 * {@link SeedOres} loses that feature instead of silently generating something wrong.
	 */
	@Override
	public ServerLevel getLevel() {
		return null;
	}

	@Override
	public DifficultyInstance getCurrentDifficultyAt(BlockPos pos) {
		return null;
	}

	/**
	 * A fixed, calm, daytime world.
	 *
	 * <p>Not an ornament: with this null, eleven features per chunk died on
	 * {@code getLevelData().getGameTime()} and were lost from the prediction. Decoration only
	 * reads the clock and the weather, and both are constants at generation time - vanilla
	 * generates a chunk the same way whatever the hour - so answering is strictly better than
	 * throwing. Game time 0 keeps it deterministic, which is the whole point of a seed mode.
	 */
	private static final LevelData GENERATION_TIME = new LevelData() {
		@Override
		public RespawnData getRespawnData() {
			return null;
		}

		@Override
		public long getGameTime() {
			return 0L;
		}

		@Override
		public boolean isHardcore() {
			return false;
		}

		@Override
		public net.minecraft.world.Difficulty getDifficulty() {
			return net.minecraft.world.Difficulty.NORMAL;
		}

		@Override
		public boolean isDifficultyLocked() {
			return false;
		}
	};

	@Override
	public LevelData getLevelData() {
		return GENERATION_TIME;
	}

	@Override
	public MinecraftServer getServer() {
		return null;
	}

	@Override
	public ChunkSource getChunkSource() {
		return null;
	}
}
