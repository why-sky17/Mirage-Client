package com.corne.mirage.feature;

import java.util.Properties;
import java.util.Arrays;
import java.util.function.IntFunction;

/** One selection per hotbar slot. Effect ids are stable config values. */
public final class PotPlan {
    public enum Effect { NONE, HEAL, SPEED, STRENGTH, FIRE_RESISTANCE, REGENERATION, LEAPING,
        WATER_BREATHING, NIGHT_VISION, INVISIBILITY, SLOW_FALLING, TURTLE_MASTER }
    public enum Variant {
        ANY("Any"), NORMAL("I"), STRONG("II"), LONG("Extended");
        public final String label;
        Variant(String label){this.label=label;}
        public boolean valid(Effect e){
            return switch(this){
                case ANY -> true;
                case NORMAL -> e!=Effect.NONE;
                case LONG -> e!=Effect.NONE && e!=Effect.HEAL;
                case STRONG -> switch(e){
                    case HEAL,SPEED,STRENGTH,REGENERATION,LEAPING,TURTLE_MASTER -> true;
                    default -> false;
                };
            };
        }
        public static Variant parse(String name,Effect e){
            try{var v=valueOf(name);return v.valid(e)?v:ANY;}
            catch(IllegalArgumentException ex){return ANY;}
        }
        public static Variant type(String id){
            return id.startsWith("strong_")?STRONG:id.startsWith("long_")?LONG:NORMAL;
        }
    }
    public final Variant[] hpType=new Variant[9],buffType=new Variant[9];
    public final Effect[] hp=new Effect[9], buffs=new Effect[9];
    public boolean auto,above,gateHp,skipActive;
    public int hpBelow;
    public boolean allowsHeal(float health){return !gateHp || health<hpBelow;}
    public Effect[] neededBuffs(java.util.function.Predicate<Effect> active){
        var needed=buffs.clone();
        if(skipActive)for(int i=0;i<needed.length;i++)
            if(needed[i]!=Effect.NONE && active.test(needed[i]))needed[i]=Effect.NONE;
        return needed;
    }
    public static final int DEFAULT_DELAY=5;
    public int interval,hpInterval;
    public static int swapTicks(int delay){return Math.max(2,(delay+1)/2);}
    private static int delay(Properties p,String key){
        try{return Math.max(1,Math.min(12,Integer.parseInt(p.getProperty(key,"5"))));}
        catch(NumberFormatException e){return DEFAULT_DELAY;}
    }
    public PotPlan(){read(new Properties());}
    public void read(Properties p){
        Arrays.fill(hp,Effect.NONE);
        Arrays.fill(buffs,Effect.NONE);
        for(int i=0;i<9;i++){
            if(Boolean.parseBoolean(p.getProperty("hp.slot."+i,i==7 || i==8?"true":"false")))hp[i]=Effect.HEAL;
            try{
                Effect effect=Effect.valueOf(p.getProperty("buff.slot."+i,"NONE"));
                if(effect!=Effect.HEAL)buffs[i]=effect;
            }catch(IllegalArgumentException ignored){}
            hpType[i]=Variant.parse(p.getProperty("hp.type."+i,"ANY"),hp[i]);
            buffType[i]=Variant.parse(p.getProperty("buff.type."+i,"ANY"),buffs[i]);
        }
        auto=Boolean.parseBoolean(p.getProperty("hp.auto","false"));
        gateHp=Boolean.parseBoolean(p.getProperty("hp.gate","false"));
        skipActive=Boolean.parseBoolean(p.getProperty("buff.skipActive","false"));
        try{hpBelow=Math.max(1,Math.min(20,Integer.parseInt(p.getProperty("hp.below","10"))));}
        catch(NumberFormatException e){hpBelow=10;}
        above=Boolean.parseBoolean(p.getProperty("buff.above","false"));
        hpInterval=delay(p,"hp.interval");
        interval=delay(p,"buff.interval");
        // Old plans always wrote the two-tick default and had no HP timing control.
        if(!p.containsKey("hp.interval") && interval==2)interval=DEFAULT_DELAY;
    }
    public String encode(){
        StringBuilder out=new StringBuilder();
        for(int i=0;i<9;i++){
            out.append("hp.type.").append(i).append('=').append(hpType[i]).append('\n');
            out.append("buff.type.").append(i).append('=').append(buffType[i]).append('\n');
            out.append("hp.slot.").append(i).append('=').append(hp[i]==Effect.HEAL).append('\n');
            out.append("buff.slot.").append(i).append('=').append(buffs[i]).append('\n');
        }
        return out+"hp.interval="+hpInterval+"\nhp.gate="+gateHp+"\nhp.below="+hpBelow+"\nbuff.skipActive="+skipActive+"\nhp.auto="+auto+"\nbuff.above="+above+"\nbuff.interval="+interval+"\n";
    }

    // Reserve all destinations first. Borrow from storage, then unused hotbar slots.
    // Missing buffs are independent. HPPot still requires the requested count.
    public static int[] sources(Effect[] wanted,IntFunction<Effect> at){
        return sources(wanted,at,false);
    }
    public static int[] sources(Effect[] wanted,IntFunction<Effect> at,boolean partial){
        return sources(wanted,null,at,i->Variant.ANY,partial);
    }
    public static int[] sources(Effect[] wanted,Variant[] types,IntFunction<Effect> at,IntFunction<Variant> type,boolean partial){
        int[] from=new int[9];
        Arrays.fill(from,-1);
        boolean[] used=new boolean[36];
        // Reserve exact variants before flexible slots so Any cannot consume the only II.
        for(int pass=0;pass<2;pass++)for(int i=0;i<9;i++){
            Variant need=types==null?Variant.ANY:types[i];
            boolean any=need==Variant.ANY;
            if(wanted[i]==Effect.NONE || any!=(pass==1))continue;
            if(at.apply(i)==wanted[i] && (any || type.apply(i)==need)){from[i]=i;continue;}
            for(int n=9;n<45;n++){
                int j=n%36;
                if(used[j] || (j<9 && wanted[j]!=Effect.NONE) || at.apply(j)!=wanted[i] || !any && type.apply(j)!=need)continue;
                used[j]=true;
                from[i]=j;
                break;
            }
            if(from[i]<0 && !partial)return null;
        }
        return from;
    }
}
