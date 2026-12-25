package com.corne.mirage;

import com.mojang.blaze3d.platform.InputConstants;
import com.corne.mirage.module.Module;

/** Store physical button numbers, independent of SDL/GLFW numbering. */
public final class MouseBind {
    private static final int BASE=10000;
    private static int presses;
    private MouseBind(){}
    public static int number(int button){
        if(button==InputConstants.MOUSE_BUTTON_MIDDLE)return 3;
        if(button==InputConstants.MOUSE_BUTTON_LEFT)return 1;
        if(button==InputConstants.MOUSE_BUTTON_RIGHT)return 2;
        return button-InputConstants.MOUSE_BUTTON_LEFT+1;
    }
    public static boolean mouse(int key){return key>=BASE+3 && key<=BASE+32;}
    public static boolean capture(Module m,int button){
        int n=number(button);
        if(n<3 || n>32)return false;
        bind(m,n);
        return true;
    }
    public static void bind(Module m,int n){
        if(n<3 || n>32)throw new IllegalArgumentException("Invalid mouse button");
        m.key=BASE+n;
        m.keyWasDown=false;
    }
    public static boolean matches(int key,int number){return mouse(key) && key==BASE+number;}
    public static String label(int key){return "Mouse "+(key-BASE);}
    public static void press(int button){
        int n=number(button);
        if(n>=3 && n<=32)presses|=1<<(n-1);
    }
    public static int drain(){int bits=presses;presses=0;return bits;}
    public static boolean pressed(int bits,int key){return mouse(key) && (bits & (1<<(key-BASE-1)))!=0;}
}
