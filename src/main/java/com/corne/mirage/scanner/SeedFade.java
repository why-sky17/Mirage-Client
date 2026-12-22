package com.corne.mirage.scanner;

/** The shared tint floor still applies to Block ESP. Only SeedRay fades all the way out. */
public final class SeedFade {
    private SeedFade() {}
    public static int alpha(double distance,int range) {
        if(range==0)return 172;
        if(distance>=range)return 0;
        double near=Math.min(12,range/3.0);
        double t=Math.max(0,(distance-near)/(range-near));
        return (int)Math.round(172*(1-t*t*(3-2*t)));
    }
}
