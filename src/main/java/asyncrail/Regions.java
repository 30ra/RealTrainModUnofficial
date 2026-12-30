// SPDX-License-Identifier: LGPL-3.0-only
// Copyright (c) 2026 RTMU Optimization contributors.

package asyncrail;

import asyncrail.Packing.Packed;
import asyncrail.mixin.DrawView;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import com.portofino.realtrainmodunofficial.client.ShaderCompat;
import net.minecraft.client.renderer.*;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL31C;
import java.lang.ref.WeakReference;
import java.util.*;
import java.util.concurrent.*;

/** Client-thread ownership for all VBOs. Workers concatenate immutable, finished attribute data only. */
public final class Regions {
    private static final int BUDGET=24<<20;
    private static final Executor worker=AsyncRail.worker("RTMU section assembly",2);
    private static final Map<VertexBuffer,Piece> pieces=new LinkedHashMap<>(64,.75f,true);
    private static final Map<Integer,WeakReference<Packed>> shared=new HashMap<>();
    private static final Map<Key,Page> pages=new LinkedHashMap<>(64,.75f,true);
    private static final Map<VertexBuffer,Run> runs=new IdentityHashMap<>();
    private static final Set<VertexBuffer> consumed=Collections.newSetFromMap(new IdentityHashMap<>());
    private static GroupProgram multi,instanced;
    private static ShaderInstance current;
    private static boolean blocked;
    private static int frame,cpu,gpu,uploads;
    private static final class Piece {
        final Packed shape;
        VertexBuffer previous;
        int seen,age;
        Piece(Packed shape){this.shape=shape;}
    }
    private record Key(List<VertexBuffer> order){}
    private static final class Page {
        int used;
        final int bytes;
        CompletableFuture<byte[]> ready;
        VertexBuffer vbo;
        VboTransfer partial;
        Page(int size,CompletableFuture<byte[]> future){bytes=size;ready=future;used=frame;}
        void close(){if(vbo!=null)vbo.close(); if(ready!=null)ready.cancel(false); if(partial!=null)partial.close();}
    }
    private record Run(VertexBuffer[] order,Matrix4f[] transforms,int[] limits,VertexBuffer batch,Packed repeated){}

    static Packed intern(Packed p){
        if(!Features.instances)return p;
        int key=31*Arrays.hashCode(p.bytes())+Arrays.hashCode(p.elements());
        var ref=shared.get(key);
        Packed old=ref==null?null:ref.get();
        if(old!=null && old.type()==p.type() && old.state().equals(p.state())
                && Arrays.equals(old.bytes(),p.bytes()) && Arrays.equals(old.elements(),p.elements()))return old;
        if(shared.size()>=4096)shared.clear();
        shared.put(key,new WeakReference<>(p));
        return p;
    }
    static void track(VertexBuffer vbo,Packed p){
        if(!Features.cache || blocked || p.size()>BUDGET/2)return;
        while(cpu+p.size()>BUDGET || pieces.size()>=2048){
            var it=pieces.values().iterator();
            cpu-=it.next().shape.size();it.remove();
        }
        pieces.put(vbo,new Piece(intern(p)));
        cpu+=p.size();
    }
    static void tick(){
        ++frame; uploads=0;end();
        if((frame&15)!=0)return;
        pieces.entrySet().removeIf(e->{
            if(!e.getKey().isInvalid())return false;
            cpu-=e.getValue().shape.size();return true;
        });
        pages.entrySet().removeIf(e->{
            var page=e.getValue();
            if(frame-page.used<=120 && e.getKey().order.stream().allMatch(v->!v.isInvalid() && pieces.containsKey(v)))return false;
            gpu-=page.bytes;page.close();return true;
        });
    }
    static void clear(){
        end();pieces.clear();shared.clear();cpu=0;gpu=0;
        pages.values().forEach(Page::close);pages.clear();
        resetPrograms();
        blocked=false;
    }
    private static void resetPrograms(){
        if(multi!=null)multi.close();
        if(instanced!=null)instanced.close();
        multi=null;instanced=null;current=null;
    }
    public static void end(){runs.clear();consumed.clear();}
    private static void fail(RuntimeException e){
        blocked=true; runs.clear();
        System.getLogger("AsyncRail").log(System.Logger.Level.WARNING,
            "Experimental rail rendering disabled until cache reset",e);
    }

    public static void plan(RenderType type,ShaderInstance shader,List<?> draws){
        end();
        if(!Geometry.extras || !Features.cache || blocked || draws.isEmpty() || draws.size()>4096 ||
           pieces.isEmpty())return;
        try{
            if(ShaderCompat.active() || type.mode()!=VertexFormat.Mode.TRIANGLES ||
                type.format()!=DefaultVertexFormat.NEW_ENTITY ||
                shader!=GameRenderer.getRendertypeEntityCutoutShader() || shader==null ||
                !GL.getCapabilities().OpenGL32)return;
            if(current!=shader){resetPrograms();current=shader;}
            prepare(draws,type);
        }catch(RuntimeException unsupported){fail(unsupported);}
    }
    private static void prepare(List<?> draws,RenderType type){
        int n=draws.size();
        var ids=new VertexBuffer[n];
        var mats=new Matrix4f[n];
        Packed[] shapes=new Packed[n];
        int[] sizes=new int[n],age=new int[n];
        Set<VertexBuffer> unique=Collections.newSetFromMap(new IdentityHashMap<>());
        int anchor=-1;
        for(int i=0;i<n;i++){
            DrawView view=(DrawView)draws.get(i);
            VertexBuffer id=ids[i]=view.asyncrailVbo();
            Matrix4f mat=mats[i]=view.asyncrailPose();
            if(!unique.add(id)){end();return;}
            Piece piece=pieces.get(id);
            if(piece==null || id.isInvalid() || view.asyncrailNormal()!=null ||
               piece.shape.type()!=type || !mat.isFinite())continue;
            Packed p=piece.shape;
            shapes[i]=p;
            sizes[i]=p.state().indexCount();
            if(i==0 || shapes[i-1]==null || anchor<0 || !local(mats[anchor],mat)){
                anchor=i;
                piece.age=0;
            }else{
                piece.age=(piece.previous==ids[i-1] && frame-piece.seen==1)?Math.min(90,piece.age+1):1;
                piece.previous=ids[i-1];
                age[i]=piece.age;
            }
            piece.seen=frame;
        }
        for(var span:Partition.solve(sizes,shapes,age,Features.regions,Features.instances)){
            int a=span.first(),b=span.end();
            if(b-a<2)continue;
            var order=Arrays.copyOfRange(ids,a,b);
            var poses=Arrays.copyOfRange(mats,a,b);
            int[] limits=new int[b-a];
            int total=0;
            for(int i=a;i<b;i++)limits[i-a]=total+=sizes[i];
            VertexBuffer page=null;
            if(!span.instance()){
                page=request(List.of(order),List.of(Arrays.copyOfRange(shapes,a,b)),total*36);
                if(page==null)continue;
            }
            runs.put(ids[a],new Run(order,poses,limits,page,span.instance()?shapes[a]:null));
        }
    }
    private static boolean local(Matrix4f a,Matrix4f b){
        double x=a.m30()-b.m30(),y=a.m31()-b.m31(),z=a.m32()-b.m32();
        return x*x+y*y+z*z<=64*64;
    }
    static byte[] combine(List<Packed> data,int bytes){
        byte[] out=new byte[bytes];
        int offset=0;
        for(var p:data){
            byte[] vertices=Geometry.expand(p);
            System.arraycopy(vertices,0,out,offset,vertices.length);
            offset+=vertices.length;
        }
        if(offset!=bytes)throw new IllegalArgumentException("Section size mismatch");
        return out;
    }
    private static VertexBuffer request(List<VertexBuffer> ids,List<Packed> data,int bytes){
        Key key=new Key(ids);
        Page page=pages.get(key);
        if(page==null){
            if(pages.size()>=128 || gpu+bytes>BUDGET || uploads>0 || bytes<=0 || bytes>65535*36)return null;
            try{
                var future = CompletableFuture.supplyAsync(()->combine(data,bytes),worker);
                pages.put(key,new Page(bytes,future));gpu+=bytes;uploads++;
            }catch(RejectedExecutionException busy){ /* use original this frame */ }
            return null;
        }
        page.used=frame;
        if(page.vbo!=null)return page.vbo;
        if(!page.ready.isDone() || uploads>0 || !UploadBudget.available())return null;
        byte[] dataBytes=page.ready.join();
        int count=dataBytes.length/36;
        var state=new MeshData.DrawState(DefaultVertexFormat.NEW_ENTITY,count,count,
                VertexFormat.Mode.TRIANGLES,VertexFormat.IndexType.least(count));
        Packed packed=new Packed(data.getFirst().type(),state,dataBytes);
        uploads++;
        if(page.partial!=null || VboTransfer.supports(packed)) {
            if(page.partial==null)page.partial=new VboTransfer(packed);
            page.vbo=page.partial.step();
            if(page.vbo==null)return null;
            page.partial.close();
            page.partial=null;
        }else page.vbo=Packing.buffer(packed);
        page.ready=null;
        return page.vbo;
    }

    public static boolean draw(VertexBuffer id){
        if(!Geometry.extras)return false;
        if(consumed.remove(id))return true;
        Run run=runs.remove(id);
        if(run==null || blocked)return false;
        boolean success=false;
        try{
            for(var member:run.order)if(member.isInvalid())return false;
            if(run.batch!=null && run.batch.isInvalid())return false;
            if(run.transforms==null){
                run.batch.bind();run.batch.draw();return true;
            }
            if(run.repeated!=null){
                if(instanced==null)instanced=new GroupProgram(current.getId(),true);
                var p=run.repeated;
                int indexType=p.elements()==null?RenderSystem.getSequentialBuffer(VertexFormat.Mode.TRIANGLES).type().asGLType:
                        p.state().indexType().asGLType;
                success=instanced.render(run.transforms,null,()->GL31C.glDrawElementsInstanced(
                        GL31C.GL_TRIANGLES,p.state().indexCount(),indexType,0L,run.order.length));
            }else{
                if(multi==null)multi=new GroupProgram(current.getId(),false);
                success=multi.render(run.transforms,run.limits,()->{
                    run.batch.bind();run.batch.draw();
                });
            }
        }catch(RuntimeException failure){fail(failure);}
        finally{if(run.batch!=null)id.bind();}
        if(success)for(int i=1;i<run.order.length;i++)consumed.add(run.order[i]);
        return success;
    }
}
