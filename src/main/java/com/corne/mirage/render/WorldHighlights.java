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
	private record Cell(int x,int y,int z){}
	private static final Map<Cell,List<BlockPos>> hits=new HashMap<>();
	private static final List<Cell> offsets=new ArrayList<>();
	private static int cursor;
	static {
		for(int x=-2;x<=2;x++) for(int y=-2;y<=2;y++) for(int z=-2;z<=2;z++) offsets.add(new Cell(x,y,z));
		offsets.sort(Comparator.comparingInt(c->c.x*c.x+c.y*c.y+c.z*c.z));
	}
	public static void trial(List<Esp.AabbVolume> marks){trial=List.copyOf(marks);}
	public static void tick(Minecraft mc){
		var level=mc.level;
		if(level==null || !Mirage.active(Modules.TRIAL) || !(MirageConfig.trialSpawners ||
				MirageConfig.trialNormalVaults || MirageConfig.trialOminousVaults))trial=List.of();
		boolean on=level!=null && mc.player!=null && Mirage.active(Modules.BLOCK_ESP) && !com.corne.mirage.Practice.blocks().isEmpty();
		if(!on || world!=level || !ids.equals(com.corne.mirage.Practice.blocks())){
			hits.clear();wanted.clear();blocks=List.of();cursor=0;
			world=on?level:null;
			ids=on?Set.copyOf(com.corne.mirage.Practice.blocks()):Set.of();
			if(!on)return;
			for(Block b:BuiltInRegistries.BLOCK)
				if(ids.contains(BuiltInRegistries.BLOCK.getKey(b).toString())) wanted.add(b);
		}
		BlockPos center=mc.player.blockPosition();
		int cx=center.getX()>>4,cy=center.getY()>>4,cz=center.getZ()>>4;
		hits.keySet().removeIf(k->Math.abs(k.x-cx)>2 || Math.abs(k.y-cy)>2 || Math.abs(k.z-cz)>2
				|| !level.hasChunk(k.x,k.z));
		for(int n=0;n<8;n++){
			var d=offsets.get(cursor++%offsets.size());
			var key=new Cell(cx+d.x,cy+d.y,cz+d.z);
			hits.remove(key);
			if(!level.hasChunk(key.x,key.z))continue;
			var chunk=level.getChunk(key.x,key.z);
			int index=key.y-chunk.getMinSectionY();
			if(index<0 || index>=chunk.getSections().length)continue;
			var section=chunk.getSections()[index];
			if(!section.maybeHas(state->wanted.contains(state.getBlock())))continue;
			var found=new ArrayList<BlockPos>();
			for(int i=0;i<4096;i++){
				int x=i&15,z=(i>>4)&15,y=i>>8;
				if(!wanted.contains(section.getBlockState(x,y,z).getBlock()))continue;
				found.add(new BlockPos(key.x*16+x,key.y*16+y,key.z*16+z));
			}
			if(!found.isEmpty()){
				if(found.size()>512){
					found.sort(Comparator.comparingDouble(center::distSqr));
					found=new ArrayList<>(found.subList(0,512));
				}
				hits.put(key,found);
			}
		}
		var nearest=new PriorityQueue<BlockPos>(Comparator.comparingDouble((BlockPos p)->center.distSqr(p)).reversed());
		for(var positions:hits.values()) for(var p:positions){
			double dist=center.distSqr(p);
			if(dist>1024 || nearest.size()>=512 && dist>=center.distSqr(nearest.peek()))continue;
			if(nearest.size()==512)nearest.poll();
			nearest.add(p);
		}
		var frame=new ArrayList<BlockPos>();
		while(!nearest.isEmpty())frame.add(nearest.poll());
		blocks=List.copyOf(frame);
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
			OreTint.collect(boxes,List.of(),eye,32);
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
