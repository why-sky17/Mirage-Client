package com.corne.mirage.scanner;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Blocks <b>you personally broke</b>, so NEVER TRUST can forget them and nothing else.
 *
 * <h2>The problem this solves</h2>
 *
 * <p>Seed mode is deliberately blind to the present: it reports where ore generated and never
 * adjusts, which is the whole point when a server hides blocks or you are looking past render
 * distance. It has one cost, and the user named it after the first real test - <i>"it is a
 * little struggle to see whats behind blocks and stuff"</i>. You mine out a vein, the tint stays
 * exactly where it was, and now you are peering through your own markers at the thing you were
 * trying to look at.
 *
 * <p>The fix has to be narrow or it destroys the feature. "Drop a marker when the block is gone"
 * would be reaction mode wearing a different hat - it would also drop every vein someone else
 * mined out, every vein a cave removed, and every vein the server is hiding, which is precisely
 * the knowledge seed mode exists to keep. So the rule is the user's own words: <b>remove it only
 * if you manually mined it; if you never touched that block, the tint stays.</b>
 *
 * <h2>Why this is honest and not a backdoor</h2>
 *
 * <p>Nothing is read from the world here. The only input is your own break action, which you
 * performed, and the only effect is to <em>hide</em> something the mod was already drawing. It
 * cannot reveal anything, and seed mode's reach is unchanged - this set only ever subtracts.
 *
 * <h2>Keyed to the seed, and persisted</h2>
 *
 * <p>Kept in {@code config/mirage-mined.json} and stamped with the seed it belongs to. A
 * different seed is a different world and the positions mean nothing in it, so the set is
 * dropped rather than carried over. Persisting is what makes it hold up across a relog: having
 * your own cleared-out veins light up again on the next login is the "it gets confused"
 * complaint coming back by another route.
 */
public final class MinedByMe {

	private static final Logger LOGGER = LoggerFactory.getLogger(SkybaseClient.MOD_ID);

	/**
	 * A ceiling, so a long session cannot grow this without bound. Only ore positions are ever
	 * recorded, so reaching it means breaking two hundred thousand ore blocks by hand - far past
	 * any one world, and the failure is graceful: older marks simply stop being forgotten.
	 */
	private static final int MAX = 200_000;

	/** Writing on every block break would hit the disk mid-swing. */
	private static final long SAVE_EVERY_MS = 10_000L;

	private final LongOpenHashSet mined = new LongOpenHashSet();
	private long seed;
	private boolean dirty;
	private long lastSaveMs;
	private boolean warned;

	private final boolean nether;

	public MinedByMe(boolean nether) {
		this.nether = nether;
	}

	public Path file() {
		return FabricLoader.getInstance().getConfigDir().resolve(
				nether ? "mirage-mined-nether.json" : "mirage-mined.json");
	}

	/** True if you broke this exact block yourself. */
	public boolean has(BlockPos pos) {
		return mined.contains(pos.asLong());
	}

	public int size() {
		return mined.size();
	}

	/**
	 * Remember that you broke this block.
	 *
	 * @return true if this is new, so the caller can clear the marker straight away
	 */
	public boolean record(BlockPos pos) {
		if (mined.size() >= MAX) {
			if (!warned) {
				warned = true;
				LOGGER.warn("Mined-block memory is full at {} positions; older markers will stay",
						MAX);
			}
			return false;
		}
		if (!mined.add(pos.asLong())) {
			return false;
		}
		dirty = true;
		return true;
	}

	/** Forget everything. Used when the seed changes, because the positions no longer mean anything. */
	public void clear() {
		if (!mined.isEmpty()) {
			mined.clear();
			dirty = true;
		}
	}

	public void load(long forSeed) {
		load(file(), forSeed);
	}

	/**
	 * The path is a parameter so this is testable.
	 *
	 * <p>{@link #file()} goes through {@code FabricLoader}, which does not exist in the headless
	 * check - and the seed-keying rule below is exactly the kind that fails silently, by quietly
	 * applying one world's coordinates to another. It needs a test, so it gets a seam.
	 */
	public void load(Path p, long forSeed) {
		this.seed = forSeed;
		dirty = warned = false;
		mined.clear();
		if (!Files.exists(p)) {
			return;
		}
		try {
			JsonElement root = JsonParser.parseString(Files.readString(p, StandardCharsets.UTF_8));
			if (!root.isJsonObject()) {
				return;
			}
			JsonObject o = root.getAsJsonObject();
			// A different world's positions are meaningless here, so they are dropped rather
			// than silently applied to the wrong coordinates.
			if ((o.has("nether") && o.get("nether").getAsBoolean()) != nether
					|| !o.has("seed") || o.get("seed").getAsLong() != forSeed) {
				LOGGER.info("Mined-block memory is for another seed; starting fresh");
				dirty = true;
				return;
			}
			JsonArray arr = o.getAsJsonArray("positions");
			for (JsonElement e : arr) {
				mined.add(e.getAsLong());
			}
			LOGGER.info("Remembered {} blocks you mined yourself", mined.size());
		} catch (Exception bad) {
			LOGGER.warn("Could not read mined-block memory, starting fresh", bad);
			mined.clear();
		}
	}

	/** Write if anything changed and enough time has passed. Safe to call every tick. */
	public void maybeSave(long now) {
		if (!dirty || now - lastSaveMs < SAVE_EVERY_MS) {
			return;
		}
		lastSaveMs = now;
		save();
	}

	public void save() {
		save(file());
	}

	public void save(Path p) {
		if (!dirty) {
			return;
		}
		JsonObject o = new JsonObject();
		o.addProperty("seed", seed);
		o.addProperty("nether", nether);
		JsonArray arr = new JsonArray();
		for (long key : mined) {
			arr.add(key);
		}
		o.add("positions", arr);
		try {
			Files.writeString(p, o.toString(), StandardCharsets.UTF_8);
			dirty = false;
		} catch (IOException e) {
			LOGGER.warn("Could not write mined-block memory", e);
		}
	}
}
