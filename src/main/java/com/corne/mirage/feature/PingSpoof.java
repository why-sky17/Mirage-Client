package com.corne.mirage.feature;

import java.util.ArrayDeque;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

public final class PingSpoof {
	private PingSpoof() {}

	/** Client-thread FIFO owned by one play listener. A shorter delay cannot overtake an older reply. */
	public static final class Replies<T> {
		private record Pending<T>(T packet, long due) {}
		private final ArrayDeque<Pending<T>> queue = new ArrayDeque<>();

		public void add(T packet, long now, int delayMs) {
			queue.addLast(new Pending<>(packet, now + delayMs));
		}

		public void drain(long now, boolean enabled, Consumer<T> send) {
			while (!queue.isEmpty() && (!enabled || queue.getFirst().due() <= now)) {
				send.accept(queue.removeFirst().packet());
			}
		}
	}

	/** Preserve vanilla readiness even if the module is disabled while a reply is pending. */
	public static BooleanSupplier defer(BooleanSupplier ready, BooleanSupplier active, LongSupplier clock, int delayMs) {
		long due = clock.getAsLong() + delayMs;
		return () -> ready.getAsBoolean() && (clock.getAsLong() >= due || !active.getAsBoolean());
	}
}
