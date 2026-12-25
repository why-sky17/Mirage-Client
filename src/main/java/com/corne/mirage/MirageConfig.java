package com.corne.mirage;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;

import com.corne.mirage.module.Module;
import com.corne.mirage.module.Modules;
import com.corne.mirage.scanner.SkybaseClient;

/**
 * {@code config/mirage.properties}: the allowlist (the user's own SMP addresses), which modules are enabled,
 * and the handful of tunables for the detectable combat modules. The blacklist is NOT here — it is a hardcoded
 * constant in {@link Gate} and cannot be edited.
 *
 * <p>Defaults are deliberately conservative, so that a careless first use of a combat module does not light up
 * a basic anticheat: a small reach bump, only a partial knockback reduction, jitter on, a tiny hitbox inflation.
 */
public final class MirageConfig {

	// --- Reach: extra blocks added to the ~3.0 vanilla entity reach. 0.5 => ~3.5, which most basic ACs allow.
	// Capped at +1.0 so total reach never exceeds 4.0 blocks (past ~4 the server rejects hits and flags).
	public static final double DEFAULT_REACH_EXTRA = 0.5, MIN_REACH_EXTRA = 0.0, MAX_REACH_EXTRA = 1.0;
	public static volatile double reachExtra = DEFAULT_REACH_EXTRA;

	// --- Velocity: percent of incoming knockback KEPT. 100 = normal, 0 = fully cancelled.
	// Defaults keep most of it (a small reduction) because taking no knockback is the obvious tell.
	public static final int DEFAULT_VEL_H = 80, DEFAULT_VEL_V = 90, MIN_VEL = 0, MAX_VEL = 100;
	public static volatile int velHorizontal = DEFAULT_VEL_H;
	public static volatile int velVertical = DEFAULT_VEL_V;
	/** Randomize the kept fraction by a few percent per hit, so it is never a flat constant ratio. */
	public static volatile boolean velGround = true;
	public static volatile boolean velAir = true;
	public static volatile boolean velSkipLiquid = false;
	public static volatile boolean velSkipSneak = false;
	public static volatile boolean triggerWeapon = false;
	public static volatile boolean triggerHold = false;
	public static volatile boolean triggerAllies = false;
	public static volatile boolean triggerShield = false;
	public static volatile boolean triggerInvis = false;
	public static volatile boolean tapWeapon = false;
	public static volatile boolean tapGround = false;
	public static volatile boolean tapAllies = false;
	public static volatile boolean aimWeapon = false;
	public static volatile boolean aimAllies = false;
	public static volatile boolean aimHold = false;
	public static volatile int tapTicks = 1, triggerRange = 0;
	public static volatile boolean velJitter = true;

	// Per-side expansion relative to a standing 0.6 x 1.8 player, retaining prior config units.
	public static final double DEFAULT_HITBOX = 0.10, MIN_HITBOX = 0.0, MAX_HITBOX = 0.9;
	public static volatile double hitboxExtra = DEFAULT_HITBOX;

	// --- AimAssist: a soft pull toward a recently engaged target inside the FOV cone.
	// strength = fraction of the remaining angle closed per tick (low = gentle, never a lock).
	public static final double DEFAULT_AIM_STRENGTH = 0.25, MIN_AIM_STRENGTH = 0.05, MAX_AIM_STRENGTH = 0.9;
	public static volatile double aimStrength = DEFAULT_AIM_STRENGTH;
	// fov = how many degrees off-centre a target may be and still be assisted (tight = reads as hand-aim).
	public static final double DEFAULT_AIM_FOV = 30.0, MIN_AIM_FOV = 5.0, MAX_AIM_FOV = 90.0;
	public static volatile double aimFov = DEFAULT_AIM_FOV;
	// range = how far out (blocks) a target is still assisted.
	public static final double DEFAULT_AIM_RANGE = 4.5, MIN_AIM_RANGE = 3.0, MAX_AIM_RANGE = 6.0;
	public static volatile int freecamTenths=10;
	public static volatile double aimRange = DEFAULT_AIM_RANGE;
	public static final int SWAP_STEP_MS = 5, DEFAULT_HOLD_MS = 100, MAX_HOLD_MS = 500;
	public static int axeHoldMs = DEFAULT_HOLD_MS, maceHoldMs = DEFAULT_HOLD_MS;

	public static int holdMs(double millis) {
		return (int) Math.round(clampD(millis, 0, MAX_HOLD_MS) / SWAP_STEP_MS) * SWAP_STEP_MS;
	}

	public static final int DEFAULT_PING_MS = 150, MIN_PING_MS = 1, MAX_PING_MS = 1000;
	public static volatile int pingDelayMs = DEFAULT_PING_MS;
	public static final int DEFAULT_TOTEM_HEARTS = 5;
	public static final int DEFAULT_EAT_AT = 14, DEFAULT_RECONNECT_SECONDS = 5;
    public record TradeGoal(String id,int level,int price,boolean exact,boolean completed){
        public TradeGoal(String id,int level,int price,boolean exact){this(id,level,price,exact,false);}
        public TradeGoal checked(boolean value){return new TradeGoal(id,level,price,exact,value);}
        public boolean accepts(int cost){return cost>0 && (exact?cost==price:cost<=price);}
    }
    public static final int DEFAULT_TRADE_PRICE=21;
    public static final java.util.List<TradeGoal> BOOK_PRESET=java.util.List.of(
        new TradeGoal("enchant:minecraft:feather_falling",4,DEFAULT_TRADE_PRICE,false),
        new TradeGoal("enchant:minecraft:sharpness",5,DEFAULT_TRADE_PRICE,false),
        new TradeGoal("enchant:minecraft:protection",4,DEFAULT_TRADE_PRICE,false));
    public static java.util.List<TradeGoal> tradeGoals=BOOK_PRESET;
    public record TradePreset(String name,java.util.List<TradeGoal> goals,boolean auto,boolean noFocus,boolean autoDelete,int icon){
        public TradePreset { goals=java.util.List.copyOf(goals); }
    }
    private static final TradePreset DEFAULT_BOOKS=new TradePreset("Three books",BOOK_PRESET,false,false,false,0);
    public static final java.util.List<TradePreset> tradePresets=new java.util.ArrayList<>(java.util.List.of(DEFAULT_BOOKS));
    private static java.util.List<TradeGoal> readGoals(Properties p,String prefix){
        var goals=new java.util.ArrayList<TradeGoal>();
        for(int i=0;i<5;i++){
            String suffix=i==0?"":""+i;
            String id=p.getProperty(prefix+"tradeTarget"+suffix,"");
            if(id.matches("(item|enchant):[a-z0-9_.-]+:[a-z0-9_./-]+"))
                goals.add(new TradeGoal(id,clampI(intt(p,prefix+"tradeLevel"+suffix,1),1,255),
                        clampI(intt(p,prefix+"tradePrice"+suffix,DEFAULT_TRADE_PRICE),1,64),bool(p,prefix+"tradeExact"+suffix,false),bool(p,prefix+"completed"+suffix,false)));
        }
        return goals;
    }
    private static void writeGoals(Writer w,String prefix,java.util.List<TradeGoal> goals)throws IOException{
        for(int i=0;i<goals.size();i++){
            String suffix=i==0?"":""+i;
            TradeGoal goal=goals.get(i);
            w.write(prefix+"tradeTarget"+suffix+"="+goal.id()+"\n"+prefix+"tradeLevel"+suffix+"="+goal.level()+"\n");
            w.write(prefix+"completed"+suffix+"="+goal.completed()+"\n");
            w.write(prefix+"tradePrice"+suffix+"="+goal.price()+"\n"+prefix+"tradeExact"+suffix+"="+goal.exact()+"\n");
        }
    }
    public static final com.corne.mirage.feature.PotPlan pots=new com.corne.mirage.feature.PotPlan();
    public static boolean tradeAuto,tradeNoFocus,tradeAutoDelete;
    public static int activeTradePreset=-1;
    public static boolean pendingTrades(){return tradeGoals.stream().anyMatch(g->!g.completed());}
    public static void markTrade(TradeGoal goal,boolean completed){
        var updated=goal.checked(completed);
        tradeGoals=tradeGoals.stream().map(g->g.equals(goal)?updated:g).toList();
        if(activeTradePreset<0 || activeTradePreset>=tradePresets.size())return;
        var preset=tradePresets.get(activeTradePreset);
        var entries=preset.goals().stream().map(g->g.checked(false).equals(goal.checked(false))?updated:g).toList();
        tradePresets.set(activeTradePreset,new TradePreset(preset.name(),entries,preset.auto(),preset.noFocus(),preset.autoDelete(),preset.icon()));
    }

	public static int eatAt = DEFAULT_EAT_AT, reconnectSeconds = DEFAULT_RECONNECT_SECONDS;
	public static final int DEFAULT_LOG_HP = 6;
	public static int logHp = DEFAULT_LOG_HP;
	public static boolean anchorTotem = true;
	public static boolean anchorReturn = true;
	public static boolean reachCombo = false;
	public static boolean reachSprint = false;
	public static boolean hbInvisible = false;
	public static boolean hbWeapon = false;
    public enum AutoSpeed {
        ANCHOR, CRYSTAL, CART, XBOW, WEB, DRAIN, TOTEM;
        private volatile int percent=100;
        public double multiplier(){return percent/100d;}
        public void set(double value){percent=5*Math.clamp(Math.round(value*20),5,60);}
        public int duration(int units){return units<=0?0:Math.max(1,(int)Math.round(units/multiplier()));}
        public int timeout(int ticks){return Math.max(ticks,duration(ticks));}
        String key(){return "speed."+name();}
    }
	public static volatile int anchorDelay = 2;
	public static volatile int crystalDelay = 2;
	public static volatile int crystalMargin = 1;
	public static volatile int webCooldown = 30;
	public static volatile int drainCooldown = 12;
	public static volatile int xbowDelay = 2;
	public static volatile int cartLead = 12;
    public static volatile boolean cartRestock, xbowRestock, cartCancelDeadly=true;
    public static volatile boolean cartBlastProt, xbowBlastProt, cartAutodrawMin;
	public static volatile double blockExtra = 0;
	public static volatile double hbDistance = 0;
	public static volatile double hbHeight = 0.1;
	public static int blockRange=0; // chunks, zero follows render distance
	public static final EspStyles blockEsp=new EspStyles("block");
    public static final EspStyles entityEsp=new EspStyles("entity");
	public static boolean anchorSafe = true;
	public static boolean logLastTotem = true;
	public static volatile int totemHearts = DEFAULT_TOTEM_HEARTS;
	public enum TotemMode {
		INSTANT("Instant"), FAST("Fast"), MANUAL("Manual");
		public final String label;
		TotemMode(String label) { this.label = label; }
		public TotemMode next() { return values()[(ordinal() + 1) % values().length]; }
	}
	public static volatile TotemMode totemMode = TotemMode.INSTANT;

	// --- Theme colour (24-bit RGB). ONE hex drives every themed colour: the render colours below and the GUI
	// accents (gui.ClickGuiScreen). Editable in-game (MISC → Theme) or here. Default: Mirage purple.
	public static final int DEFAULT_THEME = 0xB46BFF;
	public static volatile boolean anarchy;
	public static volatile boolean clickSounds=true;
	public static volatile int themeColor = DEFAULT_THEME;

	// --- Render colours (ARGB), DERIVED from themeColor by applyTheme(): Hitbox ESP outlines boxes. WORLD highlights models and
	// selected blocks, tracers draw a line. Don't set these directly — set themeColor and call applyTheme().
	public static volatile int espColor = 0xFF000000 | DEFAULT_THEME;
	public static volatile int tracerColor = 0xFF000000 | DEFAULT_THEME;

	/** Recompute every derived render colour from {@link #themeColor}. Call after changing themeColor. */
	public static void applyTheme() {
		int rgb = themeColor & 0xFFFFFF;
		espColor = 0xFF000000 | rgb;   // solid box / hitbox
		tracerColor = 0xFF000000 | rgb; // solid line
	}

	public static volatile boolean trialSpawners = true, trialMobs = true, trialAlerts = true;
	public static volatile boolean trialNormalVaults = true, trialOminousVaults = true;

	/** Each module has an independent selection. Defaults to players only. */
	public static final class TargetMask {
		public volatile boolean players, mobs, other, trial;

		/** A tagged trial spawn never falls through to the ordinary mobs switch. */
		public boolean includesMob(boolean trialSpawn) {
			return trialSpawn ? trial : mobs;
		}

		public boolean needsTrialTracking() {
			// Ordinary mobs alone must still exclude tracked trial spawns.
			return mobs || trial;
		}

		TargetMask(boolean players, boolean mobs, boolean other) {
			this.players = players;
			this.mobs = mobs;
			this.other = other;
		}
	}

	public static final TargetMask chamsTargets = new TargetMask(true, false, false);
	public static final TargetMask tracerTargets = new TargetMask(true, false, false);
	private static TargetMask livingTargets(){
		var mask=new TargetMask(true,true,true);
		mask.trial=true;
		return mask;
	}
	public static final TargetMask triggerTargets=livingTargets(),tapTargets=livingTargets();
	public static final TargetMask aimTargets = new TargetMask(true, false, false);
	public static final TargetMask hitboxTargets = new TargetMask(true, false, false);

	/** The target mask for a module, or null if it has none. */
	public static TargetMask targetsFor(Module m) {
		if (m == Modules.TRIGGERBOT) return triggerTargets;
		if (m == Modules.WTAP) return tapTargets;
		if (m == Modules.AIMASSIST) return aimTargets;
		if (m == Modules.CHAMS) {
			return chamsTargets;
		}
		if (m == Modules.TRACERS) {
			return tracerTargets;
		}
		if (m == Modules.HITBOX) {
			return hitboxTargets;
		}
		return null;
	}

	private static Path file;
	public static final Set<String> blocks = new LinkedHashSet<>(), entities = new LinkedHashSet<>();

	private static void selections(Properties p, String key, Set<String> ids) {
		for (String id : p.getProperty(key, "").split(",")) if (!id.isBlank()) ids.add(id.trim());
	}

	static Path profiles() { return file.resolveSibling("mirage-configs"); }

	public static void reset() {
		Layout.reset();
		blocks.clear(); entities.clear();
		SkybaseClient.config().load(new Properties());
		reachExtra = DEFAULT_REACH_EXTRA;
		velHorizontal = DEFAULT_VEL_H;
		velVertical = DEFAULT_VEL_V;
		velGround = true;
		velAir = true;
		velSkipLiquid = false;
		velSkipSneak = false;
		triggerWeapon = false;
		triggerHold = false;
		triggerAllies = false;
		triggerShield = false;
		triggerInvis = false;
		tapWeapon = false;
		tapGround = false;
		tapAllies = false;
		aimWeapon = false;
		aimAllies = false;
		aimHold = false;
		tapTicks = 1;
		triggerRange = 0;
		velJitter = true;
		hitboxExtra = DEFAULT_HITBOX;
		aimStrength = DEFAULT_AIM_STRENGTH;
		aimFov = DEFAULT_AIM_FOV;
		aimRange = DEFAULT_AIM_RANGE;
		freecamTenths=10;
		axeHoldMs = maceHoldMs = DEFAULT_HOLD_MS;
		pingDelayMs = DEFAULT_PING_MS;
        tradePresets.clear();tradePresets.add(DEFAULT_BOOKS);
        pots.read(new Properties());
        tradeGoals=BOOK_PRESET;tradeAuto=tradeNoFocus=tradeAutoDelete=false;activeTradePreset=-1;
		eatAt = DEFAULT_EAT_AT;
		reconnectSeconds = DEFAULT_RECONNECT_SECONDS;
		logHp = DEFAULT_LOG_HP;
		anchorTotem = true;
		anchorReturn = true;
		reachCombo = false;
		reachSprint = false;
		hbInvisible = false;
		hbWeapon = false;
		for(var speed:AutoSpeed.values())speed.set(1);
		anchorDelay = 2;
		crystalDelay = 2;
		crystalMargin = 1;
		webCooldown = 30;
		drainCooldown = 12;
		xbowDelay = 2;
		cartLead = 12;
        cartRestock=xbowRestock=false;
        cartBlastProt=xbowBlastProt=cartAutodrawMin=false;
        cartCancelDeadly=true;
		blockExtra = 0;
		hbDistance = 0;
		hbHeight = 0.1;
		blockRange=0;
		blockEsp.reset();entityEsp.reset();
		anchorSafe = true;
		logLastTotem = true;
		totemHearts = DEFAULT_TOTEM_HEARTS;
		totemMode = TotemMode.INSTANT;
		anarchy = false;
		clickSounds=true;
		themeColor = DEFAULT_THEME;
		applyTheme();
		trialSpawners = trialMobs = trialNormalVaults = trialOminousVaults = trialAlerts = true;
		for(var t : new TargetMask[]{triggerTargets,tapTargets})t.players=t.mobs=t.trial=t.other=true;
		for (TargetMask t : new TargetMask[] { chamsTargets, tracerTargets, aimTargets, hitboxTargets }) {
			t.trial = false;
			t.players = true;
			t.mobs = false;
			t.other = false;
		}
		for (Module m : Modules.ALL) {
			// watermark + arraylist start on; every actual cheat starts off
			m.enabled = m == Modules.WATERMARK || m == Modules.ARRAYLIST;
			m.key = -1;
		}
	}

	/** Returns a warning to log, or null. */
	public static String load(Path path) {
		file = path;
		reset();
		Properties p = new Properties();
		if (Files.exists(path)) try (Reader r = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
			p.load(r);
		} catch (IOException e) {
			return "Could not read " + path + ": " + e;
		}
		if (Files.exists(path)) read(p);
		try {
			Layout.load(path.resolveSibling("mirage-layout.properties"),p);
		} catch(IOException e) {
			return "Could not read layout: "+e;
		}
		return null;
	}

	private static void read(Properties p) {
		selections(p,"world.blocks",blocks);
		selections(p,"world.entities",entities);
		SkybaseClient.config().load(p);
		Set<String> on = new LinkedHashSet<>();
		for (String id : p.getProperty("enabled", "").split(",")) {
			on.add(id.trim().toLowerCase(Locale.ROOT));
		}
		for (Module m : Modules.ALL) {
			String v = p.getProperty("module." + m.id);
			m.enabled = !Modules.potionAction(m) && (v != null ? Boolean.parseBoolean(v.trim()) : on.contains(m.id));
			m.key = intt(p, "key." + m.id, -1);
		}
		Modules.enforceSafe();
		reachExtra = clampD(dbl(p, "reachExtra", DEFAULT_REACH_EXTRA), MIN_REACH_EXTRA, MAX_REACH_EXTRA);
		velHorizontal = clampI(intt(p, "velHorizontal", DEFAULT_VEL_H), MIN_VEL, MAX_VEL);
		velVertical = clampI(intt(p, "velVertical", DEFAULT_VEL_V), MIN_VEL, MAX_VEL);
		velGround = bool(p,"velGround",true);
		velAir = bool(p,"velAir",true);
		velSkipLiquid = bool(p,"velSkipLiquid",false);
		velSkipSneak = bool(p,"velSkipSneak",false);
		triggerWeapon = bool(p,"triggerWeapon",false);
		triggerHold = bool(p,"triggerHold",false);
		triggerAllies = bool(p,"triggerAllies",false);
		triggerShield = bool(p,"triggerShield",false);
		triggerInvis = bool(p,"triggerInvis",false);
		tapWeapon = bool(p,"tapWeapon",false);
		tapGround = bool(p,"tapGround",false);
		tapAllies = bool(p,"tapAllies",false);
		aimWeapon = bool(p,"aimWeapon",false);
		aimAllies = bool(p,"aimAllies",false);
		aimHold = bool(p,"aimHold",false);
		tapTicks = clampI(intt(p,"tapTicks",1),1,5);
		triggerRange = clampI(intt(p,"triggerRange",0),0,60);
		velJitter = bool(p, "velJitter", true);
		hitboxExtra = clampD(dbl(p, "hitboxExtra", DEFAULT_HITBOX), MIN_HITBOX, MAX_HITBOX);
		aimStrength = clampD(dbl(p, "aimStrength", DEFAULT_AIM_STRENGTH), MIN_AIM_STRENGTH, MAX_AIM_STRENGTH);
		aimFov = clampD(dbl(p, "aimFov", DEFAULT_AIM_FOV), MIN_AIM_FOV, MAX_AIM_FOV);
		freecamTenths=clampI(intt(p,"freecamTenths",10),1,50);
		aimRange = clampD(dbl(p, "aimRange", DEFAULT_AIM_RANGE), MIN_AIM_RANGE, MAX_AIM_RANGE);
		axeHoldMs = holdMs(intt(p, "axeHoldMs", DEFAULT_HOLD_MS));
		maceHoldMs = holdMs(intt(p, "maceHoldMs", DEFAULT_HOLD_MS));
		pingDelayMs = clampI(intt(p, "pingDelayMs", DEFAULT_PING_MS), MIN_PING_MS, MAX_PING_MS);
        var goals=readGoals(p,"");
        int saved=intt(p,"tradePresets",-1);
        if(saved>=0){
            tradePresets.clear();
            for(int i=0;i<Math.min(saved,64);i++){
                String key="preset."+i+".";
                String name=p.getProperty(key+"name","").strip();
                var entries=readGoals(p,key);
                if(!entries.isEmpty() && !name.isEmpty() && name.length()<=32 && name.chars().noneMatch(Character::isISOControl))
                    tradePresets.add(new TradePreset(name,entries,bool(p,key+"auto",false),
                            bool(p,key+"noFocus",false),bool(p,key+"autoDelete",false),intt(p,key+"icon",0)));
            }
        }
        if(!goals.isEmpty() || "0".equals(p.getProperty("tradeCount")))tradeGoals=java.util.List.copyOf(goals);
        activeTradePreset=intt(p,"activeTradePreset",-1);
        if(activeTradePreset<0 || activeTradePreset>=tradePresets.size())activeTradePreset=-1;
        pots.read(p);
        tradeAutoDelete=bool(p,"tradeAutoDelete",false);
        tradeAuto=bool(p,"tradeAuto",false);
        tradeNoFocus=bool(p,"tradeNoFocus",false);
		eatAt = clampI(intt(p, "eatAt", DEFAULT_EAT_AT), 1, 19);
		reconnectSeconds = clampI(intt(p, "reconnectSeconds", DEFAULT_RECONNECT_SECONDS), 1, 60);
		logHp = clampI(intt(p, "logHp", DEFAULT_LOG_HP), 0, 20);
		anchorTotem = bool(p,"anchorTotem",true);
		anchorReturn = bool(p,"anchorReturn",true);
		reachCombo = bool(p,"reachCombo",false);
		reachSprint = bool(p,"reachSprint",false);
		hbInvisible = bool(p,"hbInvisible",false);
		hbWeapon = bool(p,"hbWeapon",false);
		for(var speed:AutoSpeed.values())speed.set(intt(p,speed.key(),100)/100d);
		anchorDelay = clampI(intt(p,"anchorDelay",2),1,8);
		crystalDelay = clampI(intt(p,"crystalDelay",2),1,10);
		crystalMargin = clampI(intt(p,"crystalMargin",1),0,10);
		webCooldown = clampI(intt(p,"webCooldown",30),5,100);
		drainCooldown = clampI(intt(p,"drainCooldown",12),4,50);
		xbowDelay = clampI(intt(p,"xbowDelay",2),1,6);
		cartLead = clampI(intt(p,"cartLead",12),4,20);
        cartAutodrawMin=bool(p,"cartAutodrawMin",false);
        cartBlastProt=bool(p,"cartBlastProt",false);
        xbowBlastProt=bool(p,"xbowBlastProt",false);
        cartCancelDeadly=bool(p,"cartCancelDeadly",true);
        cartRestock=bool(p,"cartRestock",false);
        xbowRestock=bool(p,"xbowRestock",false);
		blockExtra = clampD(dbl(p,"blockExtra",0),-1.5,1.5);
		hbDistance = clampD(dbl(p,"hbDistance",0),0,6);
		hbHeight = clampD(dbl(p,"hbHeight",hitboxExtra),0,0.9);
		blockRange=clampI(intt(p,"blockRange",0),0,1024);
		blockEsp.read(p);entityEsp.read(p);
		anchorSafe = bool(p,"anchorSafe",true);
		logLastTotem = bool(p, "logLastTotem", true);
		totemHearts = clampI(intt(p, "totemHearts", DEFAULT_TOTEM_HEARTS), 1, 10);
		for (var mode : TotemMode.values())
			if (mode.label.equalsIgnoreCase(p.getProperty("totemMode", "").trim())) totemMode = mode;
		anarchy = bool(p,"theme.anarchy",false);
		clickSounds=bool(p,"ui.clickSounds",true);
		themeColor = parseHex(p.getProperty("themeColor"), DEFAULT_THEME);
		applyTheme();
		loadMask(p, "chams", chamsTargets);
		loadMask(p, "tracers", tracerTargets);
		loadMask(p, "aimassist", aimTargets);
		trialSpawners = bool(p, "trial.spawners", true);
		trialMobs = bool(p, "trial.mobs", true);
		// Before the split, trial.vaults controlled both types. Keep that choice on upgrade.
		trialNormalVaults = bool(p, "trial.vaults", true);
		trialOminousVaults = bool(p, "trial.ominousVaults", trialNormalVaults);
		trialAlerts = bool(p, "trial.alerts", true);
		loadMask(p,"triggerbot",triggerTargets);
		loadMask(p,"wtap",tapTargets);
		loadMask(p, "hitbox", hitboxTargets);
	}

	/** A target mask is stored as a comma list of the enabled categories, e.g. {@code target.chams=players,mobs}. */
	private static void loadMask(Properties p, String id, TargetMask mask) {
		String v = p.getProperty("target." + id);
		if (v == null) {
			return; // keep reset default (players only)
		}
		mask.players = mask.mobs = mask.trial = mask.other = false;
		for (String part : v.split(",")) {
			switch (part.trim().toLowerCase(Locale.ROOT)) {
				case "players" -> mask.players = true;
				case "mobs" -> mask.mobs = true;
				case "trial" -> mask.trial = true;
				case "other", "entities" -> mask.other = true;
				default -> { }
			}
		}
	}

	private static String maskString(TargetMask mask) {
		StringBuilder sb = new StringBuilder();
		if (mask.players) {
			sb.append("players");
		}
		if (mask.mobs) {
			sb.append(sb.length() > 0 ? "," : "").append("mobs");
		}
		if (mask.trial) {
			sb.append(sb.length() > 0 ? "," : "").append("trial");
		}
		if (mask.other) {
			sb.append(sb.length() > 0 ? "," : "").append("other");
		}
		return sb.toString();
	}

	/** Returns a warning to log, or null. */
	public static String save() {
		if (file == null) {
			return null;
		}
		try {
			Files.createDirectories(file.getParent());
			Layout.save(file.resolveSibling("mirage-layout.properties"));
			try (Writer w = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
				w.write("# Mirage (scripted-video client). Gated modules run everywhere except the hardcoded PvP\n");
				w.write("# BLACKLIST (compiled into the mod, not here); blacklisted servers refuse to connect.\n\n");
				w.write("# enabled modules (and optional quick-toggle keybind: key.<id>=<GLFW code>, -1 = none)\n");
				for (Module m : Modules.ALL) {
					w.write("module." + m.id + "=" + Practice.saved(m) + "\n");
					if (m.key >= 0) {
						w.write("key." + m.id + "=" + m.key + "\n");
					}
				}
				SkybaseClient.config().write(w);
				w.write("\n# combat tunables (conservative by default to stay under a basic anticheat)\n");
				w.write("reachExtra=" + reachExtra + "   # extra blocks of reach; ~3.0 + this\n");
				w.write("velHorizontal=" + velHorizontal + "   # %% of horizontal knockback kept (100 = normal)\n");
				w.write("velVertical=" + velVertical + "   # %% of vertical knockback kept\n");
				w.write("velGround=" + velGround + "\n");
				w.write("velAir=" + velAir + "\n");
				w.write("velSkipLiquid=" + velSkipLiquid + "\n");
				w.write("velSkipSneak=" + velSkipSneak + "\n");
				w.write("triggerWeapon=" + triggerWeapon + "\n");
				w.write("triggerHold=" + triggerHold + "\n");
				w.write("triggerAllies=" + triggerAllies + "\n");
				w.write("triggerShield=" + triggerShield + "\n");
				w.write("triggerInvis=" + triggerInvis + "\n");
				w.write("tapWeapon=" + tapWeapon + "\n");
				w.write("tapGround=" + tapGround + "\n");
				w.write("tapAllies=" + tapAllies + "\n");
				w.write("aimWeapon=" + aimWeapon + "\n");
				w.write("aimAllies=" + aimAllies + "\n");
				w.write("aimHold=" + aimHold + "\n");
				w.write("tapTicks=" + tapTicks + "\n");
				w.write("triggerRange=" + triggerRange + "\n");
				w.write("velJitter=" + velJitter + "\n");
                w.write(pots.encode());
                w.write("activeTradePreset="+activeTradePreset+"\ntradeAutoDelete="+tradeAutoDelete+"\n");
                w.write("tradeAuto="+tradeAuto+"\n");
                w.write("tradeNoFocus="+tradeNoFocus+"\n");
                w.write("tradeCount="+tradeGoals.size()+"\n");
                writeGoals(w,"",tradeGoals);
                w.write("tradePresets="+tradePresets.size()+"\n");
                for(int i=0;i<tradePresets.size();i++){
                    String key="preset."+i+".";
                    TradePreset preset=tradePresets.get(i);
                    w.write(key+"name="+preset.name().replace("\\","\\\\")+"\n");
                    w.write(key+"auto="+preset.auto()+"\n"+key+"noFocus="+preset.noFocus()+"\n");
                    w.write(key+"autoDelete="+preset.autoDelete()+"\n");
                    w.write(key+"icon="+preset.icon()+"\n");
                    writeGoals(w,key,preset.goals());
                }
                w.write("eatAt=" + eatAt + "\nreconnectSeconds=" + reconnectSeconds + "\n");
				w.write("anchorTotem=" + anchorTotem + "\n");
				w.write("anchorReturn=" + anchorReturn + "\n");
				w.write("reachCombo=" + reachCombo + "\n");
				w.write("reachSprint=" + reachSprint + "\n");
				w.write("hbInvisible=" + hbInvisible + "\n");
				w.write("hbWeapon=" + hbWeapon + "\n");
                for(var speed:AutoSpeed.values())w.write(speed.key()+"="+speed.percent+"\n");
				w.write("anchorDelay=" + anchorDelay + "\n");
				w.write("crystalDelay=" + crystalDelay + "\n");
				w.write("crystalMargin=" + crystalMargin + "\n");
				w.write("webCooldown=" + webCooldown + "\n");
				w.write("drainCooldown=" + drainCooldown + "\n");
				w.write("xbowDelay=" + xbowDelay + "\n");
				w.write("cartLead=" + cartLead + "\n");
                w.write("cartAutodrawMin="+cartAutodrawMin+"\n");
                w.write("cartBlastProt="+cartBlastProt+"\nxbowBlastProt="+xbowBlastProt+"\n");
                w.write("cartCancelDeadly="+cartCancelDeadly+"\n");
                w.write("cartRestock="+cartRestock+"\nxbowRestock="+xbowRestock+"\n");
				w.write("blockExtra=" + blockExtra + "\n");
				w.write("hbDistance=" + hbDistance + "\n");
				w.write("hbHeight=" + hbHeight + "\n");
				w.write("blockRange="+blockRange+"\n");
				blockEsp.write(w);entityEsp.write(w);
				w.write("anchorSafe=" + anchorSafe + "\n");
				w.write("logHp=" + logHp + "\nlogLastTotem=" + logLastTotem + "\n");
				w.write("totemHearts=" + totemHearts + "\n");
				w.write("totemMode=" + totemMode.label + "\n");
				w.write("hitboxExtra=" + hitboxExtra + "   # extra width per side for a standing player\n");
				w.write("aimStrength=" + aimStrength + "   # fraction of the angle to a target closed per tick (soft)\n");
				w.write("aimFov=" + aimFov + "   # max degrees off-centre a target may be and still be assisted\n");
				w.write("freecamTenths="+freecamTenths+"\n");
                w.write("aimRange=" + aimRange + "   # blocks of assist range\n");
				w.write("\naxeHoldMs=" + axeHoldMs + "\nmaceHoldMs=" + maceHoldMs + "\n");
				w.write("\n# added keep-alive and transaction delay in milliseconds\npingDelayMs=" + pingDelayMs + "\n");
				w.write("# Theme hex (RRGGBB) for tracer/esp and GUI accents\n");
				w.write("ui.clickSounds="+clickSounds+"\n");
				w.write("theme.anarchy=" + anarchy + "\n");
				w.write("themeColor=" + String.format("%06X", themeColor & 0xFFFFFF) + "\n");
				w.write("\n# trial chamber markers and alerts\n");
				w.write("trial.spawners=" + trialSpawners + "\n");
				w.write("trial.mobs=" + trialMobs + "\n");
				w.write("trial.vaults=" + trialNormalVaults + "\n");
				w.write("trial.ominousVaults=" + trialOminousVaults + "\n");
				w.write("trial.alerts=" + trialAlerts + "\n");
				w.write("\n# target categories (comma list: players,mobs,trial,other)\n");
				w.write("target.aimassist=" + maskString(aimTargets) + "\n");
				w.write("target.chams=" + maskString(chamsTargets) + "\n");
				w.write("world.blocks=" + String.join(",",blocks) + "\n");
				w.write("world.entities=" + String.join(",",entities) + "\n");
				w.write("target.tracers=" + maskString(tracerTargets) + "\n");
				w.write("target.triggerbot=" + maskString(triggerTargets) + "\n");
				w.write("target.wtap=" + maskString(tapTargets) + "\n");
				w.write("target.hitbox=" + maskString(hitboxTargets) + "\n");
			}
		} catch (IOException e) {
			return "Could not write " + file + ": " + e;
		}
		return null;
	}

	private static boolean bool(Properties p, String k, boolean def) {
		String v = p.getProperty(k);
		return v == null ? def : Boolean.parseBoolean(v.trim());
	}

	private static double dbl(Properties p, String k, double def) {
		try {
			double value=Double.parseDouble(p.getProperty(k, "" + def).split("#",2)[0].trim());
			return Double.isFinite(value)?value:def;
		} catch (NumberFormatException e) {
			return def;
		}
	}

	/** Parse an "RRGGBB" (or "#RRGGBB") hex string to a 24-bit RGB int, or {@code def} on anything invalid. */
	public static int parseHex(String v, int def) {
		if (v == null) {
			return def;
		}
		try {
			// Older Mirage files appended a comment to the value. Preserve a leading #.
			String rgb = v.trim().split("\\s+#", 2)[0];
			if (rgb.startsWith("#")) rgb = rgb.substring(1);
			return rgb.length() == 6 ? Integer.parseUnsignedInt(rgb, 16) : def;
		} catch (NumberFormatException e) {
			return def;
		}
	}

	private static int intt(Properties p, String k, int def) {
		try {
			return Integer.parseInt(p.getProperty(k, "" + def).split("#",2)[0].trim());
		} catch (NumberFormatException e) {
			return def;
		}
	}

	public static double clampD(double v, double lo, double hi) {
		return Math.max(lo, Math.min(hi, v));
	}

	public static int clampI(int v, int lo, int hi) {
		return Math.max(lo, Math.min(hi, v));
	}

	private MirageConfig() {
	}
}
