package com.corne.mirage.feature;

/** Rendered view shared by the camera and the start of an interrupted pan. */
record CameraPose(float yaw,float pitch) {
    // Keep consecutive poses on the same revolution across the atan2 seam.
    static float nearestYaw(float current,float target){
        float delta=(target-current)%360f;
        if(delta>=180)delta-=360;
        if(delta< -180)delta+=360;
        return current+delta;
    }

    static float awayYaw(float current,double opponentX,double opponentZ){
        if(opponentX==0 && opponentZ==0)return current;
        return nearestYaw(current,(float)Math.toDegrees(Math.atan2(opponentX,-opponentZ)));
    }

    // Render only the remaining camera offset. Mouse input stays additive.
    static CameraPose easeOffset(float yaw,float pitch,float dy,float dx,long elapsed,long duration){
        float t=Math.max(0f,Math.min(1f,(float)elapsed/duration));
        float remaining=1-t*t*(3-2*t);
        return new CameraPose(yaw+dy*remaining,Math.max(-90f,Math.min(90f,pitch+dx*remaining)));
    }

    static CameraPose forward(float yaw,float pitch,float deltaYaw,float deltaPitch,float progress){
        return new CameraPose(yaw+deltaYaw*progress,pitch+deltaPitch*progress);
    }

    static boolean abandoned(String phase,boolean anchor,boolean crossbow,boolean cart){
        return switch(phase){
            case "cover","detonate" -> !anchor;
            case "xbowCart","light","shoot" -> !crossbow;
            case "cart" -> !cart;
            default -> false; // Finished turns return to the player. Web and Drain own their cancellation.
        };
    }
}
