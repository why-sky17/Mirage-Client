package com.corne.mirage.scanner;

import com.corne.mirage.Mirage;
import com.corne.mirage.MirageConfig;
import com.corne.mirage.module.Modules;
import com.corne.mirage.scanner.seed.OreKeys;
import com.corne.mirage.scanner.seed.SeedOres;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/** Mirage lifecycle adapter. The build inserts the marked sections from SkybaseClient.java. */
public final class SkybaseClient {
	public static final String MOD_ID = Mirage.MOD_ID;
	public static final org.slf4j.Logger LOGGER = Mirage.LOG;
	private static final int STRUCTURE_DRAW_RANGE = 1024;
	private static final SkybaseConfig config = new SkybaseConfig();
	private static final StructureFinder structureFinder = new StructureFinder(config);
	private static final OreScan oreScan = new OreScan(config);
	private static LavaWarning lavaWarning;
	private static MinedByMe mined;
	private static Level oreLevel, structureLevel;
	private static OreWorker worker;
	private static Thread generation;
	private static SeedWorld seedWorld;
	private static Long currentSeed;

	public static SkybaseConfig config() { return config; }
	public static StructureFinder structures() { return structureFinder; }

	private static String drill = "";

	public static void practiceMine(String id) {
		if (drill.equals(id)) return;
		// Flush the old scope before changing storage policy. Restored veins need a fresh scan.
		resetOres();
		drill = id;
	}

	public static OreScan ores() {
		return oreScan;
	}

	public static MinedByMe minedByMe() {
		return mined;
	}

	public static SeedOres seedOres() {
		return worker == null ? null : worker.ores;
	}

	public static boolean seedModeActive() {
		return config != null && config.seedRayNeverTrust() && config.hasSeed()
				&& oreLevel != null && (oreLevel.dimension() == Level.OVERWORLD
				|| oreLevel.dimension() == Level.NETHER);
	}

	public static boolean predicting() {
		return generation != null && generation.isAlive();
	}

	public static String oreSource() {
		if (!seedModeActive()) {
			return !config.seedRayNeverTrust() ? "Live chunks"
					: !config.hasSeed() ? "Live chunks (no seed)" : "Live chunks (unsupported dimension)";
		}
		if (seedWorld.failed() || (worker != null && worker.failed)) {
			return "Prediction failed - see log";
		}
		String where = oreLevel.dimension() == Level.NETHER ? "Nether" : "Overworld";
		return where + (worker == null ? " - waiting" : predicting() ? " - predicting" : " - seed");
	}

	public static void onPlayerBrokeBlock(BlockPos pos, BlockState before) {
		if (oreLevel == null || oreLevel != Minecraft.getInstance().level) {
			return;
		}
		boolean predicted = seedOres() != null && seedOres().predictsOreAt(pos);
		if (mined != null && (predicted || OreKeys.keyOf(before.getBlock()) != null)) {
			mined.record(pos);
		}
		if (!seedModeActive() || predicted) {
			oreScan.invalidate(pos.getX() >> 4, pos.getZ() >> 4);
		}
	}

	private static void stopPrediction() {
		if (worker != null && predicting()) {
			generation.interrupt();
		}
		worker = null; // late writes belong only to the detached worker
	}

	private static void resetOres() {
		stopPrediction();
		if (oreScan != null) {
			oreScan.clear();
		}
		if (mined != null) {
			if (drill.isEmpty()) mined.save();
			mined = null;
		}
		oreLevel = null;
	}

	private static void tickOres(Minecraft mc) {
		if (oreLevel != mc.level) {
			resetOres();
			oreLevel = mc.level;
		}
		if (mc.level == null || mc.player == null) {
			return;
		}
		boolean nether = mc.level.dimension() == Level.NETHER;
		if (oreScan.enabled() && mined == null && config.hasSeed()
				&& (nether || mc.level.dimension() == Level.OVERWORLD)) {
			mined = new MinedByMe(nether);
			if (drill.isEmpty()) mined.load(config.seed());
		}
		if (mined != null) {
			if (drill.isEmpty()) mined.maybeSave(System.currentTimeMillis());
		}
		if (!oreScan.enabled() || !seedModeActive()) {
			stopPrediction();
		} else if (seedWorld != null && seedWorld.ready() && !predicting()) {
			int cx = mc.player.blockPosition().getX() >> 4;
			int cz = mc.player.blockPosition().getZ() >> 4;
			int radius = config.seedRayRadiusChunks();
			if (worker == null) {
				worker = new OreWorker(seedWorld, nether);
			}
			generation = worker.request(cx, cz, radius);
		}
		oreScan.maybeScan(mc);
	}

	public static void reset() {
		resetOres();
		structureFinder.clear();
		structureLevel = null;
		seedWorld = null;
		currentSeed = null;
		lavaWarning = null;
	}

	public static void tick(Minecraft client) {
		boolean trial = Mirage.active(Modules.TRIAL);
		boolean classify = (Mirage.active(Modules.AIMASSIST) && MirageConfig.aimTargets.needsTrialTracking())
				|| (Mirage.active(Modules.CHAMS) && MirageConfig.chamsTargets.needsTrialTracking())
				|| (Mirage.active(Modules.ESP) && MirageConfig.espTargets.needsTrialTracking())
				|| (Mirage.active(Modules.HITBOX) && MirageConfig.hitboxTargets.needsTrialTracking())
				|| (Mirage.active(Modules.TRACERS) && MirageConfig.tracerTargets.needsTrialTracking());
		boolean spawners = trial && MirageConfig.trialSpawners;
		boolean mobs = trial && MirageConfig.trialMobs;
		boolean normalVaults = trial && MirageConfig.trialNormalVaults;
		boolean ominousVaults = trial && MirageConfig.trialOminousVaults;
		com.corne.mirage.feature.TrialLoot.LIVE.tick(trial && MirageConfig.trialAlerts ? client.level : null);
		updateScanners(client, spawners || normalVaults || ominousVaults);
		TrialTracker.seed(seedWorld, config);
		// Mirage draws posed models and green reward markers instead of boxes and actionbar coordinates.
		TrialTracker.tick(client, spawners, false, normalVaults, ominousVaults, false, classify || mobs);
	}

	private static void updateScanners(Minecraft client, boolean trial) {
		var mc = client;
		boolean supported = mc.level != null && mc.player != null && config.hasSeed()
				&& (mc.level.dimension() == Level.OVERWORLD || mc.level.dimension() == Level.NETHER);
		boolean ores = supported && Mirage.active(Modules.SEEDRAY);
		boolean structures = supported && Mirage.active(Modules.STRUCTURES);
		if (ores != oreScan.enabled()) oreScan.toggle();
		if (structures != structureFinder.enabled()) structureFinder.toggle();
		boolean trialSeed = supported && trial && mc.level.dimension() == Level.OVERWORLD;
		if (!ores && !structures && !trialSeed) {
			if (currentSeed != null) reset();
			return;
		}
		if (!java.util.Objects.equals(currentSeed, config.worldSeed)) {
			reset();
			currentSeed = config.worldSeed;
			seedWorld = new SeedWorld(currentSeed);
			seedWorld.warmUp();
		}
		tickOres(mc);
		if (structureLevel != mc.level) {
			structureFinder.clear();
			structureLevel = mc.level;
		}
		if (structureFinder.enabled() && mc.player != null && seedWorld != null
				&& (mc.level.dimension() == Level.OVERWORLD || mc.level.dimension() == Level.NETHER)) {
			structureFinder.maybeScan(seedWorld, mc.player.blockPosition(), mc.level.dimension() == Level.NETHER);
		}

		lavaWarning = null;
			if (oreScan.enabled() && config.lavaWarning() && client.level.dimension() == Level.NETHER) {
				SeedOres seed = seedModeActive() ? seedOres() : null;
				LavaWarning.showPockets(client, seed);
				lavaWarning = LavaWarning.detect(client, seed);
				if (lavaWarning != null) lavaWarning.mark();
			}
			if (oreScan.enabled()) {
				OreTint.submit(oreScan.marks(), oreScan.veins());
			}
		net.minecraft.world.entity.player.Player me = client.player;
			if (structureFinder.enabled() && me != null) {
				Esp.submitStructures(structureFinder.outlines(me.blockPosition(), STRUCTURE_DRAW_RANGE));
			}
	}

	public static void hud(GuiGraphicsExtractor graphics, Minecraft mc) {
		if (lavaWarning != null && mc.level != null && mc.player != null && oreScan.enabled()
				&& Mirage.active(Modules.SEEDRAY) && config.lavaWarning()) lavaWarning.render(graphics, mc);
	}
}
