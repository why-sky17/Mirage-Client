package com.corne.mirage.hud;

import java.util.ArrayList;
import java.util.List;

import com.corne.mirage.Mirage;
import com.corne.mirage.Layout;
import com.corne.mirage.MirageConfig;
import com.corne.mirage.module.Module;
import com.corne.mirage.module.Modules;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Items;

/**
 * The on-camera chrome that makes this read as a hacked client: a watermark, a gate-status line and a
 * right-aligned arraylist of active modules. Plus the optional custom crosshair. All of it is drawn through the
 * vanilla HUD element pipeline ({@code GuiGraphicsExtractor}).
 */
public final class MirageHud {
    private static final String WATERMARK = "MIRAGE v" + net.fabricmc.loader.api.FabricLoader.getInstance()
            .getModContainer("mirage").orElseThrow().getMetadata().getVersion().getFriendlyString()
            .split("[+]", 2)[0].replace('-', '_');

	private static final EquipmentSlot[] ARMOR = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
	private static final int DIM = 0xFF6A6A72;       // grey, for enabled-but-gated-off modules
	private static final int SHADOWBG = 0x90101014;

	private MirageHud() {
	}

	private static int axeSlot, fadeMillis;
	private static long selectedAt;

	/** Visual accent only. The inventory never reads this timer. */
	public static void axeSelected(int slot) {
		axeSlot = slot;
		selectedAt = net.minecraft.util.Util.getMillis();
		fadeMillis = java.util.concurrent.ThreadLocalRandom.current().nextInt(76, 122);
	}

	private static void axeAccent(GuiGraphicsExtractor g) {
		long elapsed = net.minecraft.util.Util.getMillis() - selectedAt;
		if (elapsed >= fadeMillis || elapsed < 0) {
			fadeMillis = 0;
			return;
		}
		float remaining = 1 - elapsed / (float) fadeMillis;
		int color = (Math.round(220 * remaining * remaining) << 24) | (accent() & 0xFFFFFF);
		int x = g.guiWidth() / 2 - 90 + axeSlot * 20;
		int y = g.guiHeight() - 22;
		g.fill(x + 1, y, x + 19, y + 2, color);
		g.fill(x + 1, y + 2, x + 2, y + 6, color);
		g.fill(x + 18, y + 2, x + 19, y + 6, color);
	}

	public static void render(GuiGraphicsExtractor g) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.level == null || mc.gui.screen() != null || mc.gui.hud.isHidden()) {
			return;
		}
		Font font = mc.font;

		if (Modules.WATERMARK.enabled) {
			element(g,mc,0,false);
		}
		if (Modules.ARRAYLIST.enabled) {
			element(g,mc,1,false);
		}
		if (mc.player == null || mc.player.isSpectator() || !mc.player.isAlive()) return;
		if (Modules.SHIELDBREAKER.enabled && fadeMillis > 0) axeAccent(g);
        com.corne.mirage.feature.VillagerCycle.hud(g,Minecraft.getInstance());
		if (Modules.SHIELD_BAR.enabled) element(g,mc,2,false);
		if (Modules.ARMOR_ALERT.enabled) element(g,mc,3,false);
	}

	public static Layout.Box bounds(int id,int width,int height,Font font){
		float s=Layout.scale(Layout.HUD[id]);
		int w=Math.round(s*switch(id){
			case 0 -> font.width(WATERMARK)+6;
			case 1 -> Modules.ALL.stream().filter(m->m.enabled && m!=Modules.WATERMARK && m!=Modules.ARRAYLIST)
				.mapToInt(m->font.width(m.name)).max().orElse(font.width("FullBright"))+3;
			case 2 -> 38;
			default -> 62;
		});
		int h=Math.round(s*switch(id){
			case 0 -> font.lineHeight+4;
			case 1 -> Math.max(1,(int)Modules.ALL.stream().filter(m->m.enabled && m!=Modules.WATERMARK && m!=Modules.ARRAYLIST).count())*(font.lineHeight+1);
			case 2 -> 4;
			default -> 54;
		});
		return Layout.box(Layout.HUD[id],width,height,w,h,
			switch(id){case 0->2;case 1->width-w-1;case 2->(width-w)/2;default->3;},
			switch(id){case 2->height/2+18;case 3->height-h-3;default->2;});
	}
	public static void element(GuiGraphicsExtractor g,Minecraft mc,int id,boolean preview){
		var b=bounds(id,g.guiWidth(),g.guiHeight(),mc.font);
		float s=Layout.scale(Layout.HUD[id]);
		var pose=g.pose();pose.pushMatrix();
		pose.translate(b.x(),b.y());pose.scale(s,s);
		switch(id){
			case 0 -> {pose.translate(-2,-2);watermark(g,mc.font);}
			case 1 -> {
				pose.translate(b.w()/s-g.guiWidth()+1,-2);arraylist(g,mc.font);
				if(preview && Modules.ALL.stream().noneMatch(m->m.enabled && m!=Modules.WATERMARK && m!=Modules.ARRAYLIST))
					g.text(mc.font,"FullBright",g.guiWidth()-2-mc.font.width("FullBright"),3,accent(),true);
			}
			case 2 -> {
				if(preview){g.fill(0,0,38,4,SHADOWBG);g.fill(1,1,25,3,accent());}
				else{pose.translate(19-g.guiWidth()/2,-18-g.guiHeight()/2);shieldBar(g,mc);}
			}
			case 3 -> {
				if(preview)g.text(mc.font,"Chest 15%",4,43,0xffffcb73,true);
				else{pose.translate(-3,54+3-g.guiHeight());armorAlert(g,mc);}
			}
		}
		pose.popMatrix();
	}

	private static int accent() {
		return 0xFF000000 | MirageConfig.themeColor;
	}

	private static void shieldBar(GuiGraphicsExtractor g, Minecraft mc) {
		var p = mc.player;
		var stack = p.getOffhandItem().getItem() == Items.SHIELD ? p.getOffhandItem() : p.getMainHandItem();
		if (stack.getItem() != Items.SHIELD) return;
		float remaining = p.getCooldowns().getCooldownPercent(stack, 0);
		if (remaining <= 0) return;
		int x = g.guiWidth() / 2 - 18, y = g.guiHeight() / 2 + 19;
		g.fill(x - 1, y - 1, x + 37, y + 3, SHADOWBG);
		g.fill(x, y, x + 36, y + 2, 0xFF504657);
		int filled = Math.round(36 * (1 - remaining));
		if (filled > 0) g.fill(x, y, x + filled, y + 2, accent());
	}

	private static void armorAlert(GuiGraphicsExtractor g, Minecraft mc) {
		int y = g.guiHeight() - 15;
		for (var slot : ARMOR) {
			var stack = mc.player.getItemBySlot(slot);
			if (!stack.isDamageableItem()) continue;
			int max = stack.getMaxDamage(), left = max - stack.getDamageValue();
			if (left * 5L > max) continue;
			int percent = (int) Math.ceil(left * 100.0 / max);
			String label = switch (slot) {
				case HEAD -> "Head";
				case CHEST -> "Chest";
				case LEGS -> "Legs";
				default -> "Feet";
			} + " " + percent + "%";
			int color = percent <= 10 ? 0xFFFF788D : 0xFFFFCB73;
			g.fill(3, y - 2, 12 + mc.font.width(label), y + 10, SHADOWBG);
			g.fill(3, y - 2, 5, y + 10, color);
			g.text(mc.font, label, 8, y, color, true);
			y -= 14;
		}
	}

	private static void watermark(GuiGraphicsExtractor g, Font font) {
		String name = WATERMARK;
		int w = font.width(name);
		g.fill(2, 2, 6 + w + 2, 4 + font.lineHeight + 2, SHADOWBG);
		g.text(font, name, 5, 5, accent(), true);
	}

	private static void arraylist(GuiGraphicsExtractor g, Font font) {
		List<Module> shown = new ArrayList<>();
		for (Module m : Modules.ALL) {
			if (m == Modules.WATERMARK || m == Modules.ARRAYLIST) {
				continue; // the HUD pieces themselves are not listed
			}
			if (m.enabled) {
				shown.add(m);
			}
		}
		// widest first: the classic staircase
		shown.sort((a, b) -> font.width(b.name) - font.width(a.name));
		int right = g.guiWidth() - 2;
		int y = 2;
		for (Module m : shown) {
			int w = font.width(m.name);
			int x = right - w;
			boolean live = Mirage.active(m);
			int color = live ? accent() : DIM;
			g.fill(x - 2, y, right, y + font.lineHeight, SHADOWBG);
			g.text(font, m.name, x, y + 1, color, true);
			// a tiny edge bar in the accent, dimmed when the module is gated-off here
			g.fill(right, y, right + 1, y + font.lineHeight, color);
			y += font.lineHeight + 1;
		}
	}

}
