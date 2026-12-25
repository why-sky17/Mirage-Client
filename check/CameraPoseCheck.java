package com.corne.mirage.feature;

public final class CameraPoseCheck {
    public static void main(String[] args){
        assert CameraPose.awayYaw(721,0,-1)==720;
        assert CameraPose.awayYaw(-539,0,1)==-540;
        assert CameraPose.awayYaw(361,0,0)==361;
        assert CameraPose.nearestYaw(179,-179)==181;
        assert CameraPose.nearestYaw(-179,179)==-181;
        for(int from=-1440;from<=1440;from++)for(int target=-180;target<=180;target++){
            float yaw=CameraPose.nearestYaw(from,target);
            assert Math.abs(yaw-from)<=180 && (yaw-target)%360==0;
        }
        for(int direction:new int[]{-1,1}){
            float previous=0;
            for(int ms=0;ms<=145;ms++){
                var pose=CameraPose.easeOffset(181,90*direction,-2,-90*direction,ms,145);
                float pitch=direction*pose.pitch();
                assert pitch>=previous && pitch-previous<1;
                if(ms==0)assert pose.yaw()==179 && pitch==0;
                previous=pitch;
            }
            assert previous==90;
        }
        assert CameraPose.easeOffset(12,5,0,85,130,130).equals(new CameraPose(12,5));
        assert CameraPose.easeOffset(16,0,0,90,65,130).equals(new CameraPose(16,45));
        for(int frame=0;frame<=100;frame++){
            float fraction=frame/100f;
            var shown=CameraPose.forward(170,15,20,40,fraction);
            var next=CameraPose.forward(shown.yaw(),shown.pitch(),-40,-60,0);
            assert shown.equals(next);
        }
        assert CameraPose.forward(170,15,20,40,.5f).equals(new CameraPose(180,35));
        for(String phase:new String[]{"cover","detonate"}){
            assert CameraPose.abandoned(phase,false,true,true);
            assert !CameraPose.abandoned(phase,true,false,false);
        }
        for(String phase:new String[]{"xbowCart","light","shoot"}){
            assert CameraPose.abandoned(phase,true,false,true);
            assert !CameraPose.abandoned(phase,false,true,false);
        }
        assert CameraPose.abandoned("cart",true,true,false);
        assert !CameraPose.abandoned("cart",false,false,true);
        assert !CameraPose.abandoned("",false,false,false);
        System.out.println("Camera continuity and cancellation checks passed");
    }
}
