package com.corne.mirage.scanner;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.phys.Vec3;

/** Snapshot on the game thread. Gizmo emission never consults a changing level. */
record LavaFace(OreTint box, Vec3 flow, boolean falling, double nw, double ne, double sw, double se, int detail) {
    static LavaFace capture(OreTint box, BlockGetter level, BlockPos p, int detail) {
        var fluid=level.getFluidState(p);
        Vec3 flow=fluid.getFlow(level,p);
        boolean falling=fluid.hasProperty(FlowingFluid.FALLING) && fluid.getValue(FlowingFluid.FALLING);
        if((box.hiddenFaces()&1)!=0)return new LavaFace(box,flow,falling,1,1,1,1,detail);
        double h=fluid.getOwnHeight();
        double n=height(level,p.north()),s=height(level,p.south());
        double w=height(level,p.west()),e=height(level,p.east());
        return new LavaFace(box,flow,falling,
            corner(h,n,w,level,p.north().west()),corner(h,n,e,level,p.north().east()),
            corner(h,s,w,level,p.south().west()),corner(h,s,e,level,p.south().east()),detail);
    }

    private static double height(BlockGetter level,BlockPos p) {
        var state=level.getFluidState(p);
        if(LavaSurface.lava(state.getType()))return state.getHeight(level,p);
        return level.getBlockState(p).isSolid() ? -1 : 0;
    }

    private static double corner(double h,double a,double b,BlockGetter level,BlockPos diagonal) {
        return average(h,a,b,a>0 || b>0 ? height(level,diagonal) : -1);
    }

    static double average(double h,double a,double b,double diagonal) {
        double sum=0,weight=0;
        for(double sample:new double[]{h,a,b,diagonal}){
            if(sample>=1)return 1;
            if(sample<0)continue;
            int w=sample>=.8 ? 10 : 1;
            sum+=w*sample;
            weight+=w;
        }
        return sum/weight;
    }

    Vec3 shape(Vec3 v){
        if(v.y==box.y0())return v;
        double height=v.z==box.z0() ? (v.x==box.x0()?nw:ne) : (v.x==box.x0()?sw:se);
        return new Vec3(v.x,box.y0()+height,v.z);
    }

    // Sample the pack's two frames once per tick through the shared texture API.
    record Frames(int[] still,int[] moving){
        static Frames sample(LavaTexture texture,int tick){
            if(texture==null)return null;
            int[] still=new int[256],moving=new int[256];
            var x=new Vec3(1,0,0);
            texture.face(Vec3.ZERO,x,new Vec3(1,0,1),new Vec3(0,0,1),tick,255,
                (a,b,c,d,color)->still[(int)(a.z*16)*16+(int)(a.x*16)]=color&0xffffff);
            texture.face(Vec3.ZERO,x,new Vec3(1,1,0),new Vec3(0,1,0),tick,255,
                (a,b,c,d,color)->moving[(15-(int)(a.y*16))*16+(int)(a.x*16)]=color&0xffffff);
            return new Frames(still,moving);
        }
    }

    // Local +V follows the current projected onto the visible face.
    Vec3 direction(boolean top,boolean xSide){
        if(!top && falling)return new Vec3(0,-1,0);
        if(top)return new Vec3(flow.x,0,flow.z).normalize();
        return xSide ? new Vec3(0,0,flow.z).normalize() : new Vec3(flow.x,0,0).normalize();
    }

    void paint(Vec3 a,Vec3 b,Vec3 c,Vec3 d,int tint,Frames frames,OreTint.FaceSink out){
        boolean flat=a.y==c.y, xSide=a.x==c.x;
        Vec3 dir=flat && a.y==box.y0()?Vec3.ZERO:direction(flat,xSide);
        boolean moving=dir.lengthSqr()>0;
        Vec3 A=shape(a),B=shape(b),C=shape(c),D=shape(d);
        if(frames==null || detail==1 && !moving){
            out.addQuad(A,B,C,D,tint);
            return;
        }
        int size=Math.max(2,detail);
        int[] pixels=moving?frames.moving:frames.still;
        double du=moving?dir.dot(b.subtract(a)):0, dv=moving?dir.dot(d.subtract(a)):1;
        for(int j=0;j<size;j++){
            double t=(double)j/size,next=(double)(j+1)/size;
            Vec3 l=A.lerp(D,t),r=B.lerp(C,t),l2=A.lerp(D,next),r2=B.lerp(C,next);
            for(int i=0;i<size;i++){
                double u=(i+.5)/size-.5,v=(j+.5)/size-.5;
                int col=(int)Math.floor(8+16*(dv*u-du*v))&15;
                int row=(int)Math.floor(8+16*(du*u+dv*v))&15;
                int color=(tint&0xff000000)|pixels[row*16+col];
                double f=(double)i/size,g=(double)(i+1)/size;
                out.addQuad(l.lerp(r,f),l.lerp(r,g),l2.lerp(r2,g),l2.lerp(r2,f),color);
            }
        }
    }
}
