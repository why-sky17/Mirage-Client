package com.corne.mirage.scanner;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.corne.mirage.scanner.seed.OreKeys;
import com.corne.mirage.scanner.seed.SeedOres;
import com.corne.mirage.scanner.seed.SeedProof;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;

/**
 * Ore x-ray from the blocks the client already has.
 *
 * <h2>Why this exists alongside the seed</h2>
 *
 * <p>There are two ways to see ore through rock, and they fail in opposite situations:
 *
 * <ul>
 *   <li><strong>This one</strong> reads the chunks the server already sent. It is exact,
 *       immediate, and needs nothing but the blocks in memory. It sees only what the server
 *       chose to tell us, so under anti-xray that hides terrain past a chunk, it goes blind
 *       with it.</li>
 *   <li><strong>Seed prediction</strong> re-runs vanilla generation locally, so it is not
 *       limited by what the server sends at all. It needs the decoration step, which is a
 *       much bigger job, and it only knows where ore <em>generated</em> - not where anyone
 *       has since mined or placed it.</li>
 * </ul>
 *
 * <p>The source switch selects one of these views.
 *
 * <h2>How it reads the world</h2>
 *
 * <p>Per section, through {@link LevelChunkSection#getStates()}, and it skips a section
 * outright when {@code hasOnlyAir()}. Reading 16x16x16 positions through
 * {@code level.getBlockState} would be a million lookups a scan; going at the palette
 * directly is what makes a wide radius affordable.
 *
 * <p>Nothing is requested from the server and no packet is sent. This only looks at what
 * already arrived.
 */
public final class OreScan {

	/** Rescan at most this often. A sweep is cheap but not free, and ore does not move. */
	private static final long SCAN_INTERVAL_MS = 1_000L;

	private final SkybaseConfig config;
	private final List<Esp.Box> marks = new ArrayList<>();
	private final List<Vein> veins = new ArrayList<>();
	private final Map<String, Integer> tally = new HashMap<>();

	private boolean enabled;
	private boolean lastNeverTrust;
	private int lastSelection;
	private int lastColorRevision;
	private boolean lastVeinMode;
	private int lastRadius;
	private int blocksFound;

	public OreScan(SkybaseConfig config) {
		this.config = config;
	}

	public boolean enabled() {
		return enabled;
	}

	public void toggle() {
		enabled = !enabled;
		if (!enabled) {
			clear();
		} else {
			lastQueueSweepMs = 0L;
		}
	}

	/**
	 * Forget a chunk, so the next sweep reads it again.
	 *
	 * <p>This is what stops a mined-out vein hanging in the air for up to
	 * {@link #CHUNK_STALE_MS}. The staleness timer alone made SeedRay look like it was
	 * guessing, when it was really just reading a cache nobody had told about the change.
	 */
	public void invalidate(int cx, int cz) {
		long key = (((long) cx) << 32) | (cz & 0xFFFFFFFFL);
		ChunkOres had = cache.remove(key);
		if (had != null) {
			lastQueueSweepMs = 0;
			dirty = true;
		}
	}

	public void clear() {
		cache.clear();
		queue.clear();
		lastQueueSweepMs = lastRebuildMs = lastAccuracyMs = 0L;
		capped = loggedSample = false;
		measureIndex = 0;
		accuracy = pendingAccuracy = new SeedProof.Result(0, 0, 0, 0, 0, 0, 0, 0);
		dirty = false;
		marks.clear();
		veins.clear();
		tally.clear();
		blocksFound = 0;
	}

	/** Per-block markers, empty in whole-vein mode. */
	public List<Esp.Box> marks() {
		return marks;
	}

	/** One tinted volume per vein, empty in per-block mode. */
	public List<Vein> veins() {
		return veins;
	}

	public int blocksFound() {
		return blocksFound;
	}

	/** Ore kind to how many blocks of it are in range, for the HUD. */
	public Map<String, Integer> tally() {
		return tally;
	}

	/** Cache local components. Only their boundary blocks need joining during rebuild. */
	private record ChunkOres(Map<String, List<BlockPos>> byKind,
			Map<String, List<LocalVein>> veinsByKind, long scannedAtMs) {
	}

	/**
	 * How many chunks may be scanned in one tick.
	 *
	 * <p>This is the whole stutter fix. The old version swept the entire radius at once: at
	 * 12 chunks that is 625 chunks, up to 24 sections each, 4096 blocks a section — tens of
	 * millions of reads, on the client thread, once a second. It did not matter that the
	 * average was affordable; the work landed in a single frame, so the frame dropped. A
	 * budget turns one 600 ms hitch into a few hundred frames nobody notices.
	 */
	private static final int CHUNKS_PER_TICK = 3;

	/** A cached chunk is re-read after this long, to pick up blocks someone has mined. */
	private static final long CHUNK_STALE_MS = 20_000L;

	private final Map<Long, ChunkOres> cache = new HashMap<>();
	private final ArrayDeque<Long> queue = new ArrayDeque<>();
	private long lastQueueSweepMs;
	private boolean dirty;

	public void maybeScan(Minecraft mc) {
		if (!enabled || mc.level == null || mc.player == null) {
			return;
		}
		long now = System.currentTimeMillis();

		if (seedMode() != lastNeverTrust || lastRadius != config.seedRayRadiusChunks()) {
			clear();
			lastNeverTrust = seedMode();
			lastRadius = config.seedRayRadiusChunks();
		}
		int selection = 0;
		for (String key : SkybaseConfig.ORES) {
			selection = (selection << 1) | (config.oreOn(key) ? 1 : 0);
		}
		if (selection != lastSelection || lastVeinMode != config.seedRayVeinMode()
				|| lastColorRevision != config.oreColorRevision()) {
			lastColorRevision = config.oreColorRevision();
			lastSelection = selection;
			lastVeinMode = config.seedRayVeinMode();
			dirty = true;
		}
		if (now - lastQueueSweepMs >= SCAN_INTERVAL_MS) {
			lastQueueSweepMs = now;
			refreshQueue(mc, now);
		}

		if (seedMode()) {
			collectFromSeed(mc.player.blockPosition(), SkybaseClient.seedOres(), SkybaseClient.minedByMe(), now);
			measureAccuracy(mc, now);
		} else {
			int budget = CHUNKS_PER_TICK;
			while (budget > 0 && !queue.isEmpty()) {
				long key = queue.poll();
				int cx = (int) (key >> 32);
				int cz = (int) key;
				if (!mc.level.getChunkSource().hasChunk(cx, cz)) {
					continue;
				}
				collectLive(mc.level.getChunk(cx, cz), now);
				budget--;
			}
		}

		// Throttled, because a rebuild is not cheap in seed mode and the thing that makes it
		// dirty is chunks arriving - three a tick while the predictor fills in. Rebuilding per
		// tick meant re-allocating every marker in the radius, and sorting them, twenty times a
		// second. Four times a second is faster than anyone can see markers appear.
		if (dirty && now - lastRebuildMs >= REBUILD_INTERVAL_MS) {
			dirty = false;
			lastRebuildMs = now;
			rebuild(mc.player.blockPosition());
		}
	}

	private static final long REBUILD_INTERVAL_MS = 250L;
	private long lastRebuildMs;

	/**
	 * Seed mode asked for, <b>and</b> a seed to run it with.
	 *
	 * <p>Without a seed there is nothing to predict from, and the switch on its own used to
	 * take the mode down the seed path anyway: the predictor was never built, so it returned
	 * no chunks, so the view was simply empty. No error, no marker, no explanation - the mode
	 * looked broken rather than unconfigured, which is the same silent-failure shape as
	 * everything else in this file.
	 *
	 * <p>So the seed decides, not the switch. With no seed in the config, SeedRay reads the
	 * loaded chunks the server sent - which is the half that needs nothing and always works.
	 */
	private boolean seedMode() {
		return SkybaseClient.seedModeActive();
	}

	/** For the panel: is the switch on but unusable? */
	public boolean seedWanted() {
		return config.seedRayNeverTrust();
	}

	public boolean seedRunning() {
		return seedMode();
	}

	/**
	 * NEVER TRUST mode: take chunks from the seed predictor instead of from the world.
	 *
	 * <p>The predictor runs on its own thread and fills in chunks as it finishes them, so this
	 * only ever collects. It deliberately does <b>not</b> consult
	 * {@code mc.level.getChunkSource().hasChunk}: not needing the server to have sent a chunk is
	 * the entire reason this mode exists, and a radius well past render distance is the point.
	 *
	 * <p>Nothing here goes stale, because nothing here can change. A seed-predicted chunk is the
	 * same answer forever. Only our own breaks are subtracted when collecting it.
	 */
	public void collectFromSeed(BlockPos me, SeedOres seed, MinedByMe mine, long now) {
		if (!enabled || seed == null) {
			return;
		}
		int pcx = me.getX() >> 4;
		int pcz = me.getZ() >> 4;
		int radius = config.seedRayRadiusChunks();

		int budget = CHUNKS_PER_TICK;
		for (int dx = -radius; dx <= radius && budget > 0; dx++) {
			for (int dz = -radius; dz <= radius && budget > 0; dz++) {
				int cx = pcx + dx;
				int cz = pcz + dz;
				long key = (((long) cx) << 32) | (cz & 0xFFFFFFFFL);
				if (cache.containsKey(key)) {
					continue;
				}
				List<SeedOres.Placed> predicted = seed.oresIn(cx, cz);
				if (predicted == null) {
					continue;
				}
				cache.put(key, fromSeed(predicted, mine, now));
				dirty = true;
				budget--;
			}
		}
	}

	/**
	 * How well the seed prediction matches the chunks the server actually sent.
	 *
	 * <p>Measured, never assumed, and only over chunks that are <b>loaded</b> - so it is a real
	 * comparison against the server's own blocks, not a claim about the ones it has not sent.
	 *
	 * <p>It exists because "I dig to it and there's nothing there" has four causes that feel
	 * identical from the end of a tunnel: a cave took the rock, the rock is there and the ore
	 * never was, somebody built over it, or it is a different ore. Guessing between them is how
	 * you spend an evening wiring up carvers to fix something that was not the carvers.
	 */
	private SeedProof.Result accuracy = new SeedProof.Result(0, 0, 0, 0, 0, 0, 0, 0);
	private long lastAccuracyMs;

	public SeedProof.Result accuracy() {
		return accuracy;
	}

	private void measureAccuracy(Minecraft mc, long now) {
		// generateArea holds the predictor monitor. Never wait for it on the client thread.
		if (SkybaseClient.predicting() || now - lastAccuracyMs < 3_000L) {
			return;
		}
		lastAccuracyMs = now;
		SeedOres seed = SkybaseClient.seedOres();
		if (seed == null || mc.player == null || mc.level == null) {
			return;
		}

		// ONE chunk per pass, round-robin over the 5x5, because this runs on the client tick.
		// Measuring all 25 at once meant walking 25 chunks of block data and building 1600
		// noise columns inside a single frame - seconds of work on the thread that draws, which
		// is not a slow diagnostic, it is the game not responding. A full picture now takes
		// about a minute to come round instead of arriving all at once, and that is fine: it
		// is a diagnostic, and nothing is waiting on it.
		// Latch the centre for the whole pass. Re-reading the player every three seconds meant
		// the 5x5 drifted as you walked, so a "pass" was 25 chunks from 25 different places.
		if (measureIndex == 0) {
			measureCx = mc.player.blockPosition().getX() >> 4;
			measureCz = mc.player.blockPosition().getZ() >> 4;
		}
		int cx = measureCx - 2 + (measureIndex % 5);
		int cz = measureCz - 2 + (measureIndex / 5);
		measureIndex++;

		if (mc.level.getChunkSource().hasChunk(cx, cz)) {
			if (seed.hasChunk(cx, cz)) {
				SeedProof.Result one =
						SeedProof.againstLoadedChunk(seed, mc.level.getChunk(cx, cz));
				pendingAccuracy = pendingAccuracy.plus(one);
				// One line, once a session. The headless diff against a saved world says this
				// predictor is 92% exact, and the panel in game says 0% - so one of the two is
				// measuring something it does not think it is, and the only way to tell which
				// is to have the game say what it actually compared.
				if (!loggedSample && one.predicted() > 0) {
					loggedSample = true;
					SkybaseClient.LOGGER.info(
							"accuracy sample chunk {},{}: predicted={} realOre={} exact={} "
									+ "asRock={} asAir={} | {}",
							cx, cz, one.predicted(), one.present(), one.found(),
							one.asRock(), one.asAir(),
							SeedProof.sample(seed, mc.level.getChunk(cx, cz)));
				}
			}
		}

		// Show the running comparison in the menu without waiting for all 25 chunks.
		accuracy = pendingAccuracy;
		if (measureIndex >= 25) {
			measureIndex = 0;
			pendingAccuracy = new SeedProof.Result(0, 0, 0, 0, 0, 0, 0, 0);
		}
	}

	private int measureIndex;
	private int measureCx;
	private int measureCz;
	private boolean loggedSample;
	private SeedProof.Result pendingAccuracy = new SeedProof.Result(0, 0, 0, 0, 0, 0, 0, 0);

	/**
	 * Turn predicted ore into the same per-chunk shape the live scanner produces.
	 *
	 * <p>The one subtraction allowed in this mode: blocks <b>you</b> broke are left out. Seed
	 * mode is otherwise blind to the present on purpose, and this is the single present-tense
	 * fact it is given - your own action, hiding only what it was already drawing. The user's
	 * rule, exactly: <i>"remove the tint once it knows you have MANUALLY mined it. if you never
	 * touched that block, the tint stays."</i> Ore someone else cleared, ore a cave removed and
	 * ore the server is hiding all stay marked, because none of those are things you did.
	 */
	private ChunkOres fromSeed(List<SeedOres.Placed> predicted, MinedByMe mine, long now) {
		Map<String, List<BlockPos>> byKind = new HashMap<>();
		for (SeedOres.Placed p : predicted) {
			String kind = OreKeys.keyOf(p.state().getBlock());
			if (kind == null) {
				continue;
			}
			if (mine != null && mine.has(p.pos())) {
				continue;
			}
			byKind.computeIfAbsent(kind, k -> new ArrayList<>()).add(p.pos());
		}
		return clustered(byKind, now);
	}

	/** Queue chunks in range that have never been read, or whose reading has gone stale. */
	private void refreshQueue(Minecraft mc, long now) {
		BlockPos me = mc.player.blockPosition();
		int pcx = me.getX() >> 4;
		int pcz = me.getZ() >> 4;
		int radius = config.seedRayRadiusChunks();

		// Forget chunks that have left the radius, so the cache cannot grow without bound
		// as the player travels.
		cache.keySet().removeIf(boxed -> {
			long key = boxed;
			int cx = (int) (key >> 32);
			int cz = (int) key;
			if (Math.abs(cx - pcx) > radius || Math.abs(cz - pcz) > radius) {
				dirty = true;
				return true;
			}
			return false;
		});

		if (seedMode()) {
			return;
		}
		queue.clear();
		// Nearest first: the chunks you are stood in matter more than the edge of the radius,
		// and with a budget the order is what you actually see fill in.
		List<long[]> wanted = new ArrayList<>();
		for (int dx = -radius; dx <= radius; dx++) {
			for (int dz = -radius; dz <= radius; dz++) {
				int cx = pcx + dx;
				int cz = pcz + dz;
				long key = (((long) cx) << 32) | (cz & 0xFFFFFFFFL);
				if (!mc.level.getChunkSource().hasChunk(cx, cz)) {
					continue;
				}
				ChunkOres have = cache.get(key);
				if (have != null && now - have.scannedAtMs() < CHUNK_STALE_MS) {
					continue;
				}
				wanted.add(new long[] {key, (long) dx * dx + (long) dz * dz});
			}
		}
		wanted.sort((a, b) -> Long.compare(a[1], b[1]));
		for (long[] w : wanted) {
			queue.add(w[0]);
		}
	}

	/**
	 * The ceiling on what is drawn at once. Seed mode predicts every ore in the radius through
	 * the full height of the world - tens of thousands of markers - and nothing downstream was
	 * ever written to survive that. These are deliberately well under what the renderer can
	 * manage, because the failure mode is a hang rather than a dropped frame.
	 */
	private static final int MAX_MARKS = 4000;
	private static final int MAX_OUTLINES = 1500;

	/** Were there more markers than the ceiling, so the panel can say so? */
	private boolean capped;

	public boolean capped() {
		return capped;
	}

	/** Rebuild the render lists from the cache. Only when something actually changed. */
	public void rebuild(BlockPos eye) {
		marks.clear();
		veins.clear();
		tally.clear();
		blocksFound = 0;
		boolean veinMode = config.seedRayVeinMode();
		Map<String, List<LocalVein>> borders = new HashMap<>();

		for (ChunkOres c : cache.values()) {
			for (Map.Entry<String, List<BlockPos>> e : c.byKind().entrySet()) {
				String key = e.getKey();
				if (!config.oreOn(key)) {
					continue;
				}
				blocksFound += e.getValue().size();
				tally.merge(key, e.getValue().size(), Integer::sum);
				int argb = config.oreColorArgb(key);
				if (veinMode) {
					for (LocalVein v : c.veinsByKind().get(key)) {
						if (v.border().isEmpty()) {
							veins.add(new Vein(v.blocks(), argb));
						} else {
							borders.computeIfAbsent(key, k -> new ArrayList<>()).add(v);
						}
					}
				} else {
					for (BlockPos p : e.getValue()) {
						marks.add(new Esp.Box(p, argb));
					}
				}
			}
		}

		borders.forEach((key, parts) -> joinBorders(parts, config.oreColorArgb(key)));
		capped = trim(eye);
	}

	/**
	 * Keep only the nearest markers, and say so.
	 *
	 * <h3>Why there has to be a ceiling at all</h3>
	 *
	 * <p>Reaction mode can only ever draw the ore the server sent inside render distance, which
	 * is self-limiting. Seed mode has no such limit: it predicts <em>every</em> ore in the
	 * radius, through the whole height of the world, and the overworld holds roughly 300 ore
	 * blocks per chunk. At radius 4 that is about 26,000 markers, each drawn as a cube
	 * <em>and</em> a twelve-edge outline, rebuilt on the client every single frame - millions of
	 * vertices. The game does not report that as an error; it simply stops responding, which is
	 * exactly what it looked like: "crashed, this time exactly when pressing 7".
	 *
	 * <p>Nearest-first, because the markers that matter are the ones you could walk to. Sorting
	 * tens of thousands of entries costs nothing here - this runs when the cache changes, not
	 * per frame, which is the whole difference.
	 */
	private boolean trim(BlockPos eye) {
		boolean cut = false;
		if (marks.size() > MAX_MARKS) {
			marks.sort(java.util.Comparator.comparingDouble(b -> eye.distSqr(b.pos())));
			marks.subList(MAX_MARKS, marks.size()).clear();
			cut = true;
		}
		if (veins.size() > MAX_OUTLINES || veins.stream().mapToInt(v -> v.blocks().size()).sum() > MAX_MARKS) {
			veins.sort(java.util.Comparator.comparingLong(o -> centreDistSqr(eye, o.bounds())));
			int end = 0, cells = 0;
			while (end < Math.min(MAX_OUTLINES, veins.size())) {
				cells += veins.get(end).blocks().size();
				if (cells > MAX_MARKS && end > 0) break;
				end++;
			}
			veins.subList(end, veins.size()).clear();
			cut = true;
		}
		return cut;
	}

	private static long centreDistSqr(BlockPos eye, Esp.Outline o) {
		long dx = (o.minX() + o.maxX()) / 2 - eye.getX();
		long dy = (o.minY() + o.maxY()) / 2 - eye.getY();
		long dz = (o.minZ() + o.maxZ()) / 2 - eye.getZ();
		return dx * dx + dy * dy + dz * dz;
	}

	/**
	 * Read one chunk.
	 *
	 * <p>Every ore kind is collected, not only the ones switched on, because the cache has
	 * to survive the user toggling a kind — otherwise every toggle would re-read the whole
	 * radius. Filtering happens in {@link #rebuild}, which is cheap.
	 */
	public void collectLive(ChunkAccess chunk, long now) {
		if (!enabled) {
			return;
		}
		int cx = chunk.getPos().x();
		int cz = chunk.getPos().z();
		Map<String, List<BlockPos>> byKind = new HashMap<>();
		LevelChunkSection[] sections = chunk.getSections();
		int minSection = chunk.getMinSectionY();

		for (int i = 0; i < sections.length; i++) {
			LevelChunkSection section = sections[i];
			// An empty section is most of a column underground-to-sky.
			if (section == null || section.hasOnlyAir()) {
				continue;
			}
			// The palette knows what is in the section without walking it. Most sections
			// hold no ore at all, so this skips 4096 reads for the cost of a short list
			// scan - the single biggest saving in here.
			if (!section.maybeHas(ORE_STATE)) {
				continue;
			}
			int baseY = (minSection + i) << 4;

			for (int y = 0; y < 16; y++) {
				for (int z = 0; z < 16; z++) {
					for (int x = 0; x < 16; x++) {
						BlockState state = section.getBlockState(x, y, z);
						if (state.isAir()) {
							continue;
						}
						String kind = OreKeys.keyOf(state.getBlock());
						if (kind == null) {
							continue;
						}
						byKind.computeIfAbsent(kind, k -> new ArrayList<>())
								.add(new BlockPos((cx << 4) + x, baseY + y, (cz << 4) + z));
					}
				}
			}
		}

		cache.put(((long) cx << 32) | (cz & 0xFFFFFFFFL), clustered(byKind, now));
		dirty = true;
	}

	private static ChunkOres clustered(Map<String, List<BlockPos>> byKind, long now) {
		Map<String, List<LocalVein>> veinsByKind = new HashMap<>();
		for (Map.Entry<String, List<BlockPos>> e : byKind.entrySet()) {
			List<LocalVein> out = new ArrayList<>();
			for (List<BlockPos> vein : cluster(e.getValue())) {
				List<BlockPos> border = new ArrayList<>();
				for (BlockPos p : vein) {
					int x = p.getX() & 15, z = p.getZ() & 15;
					if (x == 0 || x == 15 || z == 0 || z == 15) {
						border.add(p);
					}
				}
				out.add(new LocalVein(vein, border));
			}
			veinsByKind.put(e.getKey(), out);
		}
		return new ChunkOres(byKind, veinsByKind, now);
	}

	/** Is this state one of the ores? Used as the palette filter. */
	private static final java.util.function.Predicate<BlockState> ORE_STATE =
			state -> OreKeys.keyOf(state.getBlock()) != null;

	private static final net.minecraft.core.Direction[] SIDES = net.minecraft.core.Direction.values();

	/** Only a shared face connects two ore blocks. */
	static List<List<BlockPos>> cluster(List<BlockPos> all) {
		Set<BlockPos> remaining = new HashSet<>(all);
		List<List<BlockPos>> out = new ArrayList<>();

		for (BlockPos seed : all) {
			if (!remaining.remove(seed)) {
				continue;
			}
			List<BlockPos> vein = new ArrayList<>();
			Deque<BlockPos> queue = new ArrayDeque<>();
			queue.add(seed);
			vein.add(seed);

			while (!queue.isEmpty()) {
				BlockPos p = queue.poll();
				for (var side : SIDES) {
					BlockPos n = p.relative(side);
					if (remaining.remove(n)) {
						vein.add(n);
						queue.add(n);
					}
				}
			}
			out.add(vein);
		}
		return out;
	}

	private record LocalVein(List<BlockPos> blocks, List<BlockPos> border) {}

	/** Bounds are only a distance hint and a fast path for completely solid cuboids. */
	public record Vein(List<BlockPos> blocks, Esp.Outline bounds) {
		public Vein(List<BlockPos> blocks, int argb) {
			this(List.copyOf(blocks), box(blocks, argb));
		}

		public int argb() { return bounds.argb(); }
	}

	private static int root(int[] parent, int i) {
		while (parent[i] != i) {
			parent[i] = parent[parent[i]];
			i = parent[i];
		}
		return i;
	}

	/** Join by actual touching blocks, never by overlapping bounding boxes. */
	private void joinBorders(List<LocalVein> parts, int argb) {
		var owner = new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap();
		owner.defaultReturnValue(-1);
		int[] parent = new int[parts.size()];
		for (int i = 0; i < parts.size(); i++) {
			parent[i] = i;
			for (BlockPos p : parts.get(i).border()) {
				for (var side : net.minecraft.core.Direction.Plane.HORIZONTAL) {
					int other = owner.get(p.relative(side).asLong());
					if (other >= 0) parent[root(parent, other)] = i;
				}
				owner.put(p.asLong(), i);
			}
		}
		Map<Integer, List<BlockPos>> groups = new HashMap<>();
		for (int i = 0; i < parts.size(); i++) {
			groups.computeIfAbsent(root(parent, i), k -> new ArrayList<>()).addAll(parts.get(i).blocks());
		}
		for (var group : groups.values()) veins.add(new Vein(group, argb));
	}

	private static Esp.Outline box(List<BlockPos> vein, int argb) {
		int minX = Integer.MAX_VALUE;
		int minY = Integer.MAX_VALUE;
		int minZ = Integer.MAX_VALUE;
		int maxX = Integer.MIN_VALUE;
		int maxY = Integer.MIN_VALUE;
		int maxZ = Integer.MIN_VALUE;
		for (BlockPos p : vein) {
			minX = Math.min(minX, p.getX());
			minY = Math.min(minY, p.getY());
			minZ = Math.min(minZ, p.getZ());
			maxX = Math.max(maxX, p.getX());
			maxY = Math.max(maxY, p.getY());
			maxZ = Math.max(maxZ, p.getZ());
		}
		// +1 because the max block occupies up to its far face.
		return new Esp.Outline(minX, minY, minZ, maxX + 1, maxY + 1, maxZ + 1, argb);
	}
}
