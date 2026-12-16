package com.corne.mirage.scanner;

import com.corne.mirage.scanner.seed.SeedOres;

/** One predictor per seed and dimension. Only the client thread requests new sweeps. */
public final class OreWorker {
	private final SeedWorld world;
	private final boolean nether;
	volatile SeedOres ores;
	volatile boolean failed;
	private int lastX, lastZ, lastRadius;
	private Thread thread;

	public OreWorker(SeedWorld world, boolean nether) {
		this.world = world;
		this.nether = nether;
	}

	public SeedOres predictions() {
		return ores;
	}

	public Thread request(int cx, int cz, int radius) {
		if (thread != null && (thread.isAlive() || failed
				|| (cx == lastX && cz == lastZ && radius == lastRadius))) {
			return thread;
		}
		lastX = cx;
		lastZ = cz;
		lastRadius = radius;
		// Match seedCheck's stack size for the recursive terrain pipeline.
		thread = new Thread(null, () -> {
			try {
				if (ores == null || ores.chunksDone() > 1024) {
					ores = new SeedOres(nether ? world.nether() : world);
				}
				ores.generateArea(cx, cz, radius);
			} catch (RuntimeException | LinkageError | StackOverflowError problem) {
				failed = true;
				SkybaseClient.LOGGER.error("SeedRay generation failed", problem);
			}
		}, "skybase-seed-ores", 4L << 20);
		thread.setDaemon(true);
		thread.start();
		return thread;
	}
}
