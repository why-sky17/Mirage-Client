package com.corne.mirage.render;

import java.util.*;
import net.minecraft.core.BlockPos;

/** Per-type nearest hits. A busy palette cannot evict rare types from the frame. */
final class BlockMatches<T> {
	private static final int PER_TYPE=256, FRAME=1024;
	private final BlockPos center;
	private final Comparator<BlockPos> order;
	private final Map<T,NavigableSet<BlockPos>> groups=new LinkedHashMap<>();

	BlockMatches(BlockPos center){
		this.center=center;
		order=Comparator.comparingDouble((BlockPos p)->center.distSqr(p)).thenComparingLong(BlockPos::asLong);
	}
	static int radius(int setting,int renderChunks){
		int limit=Math.clamp(renderChunks,1,1024);
		return 16*(setting<=0?limit:Math.min(setting,limit));
	}
	boolean accepts(T type,int minDistanceSquared){
		var group=groups.get(type);
		return group==null || group.size()<PER_TYPE || minDistanceSquared<=center.distSqr(group.last());
	}
	void offer(T type,int x,int y,int z,int range){
		int dx=x-center.getX(),dy=y-center.getY(),dz=z-center.getZ();
		int distance=dx*dx+dy*dy+dz*dz;
		if(distance>range*range || !accepts(type,distance))return;
		var group=groups.computeIfAbsent(type,k->new TreeSet<>(order));
		group.add(new BlockPos(x,y,z));
		if(group.size()>PER_TYPE)group.pollLast();
	}
	List<BlockPos> results(){
		if(groups.isEmpty())return List.of();
		var result=new ArrayList<BlockPos>();
		var pending=new ArrayDeque<Iterator<BlockPos>>();
		for(var group:groups.values())pending.add(group.iterator());
		while(!pending.isEmpty() && result.size()<FRAME){
			var it=pending.remove();
			result.add(it.next());
			if(it.hasNext())pending.add(it);
		}
		return List.copyOf(result);
	}
}
