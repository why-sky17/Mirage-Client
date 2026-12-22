package com.corne.mirage.scanner;

import com.corne.mirage.scanner.seed.SeedOres;
import java.util.ArrayList;

import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.gizmos.Gizmo;
import net.minecraft.gizmos.GizmoPrimitives;
import net.minecraft.gizmos.Gizmos;

import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.Vec3;

/** Bounded surface mesh for live lava oceans. The extra ring is for neighbour tests only. */
public final class LavaSurface {
    private static final int R=5, N=2*R+1, PLANE=N*N;
    // Bit order matches OreTint.hiddenFaces.
    private static final int[] STEP={PLANE,-PLANE,-N,N,-1,1};
    private static final int ORANGE=0xffff690e;
    static boolean lava(Fluid fluid){
        return fluid==Fluids.LAVA || fluid==Fluids.FLOWING_LAVA;
    }

    private record Shell(BlockPos pos,int hidden){}
    // Each face casts a cone from the eye. Only clip texels against cones
    // that actually intersect this face, then reuse the mesh across frames.
    static VeinMesh.Shadow cone(Vec3 eye,List<Vec3> points){
        Vec3 centre=Vec3.ZERO;
        for(var v:points)centre=centre.add(v.subtract(eye));
        var planes=new ArrayList<Vec3>(4);
        Vec3 last=points.getLast().subtract(eye);
        for(var v:points){
            Vec3 edge=v.subtract(eye);
            var n=last.cross(edge).normalize();
            planes.add(n.dot(centre)<0?n.scale(-1):n);
            last=edge;
        }
        return new VeinMesh.Shadow(centre.normalize(),0,planes);
    }
    static List<VeinMesh.Piece> clip(List<Vec3> points,int tint,Vec3 eye,List<VeinMesh.Shadow> shadows){
        List<VeinMesh.Piece> visible=List.of(new VeinMesh.Piece(points,tint,false));
        for(var shadow:shadows){
            var next=new ArrayList<VeinMesh.Piece>();
            for(var part:visible)VeinMesh.subtract(part,shadow,eye,next);
            if(next.isEmpty())return List.of();
            visible=next;
        }
        return visible;
    }
    private record Sheet(List<VeinMesh.Piece> pieces) implements Gizmo {
        @Override public void emit(GizmoPrimitives out,float fade){
            for(var piece:pieces){
                var p=piece.points();
                int color=net.minecraft.util.ARGB.multiplyAlpha(piece.color(),fade);
                if(p.size()==4)out.addQuad(p.get(0),p.get(1),p.get(2),p.get(3),color);
                else if(p.size()>=3)out.addTriangleFan(p.toArray(Vec3[]::new),color);
            }
        }
    }
    static List<VeinMesh.Piece> mesh(List<LavaFace> cells,LavaFace.Frames frames,Vec3 eye){
        var pieces=new ArrayList<VeinMesh.Piece>();
        var nearer=new ArrayList<VeinMesh.Shadow>();
        for(var face:cells){
            var current=new ArrayList<VeinMesh.Shadow>();
            face.box().faces((a,b,c,d,color)->{
                var corners=List.of(face.shape(a),face.shape(b),face.shape(c),face.shape(d));
                var relevant=new ArrayList<VeinMesh.Shadow>();
                for(var shadow:nearer){
                    var test=new VeinMesh.Piece(corners,color,false);
                    var parts=new ArrayList<VeinMesh.Piece>();
                    VeinMesh.subtract(test,shadow,eye,parts);
                    if(parts.isEmpty())return;
                    if(parts.getFirst()!=test)relevant.add(shadow);
                }
                current.add(cone(eye,corners));
                face.paint(a,b,c,d,color,frames,(p,q,r,s,tint)->
                    pieces.addAll(clip(List.of(p,q,r,s),tint,eye,relevant)));
            },1);
            nearer.addAll(current);
        }
        return pieces;
    }

    static final class Grid {
        final BlockPos min;
        final boolean[] wet=new boolean[N*N*N];
        final boolean[] live=new boolean[wet.length];
        final List<Shell> shell=new ArrayList<>();
        final List<BlockPos> pockets=new ArrayList<>();
        Grid(BlockPos centre){min=centre.offset(-R,-R,-R);}
        void add(int x,int y,int z){add(x,y,z,false);}
        void add(int x,int y,int z,boolean loaded){
            x-=min.getX(); y-=min.getY(); z-=min.getZ();
            if(x>=0 && x<N && y>=0 && y<N && z>=0 && z<N){
                int i=x+N*z+PLANE*y; wet[i]=true; live[i]=loaded;
            }
        }
        void scan(Minecraft mc,SeedOres seed){
            int x0=min.getX(), y0=min.getY(), z0=min.getZ();
            for(int cx=x0>>4;cx<=(x0+N-1)>>4;cx++)for(int cz=z0>>4;cz<=(z0+N-1)>>4;cz++){
                var chunk=mc.level.getChunkSource().getChunk(cx,cz,false);
                if(chunk==null){
                    if(seed!=null)for(var p:seed.lavaIn(cx,cz))add(p.getX(),p.getY(),p.getZ());
                    continue;
                }
                // Loaded dry sections also override predictions.
                for(int cy=y0>>4;cy<=(y0+N-1)>>4;cy++){
                    int i=cy-chunk.getMinSectionY();
                    if(i<0 || i>=chunk.getSections().length)continue;
                    var section=chunk.getSections()[i];
                    if(!section.maybeHas(s->lava(s.getFluidState().getType())))continue;
                    for(int y=Math.max(y0,cy*16);y<Math.min(y0+N,cy*16+16);y++)
                    for(int z=Math.max(z0,cz*16);z<Math.min(z0+N,cz*16+16);z++)
                    for(int x=Math.max(x0,cx*16);x<Math.min(x0+N,cx*16+16);x++)
                        if(lava(section.getFluidState(x&15,y&15,z&15).getType()))add(x,y,z,true);
                }
            }
        }
        void build(){build(SkybaseConfig.LavaMode.BOTH);}
        void build(SkybaseConfig.LavaMode mode){
            if(mode==SkybaseConfig.LavaMode.OFF)return;
            boolean[] seen=new boolean[wet.length];
            int[] queue=new int[wet.length];
            for(int start=0;start<wet.length;start++){
                if(!wet[start] || seen[start])continue;
                int count=1;
                queue[0]=start;
                seen[start]=true;
                for(int j=0;j<count;j++){
                    int i=queue[j];
                    for(int step:STEP){
                        int next=i+step;
                        if(next<0 || next>=wet.length || !wet[next] || seen[next])continue;
                        if(Math.abs(step)==1 && i/N!=next/N || Math.abs(step)==N && i/PLANE!=next/PLANE)continue;
                        seen[next]=true;
                        queue[count++]=next;
                    }
                }
                boolean sea=count>16;
                if(sea && mode==SkybaseConfig.LavaMode.POCKETS || !sea && mode==SkybaseConfig.LavaMode.SEA)continue;
                for(int j=0;j<count;j++){
                    int index=queue[j],x=index%N,z=index/N%N,y=index/PLANE;
                    if(x==0 || x==N-1 || y==0 || y==N-1 || z==0 || z==N-1)continue;
                    int hidden=0;
                    for(int k=0;k<6;k++)if(wet[index+STEP[k]])hidden|=1<<k;
                    if(hidden==63)continue;
                    if(live[index])shell.add(new Shell(min.offset(x,y,z),hidden));
                    else pockets.add(min.offset(x,y,z));
                }
            }
        }
        List<OreTint> surfaces(Vec3 eye){
            var cells=new ArrayList<OreTint>();
            for(var cell:shell){
                var p=cell.pos;
                int alpha=opacity(eye.distanceTo(Vec3.atCenterOf(p)));
                if(alpha<=0)continue;
                int x=p.getX(),y=p.getY(),z=p.getZ();
                cells.add(new OreTint(x,y,z,x+1,y+1,z+1,ORANGE,eye,alpha,cell.hidden));
            }
            return cells;
        }
    }

    static int opacity(double distance){
        return Math.round(42f*(float)Math.clamp(4-distance,0,1));
    }

    public static void show(Minecraft mc,SeedOres seed){
        var eye=mc.gameRenderer.mainCamera().position();
        var grid=new Grid(BlockPos.containing(eye));
        grid.scan(mc,seed);
        grid.build(SkybaseClient.config().lavaMode());
        try(var collecting=mc.collectPerTickGizmos()){
            var cells=new ArrayList<LavaFace>();
            var texture=LavaTexture.current(mc);
            var boxes=grid.surfaces(eye);
            for(var box:boxes){
                var pos=new BlockPos(box.x0(),box.y0(),box.z0());
                cells.add(LavaFace.capture(box,mc.level,pos,16));
            }
            for(var pos:grid.pockets){
                int alpha=opacity(eye.distanceTo(Vec3.atCenterOf(pos)));
                if(alpha==0)continue;
                int x=pos.getX(),y=pos.getY(),z=pos.getZ();
                var box=new OreTint(x,y,z,x+1,y+1,z+1,ORANGE,eye,alpha,0);
                cells.add(new LavaFace(box,Vec3.ZERO,false,1,1,1,1,16));
            }
            if(cells.isEmpty())return;
            cells.sort(java.util.Comparator.comparingDouble(c->c.box().distanceSquared()));
            var pieces=mesh(cells,LavaFace.Frames.sample(texture,mc.player.tickCount),eye);
            if(!pieces.isEmpty())Gizmos.addGizmo(new Sheet(pieces)).setAlwaysOnTop();
        }
    }
}
