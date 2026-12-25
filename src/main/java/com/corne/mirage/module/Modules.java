package com.corne.mirage.module;

import java.util.ArrayList;
import java.util.List;

/**
 * The module registry. Every module is declared here once; the GUI, the HUD arraylist, the config and the
 * mixins all read these instances.
 *
 * <h2>What is gated vs. free</h2>
 * The <b>combat</b> and <b>through-wall render</b> modules are {@code gated=true}: they obey the safety gate
 * and do nothing on a blacklisted server. The <b>cosmetic / QoL</b> modules
 * (FullBright, Sprint, Watermark, ArrayList) are {@code gated=false} — they are harmless and
 * send no packets, so they run anywhere.
 *
 * <h2>Scope</h2>
 * The combat helpers (TriggerBot, ShieldBreaker, AimAssist) are gated so they only ever run on the user's own
 * SMP + singleplayer — the whole client is scoped to looking the part for a scripted video there, never to a
 * competitive edge. There is deliberately no full Killaura / autonomous combat bot: you still throw every hit.
 */
public final class Modules {

	// --- Combat (gated; server-side detectable, so each carries an AC-risk note and conservative defaults)
	public static final Module REACH = new Module("reach", "Reach", Category.COMBAT, true,
			"Detectable. Default ~3.5 blocks stays under most basic ACs; capped at 4.0, past which the server rejects hits and flags.", false);
	public static final Module HITBOX = new Module("hitbox", "Hitboxes", Category.COMBAT, true,
			"Detectable. Only a tiny inflation is safe; hitting beside the model looks like a miss to the server.", false);
	public static final Module VELOCITY = new Module("velocity", "Velocity", Category.COMBAT, true,
			"Detectable. Taking 0 knockback is an obvious flag — keep the reduction partial and the jitter on.", false);
	public static final Module TRIGGERBOT = new Module("triggerbot", "TriggerBot", Category.COMBAT, true,
			"Detectable. Only swings when your crosshair is already on a target and your attack is charged — no aim help.", false);
	// Swap before vanilla synchronizes the selected slot for this attack.
	public static final Module SHIELDBREAKER = new Module("shieldbreaker", "ShieldBreaker", Category.COMBAT, true,
			"Attack a player facing you with a raised shield while holding a sword. Swaps to a hotbar axe for the chosen duration, then restores your sword unless you change slots.", false);
	public static final Module BREACH_SWAP = new Module("breachswap", "BreachSwap", Category.COMBAT, true,
			"Attack with a sword to use a Breach mace from your hotbar, inventory or offhand (needs a free hotbar slot if stored) for the hit, then return to your sword. ShieldBreaker takes priority.", false);
	// AimAssist: a soft pull toward an engaged target inside the FOV cone, by a
	// configurable fraction per tick. Never a hard lock — you keep aiming; it just smooths. Strength/FOV in the box.
	public static final Module AIMASSIST = new Module("aimassist", "AimAssist", Category.COMBAT, true,
			"Gently tracks visible targets for 20 seconds after you attack. Works with a stationary mouse. Keeps your pitch steady when aimed at the body.", false);

	public static final Module WTAP = new Module("wtap", "WTap", Category.COMBAT, true,
			"Releases forward for the selected number of ticks after a confirmed sprint hit.", false);
	public static final Module AUTO_CRYSTAL = new Module("autocrystal", "AutoCrystal", Category.AUTO_COMBAT, true, null, false);
	public static final Module AUTO_ANCHOR = new Module("autoanchor", "AutoAnchor", Category.AUTO_COMBAT, true, null, false);
	public static final Module AUTO_XBOW = new Module("autoxbow", "AutoXbow", Category.AUTO_COMBAT, true, null, false);
	public static final Module AUTO_CART = new Module("autocart", "AutoCart", Category.AUTO_COMBAT, true, null, false);
	public static final Module AUTO_HITWEB = new Module("autohitweb", "AutoHitweb", Category.AUTO_COMBAT, true, null, false);
	public static final Module AUTO_DRAIN = new Module("autodrain", "AutoDrain", Category.AUTO_COMBAT, true, null, false);
	public static final Module AUTO_TOTEM = new Module("autototem", "AutoTotem", Category.AUTO_COMBAT, true,
			"Swaps a totem into your offhand at low health.", false);

	// --- Render (gated; but client-only, so no anticheat can see them — these do the visual heavy lifting)
	public static final Module CHAMS = new Module("chams", "Chams", Category.RENDER, true, null, false);
	public static final Module ESP = new Module("esp", "Hitbox ESP", Category.RENDER, true, null, false);
	public static final Module TRACERS = new Module("tracers", "Tracers", Category.RENDER, true, null, false);
	public static final Module TRIAL = new Module("trial", "TRIAL", Category.RENDER, true, null, false);
	// Reveals invisible players (players only) as a fixed white 80%-opacity gizmo fill — no slider.
	public static final Module ANTIINVIS = new Module("antiinvis", "AntiInvis", Category.RENDER, true, null, false);
	// Freecam detaches the rendering camera (WASD + jump/sneak) while the player stays frozen — camera-only, F5-like,
	// invisible to the server (CameraMixin + KeyboardInputMixin). Gated like the other visual cheats.
	public static final Module FREECAM = new Module("freecam", "Freecam", Category.RENDER, true, null, false);

	// --- Render / visual (free: harmless, run anywhere, send no packets — pure client-side camera/light tweaks)
	// FullBright clears the lightmap to white (LightmapBrightnessMixin) — never touches Options, so nothing persists.
	public static final Module FULLBRIGHT = new Module("fullbright", "FullBright", Category.RENDER, false, null, false);
	// NoHurtCam / NoBob cancel the vanilla hurt-tilt and walk-sway (GameRendererMixin) — view maths only.
	public static final Module NOHURTCAM = new Module("nohurtcam", "NoHurtCam", Category.RENDER, false, null, false);
	public static final Module NOBOB = new Module("nobob", "NoBob", Category.RENDER, false, null, false);

	// --- Misc (free)
	public static final Module SPRINT = new Module("sprint", "Autosprint", Category.PLAYER, false, null, false);
	public static final Module HIT_EFFECTS = new Module("hiteffects", "HitEffects", Category.MISC, false, null, false);
	public static final Module KILL_EFFECTS = new Module("killeffects", "KillEffects", Category.MISC, false, null, false);

	// --- WORLD
	public static final Module BLOCK_ESP = new Module("blockesp", "Block ESP", Category.WORLD, true, null, false);
	public static final Module ENTITY_ESP = new Module("entityesp", "Entity ESP", Category.WORLD, true, null, false);
	public static final Module SEEDRAY = new Module("seedray", "SeedRay", Category.WORLD, true, null, false);
	public static final Module STRUCTURES = new Module("structures", "Structures", Category.WORLD, true, null, false);
	// --- Misc
	public static final Module PINGSPOOF = new Module("pingspoof", "Ping Spoof", Category.MISC, true,
			"Delays keep-alive and transaction replies. Can affect server sync or cause flags.", false);
	public static final Module WATERMARK = new Module("watermark", "Watermark", Category.MISC, false, null, true);
	public static final Module ARRAYLIST = new Module("arraylist", "ArrayList", Category.MISC, false, null, true);
    public static final Module HP_POT = new Module("hppot","HPPot",Category.PLAYER,true,
            "Load healing splash potions once. Right click for slots, throw mode and key.",false);
    public static final Module BUFF_POT = new Module("buffpot","BuffPot",Category.PLAYER,true,
            "Throw your selected splash buffs once. Right click to assign slots and a key.",false);
    public static boolean potionAction(Module m){return m==HP_POT || m==BUFF_POT;}
    public static final Module VILLAGER = new Module("villagercyclestop","TradingBot",Category.PLAYER,true,
            "Watch trades. Right click to choose a target or start a nearby librarian cycle.",false);
	public static final Module AUTO_EAT = new Module("autoeat", "AutoEat", Category.PLAYER, true,
			"Eat regular food from your hotbar or inventory at the chosen hunger level. Skips golden apples and special foods.", false);
	public static final Module AUTO_RECONNECT = new Module("autoreconnect", "AutoReconnect", Category.PLAYER, false,
			"Retry once after a server kick. Leave the disconnect screen to cancel. Manual logouts and AutoLog never trigger a retry.", false);
	// Logout Spots: marks where OTHER players disconnect with a two-line nameplate at their last position (handled by
	// LogoutSpots + RenderCheats). Never touches the local player — the old "Logout" action wrongly self-disconnected.
	public static final Module AUTO_LOG = new Module("autolog", "AutoLog", Category.PLAYER, true,
			"Disconnect at low health or after your last totem pops. Red hearts only. Pauses AutoReconnect until you rejoin manually. AutoLog turns off.", false);
	public static final Module LOGOUT = new Module("logout", "Logout Spots", Category.PLAYER, false, null, false);
	// Theme: not a real toggle — its row opens a settings box with a hex field that sets the one theme colour every
	// themed colour derives from (tracer/esp/chams + GUI accents). Clicking its row opens the box (see ClickGuiScreen).
	public static final Module THEME = new Module("theme", "Theme", Category.MISC, false, null, false);

	public static final Module SAFE = new Module("safe", "SAFE", Category.MISC, false, null, false);
	public static final Module SHIELD_BAR = new Module("shieldbar", "ShieldBar", Category.RENDER, false, null, false);
	public static final Module ARMOR_ALERT = new Module("armoralert", "ArmorAlert", Category.RENDER, false, null, false);

	// SAFE is a preference preset. Allowed actions may still be visible to a server.
	private static final List<Module> SAFE_LOCKS = List.of(REACH, HITBOX, VELOCITY, PINGSPOOF, TRIGGERBOT);

	public static boolean locked(Module m) {
		return SAFE.enabled && SAFE_LOCKS.contains(m);
	}

	public static void enforceSafe() {
		if (SAFE.enabled) for (Module m : ALL) if (locked(m)) m.enabled = false;
	}

	public static boolean toggle(Module m) {
		if (locked(m) || potionAction(m)) return false;
		m.enabled = !m.enabled;
		if (m == SAFE) enforceSafe();
		return true;
	}

	public static final List<Module> ALL = List.of(
			REACH, HITBOX, VELOCITY, TRIGGERBOT, SHIELDBREAKER, BREACH_SWAP, AIMASSIST, WTAP,
			AUTO_CRYSTAL, AUTO_ANCHOR, AUTO_TOTEM, AUTO_XBOW, AUTO_CART, AUTO_HITWEB, AUTO_DRAIN,
			CHAMS, ESP, TRACERS, TRIAL, ANTIINVIS, FREECAM,
			FULLBRIGHT, NOHURTCAM, NOBOB, SHIELD_BAR, ARMOR_ALERT,
			SAFE, SPRINT, HIT_EFFECTS, KILL_EFFECTS,
			SEEDRAY, STRUCTURES, BLOCK_ESP, ENTITY_ESP, WATERMARK, ARRAYLIST, VILLAGER, HP_POT, BUFF_POT, AUTO_EAT, AUTO_LOG, AUTO_RECONNECT, LOGOUT, PINGSPOOF, THEME);

	public static void disableAll() {
		for (Module m : ALL) {
			if (m != SAFE) m.enabled = false;
			m.keyWasDown = true; // require release before another quick toggle
		}
	}

	private Modules() {
	}

	public static Module byId(String id) {
		for (Module m : ALL) {
			if (m.id.equals(id)) {
				return m;
			}
		}
		return null;
	}

	public static List<Module> inCategory(Category c) {
		List<Module> out = new ArrayList<>();
		for (Module m : ALL) {
			if (m.category == c) {
				out.add(m);
			}
		}
		return out;
	}
}
