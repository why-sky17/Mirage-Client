package com.corne.mirage.feature;

import com.corne.mirage.scanner.Esp;
import com.corne.mirage.scanner.TrialTracker;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiPredicate;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.item.ItemEntity;

/** Match vanilla ejection events to newly spawned stacks, in either packet order. */
public final class TrialLoot {
	public static final TrialLoot LIVE = new TrialLoot();
	private static final int WINDOW = 8, LIFETIME = 6000;
	private record Drop(BlockPos source, long born, int id, boolean confirmed) {}
	private final Map<UUID, Drop> drops = new HashMap<>();
	private final Map<BlockPos, Long> events = new HashMap<>();
	private ClientLevel level;
	private long now;

	public void tick(ClientLevel next) {
		if (next != level) {
			drops.clear();
			events.clear();
			level = next;
		}
		if (level == null) return;
		now = level.getGameTime();
		expire(now);
		removeMissing((uuid, source) -> {
			// A distant item can leave tracking range even while its chunk is loaded.
			var player = net.minecraft.client.Minecraft.getInstance().player;
			if (player == null || !source.closerToCenterThan(player.position(), 32)
					|| !level.getChunkSource().hasChunk(source.getX() >> 4, source.getZ() >> 4)) return false;
			var e = level.getEntity(drops.get(uuid).id);
			if (e == null || !e.getUUID().equals(uuid)) e = level.getEntity(uuid);
			return e == null || !e.isAlive();
		});
	}

	public void removeMissing(BiPredicate<UUID, BlockPos> missing) {
		drops.entrySet().removeIf(e -> missing.test(e.getKey(), e.getValue().source));
	}

	public void ejected(BlockPos pos) {
		if (level != null) event(pos, now);
	}

	public void arrived(int id, BlockPos pos) {
		if (level != null && level.getEntity(id) instanceof ItemEntity item) {
			// Vanilla ejectReward dispenses upward from the center, one cell above the cage.
			arrival(pos.below(), item.getUUID(), id, now);
		}
	}

	public void arrival(BlockPos source, UUID uuid, int id, long time) {
		Long event = events.get(source);
		drops.putIfAbsent(uuid, new Drop(source, time, id, event != null && Math.abs(time - event) <= WINDOW));
	}

	public void event(BlockPos source, long time) {
		events.put(source.immutable(), time);
		drops.replaceAll((uuid, d) -> !d.confirmed && d.source.equals(source) && Math.abs(time - d.born) <= WINDOW
				? new Drop(source, d.born, d.id, true) : d);
	}

	public void expire(long time) {
		drops.values().removeIf(d -> time - d.born >= LIFETIME ||
				(time - d.born > WINDOW && !d.confirmed));
		events.values().removeIf(t -> time - t > WINDOW);
	}

	public boolean pending(BlockPos source) {
		for (var d : drops.values()) if (d.confirmed && d.source.equals(source)) return true;
		return false;
	}

	public void colour(List<Esp.AabbVolume> marks) {
		for (int i = 0; i < marks.size(); i++) {
			var mark = marks.get(i);
			if (mark.argb() != TrialTracker.SPENT && mark.argb() != TrialTracker.LOOT) continue;
			var pos = BlockPos.containing(mark.box().getCenter());
			if (pending(pos)) marks.set(i, new Esp.AabbVolume(mark.box(), TrialTracker.LOOT));
			else if (mark.argb() == TrialTracker.LOOT) marks.set(i, new Esp.AabbVolume(mark.box(),
					events.containsKey(pos) ? TrialTracker.SPENT : TrialTracker.ACTIVE));
		}
	}
}
