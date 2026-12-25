package com.corne.mirage;

import com.corne.mirage.module.Module;
import com.corne.mirage.module.Modules;
import java.net.InetSocketAddress;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;

/** A temporary preset for the local Ring server. Never accept arbitrary module ids. */
public final class Practice {
    private static final Set<String> PREVIEWS = Set.of("settings","autocrystal", "autoanchor", "autoxbow", "autocart", "autohitweb", "autodrain",
        "blockesp","entityesp","hitbox","triggerbot","esp","tracers","freecam","nobob",
        "sprint","pingspoof","watermark","arraylist","shieldbar","armoralert");
    private static final Set<String> SWINGS = Set.of("autohitweb","reach","hitbox","breachswap","shieldbreaker","wtap",
        "aimassist","hiteffects","killeffects","shieldbar");
    private static int age, level = -1;
    private static boolean aborted;
    private static String receipt = "";
    private static long receiptTime;

    private static final Set<String> TEST_BLOCKS=Set.of("minecraft:diamond_block"), TEST_ENTITIES=Set.of("minecraft:husk");
    public static Set<String> blocks(){
        return last.startsWith("blockesp/") ? TEST_BLOCKS : MirageConfig.blocks;
    }
    public static Set<String> entities(){
        return last.startsWith("entityesp/") ? TEST_ENTITIES : MirageConfig.entities;
    }
    public static boolean lowHealthTest() { return running.equals("autolog"); }
    public static void disconnectedBy(String id) {
        if (running.equals(id)) {
            receipt = last;
            receiptTime = System.nanoTime();
        }
    }

    private static boolean companion(String id, String module) {
        return switch (id) {
            case "shieldbreaker" -> module.equals("shieldbar");
            case "esp" -> module.equals("tracers");
            case "sprint" -> module.equals("nobob");
            case "armoralert" -> module.equals("watermark") || module.equals("arraylist");
            default -> false;
        };
    }
    private static String running = "";
    public static double reachExtra() { return running.equals("reach") ? level/100.0 : MirageConfig.reachExtra; }
    public static double hitboxExtra() { return running.equals("hitbox") ? level/100.0 : MirageConfig.hitboxExtra; }
    public static boolean walking(Minecraft mc) {
        if (mc.gui.screen()!=null || mc.player==null || !mc.player.isAlive() || mc.getConnection()==null
                || !(mc.getConnection().getConnection().getRemoteAddress() instanceof InetSocketAddress a)
                || a.getPort()!=25576 || a.getAddress()==null || !a.getAddress().isLoopbackAddress()) return false;
        return switch (running) {
            case "wtap" -> age>=13 && age<24 && Mirage.active(Modules.WTAP);
            case "sprint","nobob" -> age>=5 && age<18 && Mirage.active(Modules.byId(running));
            default -> false;
        };
    }
    public static boolean sprintKey() { return running.equals("wtap"); }
    public static boolean testPlayers() { return running.equals("hitbox"); }

    private static final Set<String> DRILLS = Set.of("chams","fullbright","trial","seedray","structures",
        "aimassist","velocity","wtap","reach","shieldbreaker","breachswap","autoeat","autolog","autoreconnect","autototem","antiinvis","logout",
        "nohurtcam","hiteffects","killeffects","dummy","spar");
    private static final Map<Module,Boolean> previous = new HashMap<>();
    private static volatile String last = "";

    private static Object reportedConnection;
    private static boolean reportedVelocity;

    static void tick(Minecraft mc) {
        if (mc.getConnection() == null) reportedConnection = null;
        String state = "", mine = "", run = "";
        var listener = mc.getConnection();
        if (listener != null && mc.level != null && mc.player != null
                && listener.getConnection().getRemoteAddress() instanceof InetSocketAddress address
                && address.getPort() == 25576 && address.getAddress() != null && address.getAddress().isLoopbackAddress()) {
            var team = mc.level.getScoreboard().getPlayerTeam("ring_auto");
            if (team != null) {
                // Only the private Ring plugin advertises this command. Never send settings to remote servers.
                boolean velocity = Mirage.active(Modules.VELOCITY);
                if ((reportedConnection != listener || reportedVelocity != velocity)
                        && listener.getCommands().getRoot().getChild("ringvelocity") != null) {
                    listener.sendCommand("ringvelocity " + (velocity ? "on" : "off"));
                    reportedConnection = listener;
                    reportedVelocity = velocity;
                }
                state = team.getPlayerPrefix().getString();
                String suffix = team.getPlayerSuffix().getString();
                if (suffix.startsWith("mine/")) mine = suffix;
                if (!receipt.isEmpty() && suffix.equals("confirm/"+receipt)) {
                    if (System.nanoTime()-receiptTime < 300_000_000_000L)
                        listener.sendCommand("ring sample "+receipt.split("/")[1]+" returned");
                    receipt="";
                }
                if (suffix.matches("run/[0-9]{1,3}")) run = suffix;
            }
        }
        com.corne.mirage.scanner.SkybaseClient.practiceMine(mine);
        // Keep the temporary retry permission until the disconnect screen is dismissed or the retry starts.
        if (state.isEmpty() && last.startsWith("autoreconnect/")
                && com.corne.mirage.feature.AutoReconnect.awaitingRetry()) return;
        if (run.isEmpty()) aborted = false;
        if (aborted) return;
        if (!state.equals(last)) {
            age = 0;
            running = "";
            if (!run.isEmpty() && state.matches("[a-z]+/[0-9]+")) {
                String id = state.split("/")[0];
                int value = Integer.parseInt(run.substring(4));
                if ((DRILLS.contains(id) || PREVIEWS.contains(id)) && value <= (id.equals("hitbox") ? 60 : 100)) {
                    running = id;
                    level = value;
                }
            }
        }
        apply(state,running.isEmpty());
        if (!running.isEmpty() && ++age == (running.equals("blockesp") || running.equals("entityesp") ? 48 : 18) && listener != null) {
            String result = sample(mc);
            listener.sendCommand("ring sample " + state.split("/")[1] + " " + result);
        }
    }

    public static boolean holding(String id) {
        return running.equals(id) && age>=18 && age<(id.equals("autocart")?(level==1?22:level==2?23:25):100);
    }

    private static String sample(Minecraft mc) {
        if(running.equals("settings")){
            int color=MirageConfig.themeColor | 0xff000000;
            return MirageConfig.espColor==color && MirageConfig.tracerColor==color
                && Modules.ALL.stream().noneMatch(m->Modules.locked(m) && m.enabled)
                && Modules.SAFE.enabled==Modules.locked(Modules.REACH) ? "logic":"failed";
        }
        var module = Modules.byId(running);
        if (module == null || !Mirage.active(module)) return "locked";
        if(running.equals("autocrystal") && !mc.player.getMainHandItem().is(net.minecraft.world.item.Items.END_CRYSTAL))return "busy";
        if(running.equals("blockesp"))return com.corne.mirage.render.WorldHighlights.sampleDiamond()?"logic":"failed";
        if(running.equals("entityesp")){
            for(var entity:mc.level.entitiesForRendering())
                if(entity instanceof net.minecraft.world.entity.monster.zombie.Husk && entity.distanceToSqr(mc.player)<100
                    && com.corne.mirage.render.Chams.selected(entity))return "logic";
            return "failed";
        }
        if(running.equals("freecam"))return com.corne.mirage.feature.Freecam.active()?"logic":"failed";
        for(var other:Modules.ALL)if(companion(running,other.id) && !Mirage.active(other))return "failed";
        if (running.equals("autolog") || running.equals("autoreconnect")) return "armed";
        if (running.equals("sprint")) return mc.player.isSprinting() ? "sprinting" : "failed";
        if (!SWINGS.contains(running) && !Set.of("autoanchor","autoxbow","autocart").contains(running)) return "enabled";
        var p = mc.player;
        if (p == null || mc.gameMode == null || mc.gui.screen() != null || p.isUsingItem() || !p.isAlive()) return "busy";
        var hand=net.minecraft.world.InteractionHand.MAIN_HAND;
        if (running.equals("autocart")) {
            if (!p.getMainHandItem().is(net.minecraft.world.item.Items.BOW)) return "busy";
            mc.gameMode.useItem(p,hand);
            return "enabled";
        }
        if (running.equals("autoanchor") || running.equals("autoxbow")) {
            if (!(mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult hit)
                    || hit.getType()!=net.minecraft.world.phys.HitResult.Type.BLOCK
                    || !p.getMainHandItem().is(running.equals("autoanchor") ? net.minecraft.world.item.Items.RESPAWN_ANCHOR
                        : net.minecraft.world.item.Items.RAIL)) return "miss";
            mc.gameMode.useItemOn(p,hand,hit);
            return "enabled";
        }
        var target = mc.crosshairPickEntity;
        boolean effects = running.equals("hiteffects") || running.equals("killeffects");
        if (target == null || !target.isAlive() || target == p || target.distanceToSqr(p)>25
                || (effects ? !(target instanceof net.minecraft.world.entity.monster.zombie.Husk)
                    : !(target instanceof net.minecraft.world.entity.player.Player) || !target.getName().getString().equals("Rook"))) return "miss";
        var animation = p.getMainHandItem().getAttackAnimation();
        mc.gameMode.attack(p, target);
        p.swing(net.minecraft.world.InteractionHand.MAIN_HAND, animation, false);
        return "picked";
    }

    static void apply(String state) {apply(state,false);}
    static void apply(String state,boolean manual) {
        if (state.equals(last)) return;
        last = state;
        String id = state.split("/",2)[0];
        if (!DRILLS.contains(id) && !PREVIEWS.contains(id)) {
            previous.forEach((m,on) -> m.enabled = on);
            previous.clear();
            Modules.enforceSafe();
            return;
        }
        if(manual && Set.of("autocrystal","autoanchor","autoxbow","autocart","autohitweb","autodrain","autototem").contains(id)){
            previous.forEach((m,on)->m.enabled=on);
            previous.clear();
            Modules.enforceSafe();
            var target=Modules.byId(id);
            if(target!=null && !Modules.locked(target)){
                previous.put(target,target.enabled);
                target.enabled=true;
            }
            return;
        }
        for (Module m : Modules.ALL) {
            if (m == Modules.SAFE || m == Modules.THEME) continue;
            previous.putIfAbsent(m,m.enabled);
            boolean paired = id.equals("autolog") && m == Modules.AUTO_RECONNECT;
            if (running.equals(id)) paired |= companion(id,m.id);
            m.enabled = (m.id.equals(id) || paired) && !Modules.locked(m);
        }
    }

    static boolean activePreset() { return !previous.isEmpty(); }

    static boolean saved(Module m) {
        return !Modules.locked(m) && previous.getOrDefault(m,m.enabled);
    }

    static void emergency() {
        receipt = "";
        if (!running.isEmpty()) {
            aborted = true;
            var listener = Minecraft.getInstance().getConnection();
            if (listener != null && listener.getConnection().getRemoteAddress() instanceof InetSocketAddress a
                    && a.getPort()==25576 && a.getAddress()!=null && a.getAddress().isLoopbackAddress())
                listener.sendCommand("hub");
            running = "";
        }
        previous.clear();
    }
}
