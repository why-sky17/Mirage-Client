package com.corne.mirage.feature;

final class CombatAngles {
	private CombatAngles() {}

	// Ease increases in pull. Never carry momentum past the requested angle or across a reversal.
	static double ease(double previous, double requested) {
		if (previous * requested <= 0) previous = 0;
		if (Math.abs(requested) <= Math.abs(previous)) return requested;
		return previous + (requested - previous) * 0.5;
	}

	// Render only the completed fraction of this tick's adjustment. Manual input stays immediate.
	static float viewAngle(float current, float adjustment, float partial) {
		return current - adjustment * (1f - Math.clamp(partial, 0f, 1f));
	}

	static double pitchDelta(double pitch, double top, double bottom) {
		return Math.clamp(pitch, top, bottom) - pitch;
	}

	static boolean facesAttacker(double lookX, double lookZ, double dx, double dz) {
		return lookX * dx + lookZ * dz > 0;
	}
}
