package com.corne.mirage;

import com.corne.mirage.module.Modules;

public class PracticeCheck {
    public static void main(String[] args) {
        Modules.disableAll();
        Modules.ESP.enabled = true;
        for (String id : "autocrystal autoanchor autoxbow autocart autohitweb autodrain chams fullbright aimassist wtap trial velocity reach shieldbreaker breachswap autoeat autoreconnect autototem antiinvis logout nohurtcam hiteffects killeffects structures seedray".split(" ")) {
            Practice.apply(id+"/1");
            assert Modules.byId(id).enabled : id;
            assert Modules.ALL.stream().filter(m -> m.enabled).count()==1;
            assert Practice.saved(Modules.ESP) && !Practice.saved(Modules.byId(id));
        }
        for (var module : Modules.ALL) {
            if (module == Modules.SAFE || module == Modules.THEME || module == Modules.AUTO_LOG) continue;
            Practice.apply(module.id+"/100");
            if(module==Modules.VILLAGER || module==Modules.HP_POT || module==Modules.BUFF_POT){
                // A practice preset must not start a one-shot action.
                assert !module.enabled && Modules.ESP.enabled;
                continue;
            }
            assert module.enabled : module.id;
            assert Modules.ALL.stream().filter(m -> m.enabled).count()==1;
        }
        assert com.corne.mirage.feature.AutoLog.probe();
        assert com.corne.mirage.feature.AutoReconnect.probe();
        Practice.apply("autolog/2");
        assert Modules.AUTO_LOG.enabled && Modules.AUTO_RECONNECT.enabled;
        assert Modules.ALL.stream().filter(m -> m.enabled).count()==2;
        assert !Practice.saved(Modules.AUTO_RECONNECT);
        Practice.apply("spar/2");
        assert Modules.ALL.stream().noneMatch(m -> m.enabled);
        Practice.apply("");
        assert Modules.ESP.enabled;
        Practice.apply("autocart/21",true);
        assert Modules.ESP.enabled && Modules.AUTO_CART.enabled;
        Modules.FULLBRIGHT.enabled=true;
        Practice.apply("autodrain/22",true);
        assert Modules.ESP.enabled && Modules.FULLBRIGHT.enabled && !Modules.AUTO_CART.enabled && Modules.AUTO_DRAIN.enabled;
        Practice.apply("");
        assert !Modules.AUTO_DRAIN.enabled && Modules.ESP.enabled && Modules.FULLBRIGHT.enabled;
        Modules.FULLBRIGHT.enabled=false;
        var blocks=MirageConfig.blocks;
        var entities=MirageConfig.entities;
        Practice.apply("blockesp/12");
        assert Practice.blocks().equals(java.util.Set.of("minecraft:diamond_block"));
        Practice.apply("entityesp/13");
        assert Practice.blocks()==blocks && Practice.entities().equals(java.util.Set.of("minecraft:husk"));
        Practice.apply("");
        assert Practice.entities()==entities;
        Modules.SAFE.enabled=true;
        Practice.apply("reach/3");
        assert !Modules.REACH.enabled && Modules.SAFE.enabled;
        Practice.apply("triggerbot/3");
        assert !Modules.TRIGGERBOT.enabled && Modules.SAFE.enabled;
        for(var module : Modules.inCategory(com.corne.mirage.module.Category.AUTO_COMBAT)){
            Practice.apply(module.id+"/4");
            assert module.enabled && !Modules.locked(module) && Modules.SAFE.enabled : module.id;
        }
        Practice.apply("breachswap/3");
        assert Modules.BREACH_SWAP.enabled && Modules.SAFE.enabled;
        Practice.apply("fullbright/4");
        Practice.emergency();
        Modules.disableAll();
        Practice.apply("fullbright/4");
        Practice.apply("");
        assert !Modules.ESP.enabled && !Modules.FULLBRIGHT.enabled;
        System.out.println("Practice preset checks passed");
    }
}
