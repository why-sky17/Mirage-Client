package com.corne.mirage.render;

import java.lang.reflect.Method;
import com.corne.mirage.Mirage;

/** Optional EntityCulling integration. Only touch entities submitted for the extra model pass. */
final class AnimationTicks {
    private record Access(Class<?> type, Method culled, Method outside) {}
    private static Access access=resolve();

    private static Access resolve(){
        try{
            var type=Class.forName("dev.tr7zw.entityculling.access.Cullable",false,AnimationTicks.class.getClassLoader());
            return new Access(type,type.getMethod("setCulled",boolean.class),type.getMethod("setOutOfCamera",boolean.class));
        }catch(ClassNotFoundException absent){
            return null;
        }catch(ReflectiveOperationException | LinkageError incompatible){
            Mirage.LOG.warn("EntityCulling animation integration unavailable",incompatible);
            return null;
        }
    }

    static void keepLive(Object entity){
        var api=access;
        if(api==null || !api.type.isInstance(entity))return;
        try{
            // setCulled(false) also grants a short visibility grace period, which expires on its own.
            api.culled.invoke(entity,false);
            api.outside.invoke(entity,false);
        }catch(ReflectiveOperationException failed){
            access=null;
            Mirage.LOG.warn("Could not keep highlighted entities ticking",failed);
        }
    }
}
