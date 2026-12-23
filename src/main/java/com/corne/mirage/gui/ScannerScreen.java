package com.corne.mirage.gui;

import static com.corne.mirage.gui.ClickGuiScreen.*;

import com.mojang.blaze3d.platform.InputConstants;
import com.corne.mirage.Mirage;
import com.corne.mirage.MirageConfig;
import com.corne.mirage.module.Module;
import com.corne.mirage.module.Modules;
import com.corne.mirage.scanner.SkybaseClient;
import com.corne.mirage.scanner.SkybaseConfig;
import com.corne.mirage.scanner.seed.OreKeys;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/** Compact WORLD panel. SeedRay, Structures and TRIAL share the seed editor. */
final class ScannerScreen extends Screen {
	private static final int WIDTH = 272;
	private final ClickGuiScreen parent;
	private final SkybaseConfig cfg = SkybaseClient.config();
	private final int primary;
	private final List<Cell> cells = new ArrayList<>();
	private Module page;
	private EditBox input;
	private String notice = "";
	private int x, y, h;

	private record Cell(int x, int y, int w, String text, Runnable click, String key, Module tab) {
		boolean hit(double mx, double my) {
			return mx >= x && mx < x + w && my >= y && my < y + 17;
		}
	}

	ScannerScreen(ClickGuiScreen parent, Module page, int primary) {
		super(Component.literal("Mirage • WORLD"));
		this.parent = parent;
		this.page = page;
		this.primary = primary;
	}

	@Override protected void init() {
		cells.clear();
		h = page == null ? 103 : page == Modules.SEEDRAY ? 246 : 161;
		x = (width - WIDTH) / 2;
		y = (height - h) / 2;
		tab(0, 76, "SeedRay", Modules.SEEDRAY);
		tab(76, 100, "Structures", Modules.STRUCTURES);
		tab(176, 76, "SEED", null);
		button(252, 0, 20, "X", this::onClose);
		if (page == null) {
			String draft = input == null ? seedText() : input.getValue();
			input = new EditBox(font, x + 12, y + 43, WIDTH - 24, 11, Component.literal("World seed"));
			input.setBordered(false);
			input.setMaxLength(128);
			input.setTextColor(TEXT_ON);
			input.setHint(Component.literal("Number or text"));
			input.setValue(draft);
			input.setResponder(v -> notice = "");
			addRenderableWidget(input);
			setInitialFocus(input);
			button(7, 61, 127, "Apply", this::applySeed);
			button(138, 61, 127, "Clear", () -> { input.setValue(""); applySeed(); });
			return;
		}
		boolean ores = page == Modules.SEEDRAY;
		button(4, 20, 84, "Enabled", () -> page.enabled = !page.enabled);
		button(90, 20, 88, "Radius", () -> {
			if (ores) cfg.radius = cfg.radius % 12 + 1;
			else cfg.search = next(cfg.search, 4, 8, 12, 16, 24, 32);
		});
		if (ores) {
			button(180, 20, 88, "Fade", () -> cfg.fade = next(cfg.fade, 1, 4, 8, 12, 16, 24, 32, 48, 64, 96, 128, 192, 0));
		}
		List<String> types = ores ? List.of(SkybaseConfig.ORES) : SkybaseConfig.TYPES;
		for (int i = 0; i < types.size(); i++) {
			String key = types.get(i);
			String name = key.replace("deepslate_", "deep ").replace('_', ' ');
			name = Character.toUpperCase(name.charAt(0)) + name.substring(1);
			cells.add(new Cell(x + 4 + 133 * (i % 2), y + 40 + 17 * (i / 2), 131, name,
					() -> cfg.toggle(key), key, null));
		}
		if (ores) button(4, 210, 131, "Low Quality", () -> cfg.lowQuality = !cfg.lowQuality);
		if (ores) button(137, 193, 131, "Lava overlay", cfg::cycleLava);
	}

	private String seedText() { return cfg.hasSeed() ? cfg.worldSeed.toString() : ""; }

	private void tab(int dx, int w, String label, Module target) {
		cells.add(new Cell(x + dx, y, w, label, () -> {
			page = target;
			notice = "";
			rebuildWidgets();
		}, null, target));
	}

	private void button(int dx, int dy, int w, String label, Runnable action) {
		cells.add(new Cell(x + dx, y + dy, w, label, action, null, null));
	}

	private static int next(int current, int... options) {
		for (int i = 0; i < options.length; i++)
			if (options[i] == current) return options[(i + 1) % options.length];
		return options[0];
	}

	private void applySeed() {
		cfg.worldSeed = SkybaseConfig.parseSeed(input.getValue());
		input.setValue(seedText());
		SkybaseClient.reset();
		notice = cfg.hasSeed() ? "Seed applied" : "Seed cleared";
	}

	private void save() {
		if (MirageConfig.save() != null) notice = "Could not save settings";
	}

	private String status() {
		if (!notice.isEmpty()) return notice;
		if (page == null) return cfg.hasSeed() ? "Active seed  " + seedText() : "No seed set";
		if (!cfg.hasSeed()) return "Open SEED to set the world seed";
		if (!page.enabled) return "Off";
		if (!Mirage.active(page)) return "Blocked on this server";
		if (minecraft.level == null || minecraft.player == null) return "Waiting for a world";
		var dim = minecraft.level.dimension();
		if (dim != net.minecraft.world.level.Level.NETHER && dim != net.minecraft.world.level.Level.OVERWORLD)
			return "Overworld and Nether only";
		if (page == Modules.SEEDRAY) return SkybaseClient.seedModeActive() ? SkybaseClient.oreSource() : "Starting";
		var finder = SkybaseClient.structures();
		if (!finder.error().isEmpty()) return "Scan failed — see log";
		return finder.scanning() ? "Scanning" : finder.shown().size() + " selected starts";
	}

	@Override public void extractBackground(GuiGraphicsExtractor g, int mx, int my, float delta) {}

	@Override public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
		refreshTheme();
		boolean modern=MirageConfig.anarchy;
		if (modern) {
			g.fill(0,0,width,height,0x99050910);
			round(g,x+1,y+3,WIDTH,h,SHADOW);
			round(g,x-1,y-1,WIDTH+2,h+2,PANEL_EDGE);
			round(g,x,y,WIDTH,h,PANEL_BG);
		} else {
			g.fill(x + 3, y + 4, x + WIDTH + 3, y + h + 4, SHADOW);
			g.fill(x - 1, y - 1, x + WIDTH + 1, y + h + 1, PANEL_EDGE);
			g.fill(x, y, x + WIDTH, y + h, PANEL_BG);
			g.fill(x, y, x + WIDTH, y + 17, TITLE_BOT);
		}
		for (Cell c : cells) {
			boolean hover = c.hit(mx, my);
			boolean tab = c.y == y && c.w > 20;
			boolean active = tab && page == c.tab;
			if (modern && (active || hover)) round(g,c.x+1,c.y+1,c.w-2,15,active?ROW_ON:ROW_HOVER);
			else if (active || hover) g.fill(c.x, c.y, c.x + c.w, c.y + 17, active ? ROW_ON : ROW_HOVER);
			if (active && !modern) g.fill(c.x, c.y + 16, c.x + c.w, c.y + 17, ACCENT);
			int left = c.x + 6;
			String label = c.text;
			Boolean on = null;
			if (c.key != null) {
				boolean ore = page == Modules.SEEDRAY;
				on = ore ? cfg.oreOn(c.key) : cfg.structureOn(c.key);
				var item = ore ? OreKeys.block(c.key).asItem() : ScannerIcons.iconItem(c.key);
				g.item(new ItemStack(item), c.x + 3, c.y);
				if (on) g.fill(c.x, c.y + 1, c.x + 2, c.y + 16,
						ore ? cfg.oreColorArgb(c.key) : cfg.structureColorArgb(c.key));
				left += 16;
			} else switch (label) {
				case "Enabled" -> on = page.enabled;
				case "Low Quality" -> on = cfg.lowQuality;
				case "Lava overlay" -> {
					var mode=cfg.lavaMode();
					label=switch(mode){
						case SEA -> "Lava / Sea";
						case BOTH -> "Lava / Both";
						case POCKETS -> "Lava / Pockets";
						case OFF -> "Lava / Off";
					};
					int rail=c.x+c.w-39;
					g.fill(rail-1,c.y+3,rail+36,c.y+13,0xff0a0a10);
					g.fill(rail,c.y+4,rail+35,c.y+12,mode==SkybaseConfig.LavaMode.OFF?0xff31323c:BIND_ACTIVE);
					g.fill(rail,c.y+4,rail+35,c.y+5,0x64000000);
					g.fill(rail,c.y+11,rail+35,c.y+12,0x32ffffff);
					for(int i=0;i<3;i++)g.fill(rail+4+i*13,c.y+7,rail+5+i*13,c.y+9,TEXT_LABEL);
					if(mode!=SkybaseConfig.LavaMode.OFF){
						float stop=SwitchFeedback.position("lavaMode",stop(mode));
						thumb(g,rail+1+Math.round(stop*13),c.y+4);
					}
				}
				case "Radius" -> label += "  " + (page == Modules.SEEDRAY ? cfg.radius : cfg.search) + " ch";
				case "Fade" -> label += cfg.fade == 0 ? "  off" : "  " + cfg.fade + " m";
				default -> left = c.x + (c.w - font.width(ui(label))) / 2;
			}
			if (on != null) drawSwitch(g, c.x + c.w - 20, c.y + 4, on,feedbackKey(c));
			g.text(font, ui(label), left, c.y + 4, active ? ACCENT : Boolean.FALSE.equals(on) ? TEXT_OFF : TEXT_ON, !modern);
		}
		if (page == null) {
			g.text(font, ui("World seed for SeedRay, Structures and TRIAL"), x + 8, y + 24, TEXT_LABEL, !modern);
			round(g,x+7,y+37,WIDTH-14,20,modern?0xff22242d:BIND_BG);
			g.fill(x + 7, y + 56, x + WIDTH - 7, y + 57, ACCENT);
		}
		g.text(font, ui(page==Modules.SEEDRAY && mx>=x+180 && mx<x+268 && my>=y+20 && my<y+37 ? "Scroll for 1 m steps. Off shows all ores." : status()), x + 8, y + h - 13, TEXT_LABEL, !modern);
		super.extractRenderState(g, mx, my, delta);
	}

	@Override public boolean mouseScrolled(double mx,double my,double horizontal,double vertical) {
		for (Cell cell:cells) if (cell.text.equals("Fade") && cell.hit(mx,my)) {
			cfg.fade = Math.clamp(cfg.fade + Double.compare(vertical,0),0,192);
			save();
			return true;
		}
		return super.mouseScrolled(mx,my,horizontal,vertical);
	}

	private static int stop(SkybaseConfig.LavaMode mode){
		return mode==SkybaseConfig.LavaMode.SEA?0:mode==SkybaseConfig.LavaMode.POCKETS?2:1;
	}
	private Object feedbackKey(Cell c){
		return c.text.equals("Enabled")?page:"scanner:"+(c.key==null?c.text:c.key);
	}
	@Override public boolean mouseClicked(MouseButtonEvent event, boolean doubled) {
		if (event.button() == primary) for (Cell c : cells) {
			if (c.hit(event.x(), event.y())) {
				var previous=cfg.lavaMode();
				c.click.run();
				if(c.key!=null)SwitchFeedback.toggle(feedbackKey(c),page==Modules.SEEDRAY?cfg.oreOn(c.key):cfg.structureOn(c.key));
				else if(c.text.equals("Enabled"))SwitchFeedback.toggle(page,page.enabled);
				else if(c.text.equals("Low Quality"))SwitchFeedback.toggle(feedbackKey(c),cfg.lowQuality);
				else if(c.text.equals("Lava overlay")){
					SwitchFeedback.slide("lavaMode",stop(previous),stop(cfg.lavaMode()));
					SwitchFeedback.click();
				}
				if (c.y != y) save();
				return true;
			}
		}
		return super.mouseClicked(event, doubled);
	}

	@Override public boolean keyPressed(KeyEvent key) {
        if(page!=null && minecraft.player!=null && minecraft.options.keyChat.matches(key)){
            minecraft.gui.setScreen(new MenuChat(this));
            return true;
        }
		if (page == null && (key.key() == InputConstants.KEY_RETURN || key.key() == InputConstants.KEY_NUMPADENTER)) {
			applySeed();
			save();
			return true;
		}
		return super.keyPressed(key);
	}

	@Override public void onClose() { minecraft.gui.setScreen(parent); }
	@Override public boolean isPauseScreen() { return false; }
}
