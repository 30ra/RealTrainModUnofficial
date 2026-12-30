// SPDX-License-Identifier: LGPL-3.0-only
// Copyright (c) 2026 RTMU Optimization contributors.
// Modified through 2026-12-30. Uses RTMU rail definition and resource lookup conventions; see CHANGES.md.

package asyncrail;

import com.portofino.realtrainmodunofficial.rail.*;
import java.lang.invoke.*;
import java.nio.file.Path;
import java.util.*;
import java.util.zip.ZipFile;
import jp.ngt.rtm.rail.TileEntityLargeRailCore;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.Vec3;

/** Speculative I/O only. No chunk requests and no game objects accessed from the I/O thread. */
public final class Lookahead {
    private static final Set<RailDefinition> seen=Collections.newSetFromMap(new IdentityHashMap<>());
    private static MethodHandles.Lookup access;
    private static int cursor;
    public static void observe(MethodHandles.Lookup lookup,RailDefinition def){
        if(!Features.prefetch)return;
        access=lookup;
        if(seen.size()<1024)seen.add(def);
    }
    static void reset(){ seen.clear();cursor=0;access=null; }
    static double value(double cosine,double distance,long bytes){
        if(bytes<=0 || bytes>524288 || cosine<0.65 || distance<16 || distance>128)return -1;
        double demand=cosine*cosine*(1-distance/160);
        double benefit=0.35+bytes/45000.0;
        return demand*benefit-(0.15+bytes/250000.0);
    }
    // Match RailCoreBlockEntityRenderer's 1.1.0 lookup even for legacy definitions.
    @SuppressWarnings("deprecation")
    static void scan(){
        if(access==null || seen.size()>=1024 || !Features.prefetch)return;
        try{
            var mc=Minecraft.getInstance();
            var level=mc.level;
            if(level==null || mc.player==null)return;
            var cam=mc.gameRenderer.getMainCamera();
            Vec3 eye=cam.getPosition(),look=mc.player.getLookAngle();
            int range=3+Math.floorMod(cursor++,5);
            int cx=(int)Math.floor(eye.x/16.0+look.x*range);
            int cz=(int)Math.floor(eye.z/16.0+look.z*range);
            var chunk=level.getChunkSource().getChunk(cx,cz,ChunkStatus.FULL,false);
            if(chunk==null)return;
            RailDefinition best=null;
            double score=0,distance=0,angle=0;
            int count=0;
            for(var block:chunk.getBlockEntities().values()){
                if(++count>128)break;
                if(!(block instanceof TileEntityLargeRailCore core) || core.isRemoved())continue;
                var def=RailRegistry.getById(core.getRailDefinitionId());
                if(def==null || seen.contains(def) || def.getModelFile()==null ||
                        !def.getModelFile().toLowerCase(Locale.ROOT).endsWith(".mqo"))continue;
                Vec3 delta=Vec3.atCenterOf(core.getBlockPos()).subtract(eye);
                double d=delta.length(),cos=delta.normalize().dot(look);
                double v=value(cos,d,65536);
                if(v>score){score=v;best=def;angle=cos;distance=d;}
            }
            if(best==null)return;
            seen.add(best);
            Path path=RailPackLoader.resolvePackPath(best.getPackName());
            if(path==null)return;
            var owner=access.lookupClass();
            Class<?> keyClass=Class.forName(owner.getName()+"$ResourceSearchResult",false,owner.getClassLoader());
            Object key=access.findStatic(owner,"findResource",MethodType.methodType(keyClass,String.class,Path.class))
                    .invoke(best.getModelFile(),path);
            if(key==null)return;
            String entry=(String)access.findVirtual(keyClass,"zipEntryName",MethodType.methodType(String.class)).invoke(key);
            Path zip=(Path)access.findVirtual(keyClass,"packPath",MethodType.methodType(Path.class)).invoke(key);
            if(zip==null || entry==null)return;
            var read=access.findStatic(owner,"readText",MethodType.methodType(String.class,keyClass));
            double cos=angle,d=distance;
            Assets.speculate(key,()->{
                try(var file=new ZipFile(zip.toFile())){
                    var resource=file.getEntry(entry);
                    if(resource==null || value(cos,d,resource.getSize())<=0)return null;
                    return Assets.prepare(read,key);
                }catch(Exception ignored){return null;}
            });
        }catch(Throwable failure){
            if(failure instanceof Error error)throw error;
            access=null;
        }
    }
}
