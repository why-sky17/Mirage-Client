package com.corne.mirage.render;

import com.corne.mirage.Mirage;
import com.corne.mirage.MirageConfig;
import com.corne.mirage.module.Modules;
import com.corne.mirage.scanner.Esp;
import com.corne.mirage.scanner.OreTint;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.util.ARGB;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.Vec3;

/** Palette checks and world reads stay on the client tick. Publish immutable frame inputs. */
public final class WorldHighlights {
	private WorldHighlights(){}
	private static volatile List<Esp.AabbVolume> trial=List.of();
	private static volatile List<BlockPos> blocks=List.of();
	private static Object world;
	private static Set<String> ids=Set.of();
	private static final Set<Block> wanted=new HashSet<>();
	private record Column(int x,int z){}
	private static final List<Column> columns=new ArrayList<>();
	private static int radius,column,layer;
	private static BlockPos origin;
	private static BlockMatches<Block> sweep;
	private static List<BlockPos> previous=List.of();

	private static void resetScan(){
		column=layer=0;
		sweep=null;
		blocks=previous=List.of();
	}
	private static void resize(int range){
		radius=range;
		columns.clear();
		int chunks=range/16;
		for(int x=-chunks;x<=chunks;x++)for(int z=-chunks;z<=chunks;z++){
			int dx=Math.max(0,Math.abs(x)*16-15),dz=Math.max(0,Math.abs(z)*16-15);
			if(dx*dx+dz*dz<=range*range)columns.add(new Column(x,z));
		}
		columns.sort(Comparator.comparingInt(c->c.x*c.x+c.z*c.z));
		resetScan();
	}
	private static int gap(int coordinate,int section){
		int d=coordinate-section*16;
		return Math.max(0,Math.max(-d,d-15));
	}
	public static void trial(List<Esp.AabbVolume> marks){trial=List.copyOf(marks);}
	public static void tick(Minecraft mc){
		var level=mc.level;
		if(level==null || !Mirage.active(Modules.TRIAL) || !(MirageConfig.trialSpawners ||
				MirageConfig.trialNormalVaults || MirageConfig.trialOminousVaults))trial=List.of();
		boolean on=level!=null && mc.player!=null && Mirage.active(Modules.BLOCK_ESP) && !com.corne.mirage.Practice.blocks().isEmpty();
		if(!on || world!=level || !ids.equals(com.corne.mirage.Practice.blocks())){
			resetScan();wanted.clear();
			world=on?level:null;
			ids=on?Set.copyOf(com.corne.mirage.Practice.blocks()):Set.of();
			if(!on)return;
			for(Block b:BuiltInRegistries.BLOCK)
				if(ids.contains(BuiltInRegistries.BLOCK.getKey(b).toString())) wanted.add(b);
		}
		BlockPos center=mc.player.blockPosition();
		int range=BlockMatches.radius(MirageConfig.blockRange,mc.options.renderDistance().get());
		if(range!=radius)resize(range);
		if(sweep==null || center.distSqr(origin)>Math.max(32,radius/2)*Math.max(32,radius/2)){
			origin=center.immutable();
			sweep=new BlockMatches<>(origin);
			column=layer=0;
		}
		// Traverse loaded columns near-first. Bound both empty palette work and dense scans.
		int budget=1536,full=32;
		while(column<columns.size() && budget>0 && full>0){
			var d=columns.get(column);
			int cx=(origin.getX()>>4)+d.x,cz=(origin.getZ()>>4)+d.z;
			budget--;
			if(!level.hasChunk(cx,cz)){column++;layer=0;continue;}
			var chunk=level.getChunk(cx,cz);
			int base=chunk.getMinSectionY();
			int low=Math.max(base,(origin.getY()-range)>>4);
			int high=Math.min(base+chunk.getSections().length-1,(origin.getY()+range)>>4);
			int dx=gap(origin.getX(),cx),dz=gap(origin.getZ(),cz);
			int cy=origin.getY()>>4;
			while(layer<=2*Math.max(cy-low,high-cy) && full>0 && budget>0){
				int sy=cy+(layer%2==0?layer/2:-(layer+1)/2);
				layer++;
				if(sy<low || sy>high)continue;
				budget--;
				int dy=gap(origin.getY(),sy);
				int min=dx*dx+dy*dy+dz*dz;
				if(min>range*range)continue;
				var section=chunk.getSections()[sy-base];
				if(!section.maybeHas(state->wanted.contains(state.getBlock()) && sweep.accepts(state.getBlock(),min)))continue;
				full--;
				for(int i=0;i<4096;i++){
					int x=i&15,z=(i>>4)&15,y=i>>8;
					var type=section.getBlockState(x,y,z).getBlock();
					if(wanted.contains(type))sweep.offer(type,cx*16+x,sy*16+y,cz*16+z,range);
				}
			}
			if(layer>2*Math.max(cy-low,high-cy)){column++;layer=0;}
		}
		boolean done=column==columns.size();
		var current=sweep.results();
		// Keep distant hits during a refresh, but discard mined and unloaded blocks immediately.
		var frame=new BlockMatches<Block>(center);
		for(var pos:current)include(level,frame,pos);
		if(!done)for(var pos:previous)include(level,frame,pos);
		blocks=frame.results();
		if(done){previous=current;sweep=null;}
	}

	private static void include(net.minecraft.client.multiplayer.ClientLevel level,BlockMatches<Block> frame,BlockPos pos){
		if(!level.hasChunkAt(pos))return;
		var type=level.getBlockState(pos).getBlock();
		if(wanted.contains(type))frame.offer(type,pos.getX(),pos.getY(),pos.getZ(),radius);
	}
	public static boolean sampleDiamond(){
		var level=Minecraft.getInstance().level;
		return level!=null && blocks.stream().anyMatch(pos->pos.getY()==236 && pos.getZ()==0 && Math.abs(pos.getX())==1
				&& level.getBlockState(pos).is(net.minecraft.world.level.block.Blocks.DIAMOND_BLOCK));
	}
	static List<BlockPos> visibleBlocks(){return blocks;}
	static void collect(Vec3 eye){
		if(Mirage.active(Modules.BLOCK_ESP) && !blocks.isEmpty() && MirageConfig.blockStyle!=MirageConfig.Highlight.MODEL){
			var boxes=new ArrayList<Esp.Box>(blocks.size());
			for(var pos:blocks)boxes.add(new Esp.Box(pos,MirageConfig.espColor));
			OreTint.collect(boxes,List.of(),eye,radius);
		}
		if(!Mirage.active(Modules.TRIAL))return;
		for(var mark:trial){
			var box=mark.box();
			if(box.contains(eye))continue;
			int color=mark.argb();
			// Keep the smaller predicted volumes. Emit only front faces to avoid doubled opacity.
			Gizmos.addGizmo((out,fade)->{
				int tint=ARGB.color(Math.round(164*fade),color);
				var a=new Vec3(box.minX,box.minY,box.minZ);var b=new Vec3(box.maxX,box.minY,box.minZ);
				var c=new Vec3(box.maxX,box.minY,box.maxZ);var d=new Vec3(box.minX,box.minY,box.maxZ);
				var e=new Vec3(box.minX,box.maxY,box.minZ);var f=new Vec3(box.maxX,box.maxY,box.minZ);
				var g=new Vec3(box.maxX,box.maxY,box.maxZ);var h=new Vec3(box.minX,box.maxY,box.maxZ);
				if(eye.y>box.maxY)out.addQuad(e,h,g,f,ARGB.srgbLerp(.16f,tint,tint|0xffffff));
				else if(eye.y<box.minY)out.addQuad(a,b,c,d,ARGB.scaleRGB(tint,.45f));
				if(eye.z>box.maxZ)out.addQuad(d,c,g,h,ARGB.scaleRGB(tint,.87f));
				else if(eye.z<box.minZ)out.addQuad(a,e,f,b,ARGB.scaleRGB(tint,.87f));
				if(eye.x>box.maxX)out.addQuad(b,f,g,c,ARGB.scaleRGB(tint,.64f));
				else if(eye.x<box.minX)out.addQuad(a,d,h,e,ARGB.scaleRGB(tint,.64f));
			}).setAlwaysOnTop();
		}
	}
}
