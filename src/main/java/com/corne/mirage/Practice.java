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
    private static final Set<String> PREVIEWS = Set.of("hitbox","triggerbot","esp","tracers","freecam","nobob",
        "sprint","pingspoof","watermark","arraylist","shieldbar","armoralert");
    private static final Set<String> SWINGS = Set.of("reach","hitbox","breachswap","shieldbreaker","wtap",
        "aimassist","hiteffects","killeffects","shieldbar");
    private static int age, level = -1;
    private static boolean aborted;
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
    private static String last = "";

    static void tick(Minecraft mc) {
        String state = "", mine = "", run = "";
        var listener = mc.getConnection();
        if (listener != null && mc.level != null && mc.player != null
                && listener.getConnection().getRemoteAddress() instanceof InetSocketAddress address
                && address.getPort() == 25576 && address.getAddress() != null && address.getAddress().isLoopbackAddress()) {
            var team = mc.level.getScoreboard().getPlayerTeam("ring_auto");
            if (team != null) {
                state = team.getPlayerPrefix().getString();
                String suffix = team.getPlayerSuffix().getString();
                if (suffix.startsWith("mine/")) mine = suffix;
                if (suffix.matches("run/[0-9]{1,3}")) run = suffix;
            }
        }
        com.corne.mirage.scanner.SkybaseClient.practiceMine(mine);
        // Keep the temporary retry permission until the disconnect screen is dismissed or the retry starts.
        if (running.isEmpty() && state.isEmpty() && last.startsWith("autoreconnect/")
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
        apply(state);
        if (!running.isEmpty() && ++age == 18 && listener != null) {
            String result = sample(mc);
            listener.sendCommand("ring sample " + state.split("/")[1] + " " + result);
        }
    }

    private static String sample(Minecraft mc) {
        var module = Modules.byId(running);
        if (module == null || !Mirage.active(module)) return "locked";
        if (running.equals("autolog")) return com.corne.mirage.feature.AutoLog.probe() ? "logic" : "failed";
        if (running.equals("autoreconnect")) return com.corne.mirage.feature.AutoReconnect.probe() ? "logic" : "failed";
        if (running.equals("sprint")) return mc.player.isSprinting() ? "sprinting" : "failed";
        if (!SWINGS.contains(running)) return "enabled";
        var p = mc.player;
        if (p == null || mc.gameMode == null || mc.gui.screen() != null || p.isUsingItem() || !p.isAlive()) return "busy";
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

    static void apply(String state) {
        if (state.equals(last)) return;
        last = state;
        String id = state.split("/",2)[0];
        if (!DRILLS.contains(id) && !PREVIEWS.contains(id)) {
            previous.forEach((m,on) -> m.enabled = on);
            previous.clear();
            Modules.enforceSafe();
            return;
        }
        for (Module m : Modules.ALL) {
            if (m == Modules.SAFE || m == Modules.THEME) continue;
            previous.putIfAbsent(m,m.enabled);
            boolean paired = id.equals("autolog") && m == Modules.AUTO_RECONNECT;
            m.enabled = (m.id.equals(id) || paired) && !Modules.locked(m);
        }
    }

    static boolean saved(Module m) {
        return !Modules.locked(m) && previous.getOrDefault(m,m.enabled);
    }

    static void emergency() {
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
