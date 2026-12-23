package com.corne.mirage.feature;

import java.util.HashSet;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.Fluids;

/** Track local bucket placements independently of module toggles and cancelled combos. */
public final class PlacedWater {
    private static final java.util.Map<Level,PlacedWater> worlds=new java.util.WeakHashMap<>();
    private final Set<BlockPos> sources=new HashSet<>();

    public static void record(Level level,BlockPos pos){
        var fluid=level.getFluidState(pos);
        if(fluid.isSource() && fluid.is(Fluids.WATER))
            worlds.computeIfAbsent(level,k->new PlacedWater()).add(pos);
    }
    static void refresh(Level level){
        var tracked=worlds.get(level);
        if(tracked!=null)tracked.retain(pos->{
            if(!level.hasChunkAt(pos))return true;
            var fluid=level.getFluidState(pos);
            return fluid.isSource() && fluid.is(Fluids.WATER);
        });
    }
    static boolean owns(Level level,BlockPos pos){
        var tracked=worlds.get(level);
        return tracked!=null && tracked.contains(pos);
    }
    void add(BlockPos pos){sources.add(pos.immutable());}
    void retain(Predicate<BlockPos> present){sources.removeIf(present.negate());}
    boolean contains(BlockPos pos){return sources.contains(pos);}
}
