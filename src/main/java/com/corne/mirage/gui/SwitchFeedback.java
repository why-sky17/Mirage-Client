package com.corne.mirage.gui;

import com.corne.mirage.MirageConfig;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;

/** Start feedback only on explicit actions. Rebuilding or scrolling a menu is silent. */
public final class SwitchFeedback {
    private SwitchFeedback(){}
    private static final long DURATION=105_000_000L;
    private record Motion(float from,float to,long start){
        float at(long now){
            float t=Math.clamp((now-start)/(float)DURATION,0f,1f);
            return from+(to-from)*t*t*(3-2*t);
        }
    }
    private static final Map<Object,Motion> active=new ConcurrentHashMap<>();

    public static void click(){
        if(MirageConfig.clickSounds)AbstractWidget.playButtonClickSound(Minecraft.getInstance().getSoundManager());
    }
    public static void toggle(Object key,boolean on){
        slide(key,on?0:1,on?1:0);
        click();
    }
    static void slide(Object key,float from,float to){
        long now=System.nanoTime();
        active.values().removeIf(m->now-m.start>=DURATION);
        Motion previous=active.get(key);
        active.put(key,new Motion(previous==null?from:previous.at(now),to,now));
    }
    static float position(Object key,float target){
        Motion motion=active.get(key);
        if(motion==null)return target;
        long now=System.nanoTime();
        if(motion.to!=target || now-motion.start>=DURATION){
            active.remove(key,motion);
            return target;
        }
        return motion.at(now);
    }
}
