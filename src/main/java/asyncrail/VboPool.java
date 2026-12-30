// SPDX-License-Identifier: LGPL-3.0-only
// Copyright (c) 2026 RTMU Optimization contributors.

package asyncrail;

import asyncrail.mixin.VboAccess;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.platform.GlStateManager;
import com.portofino.realtrainmodunofficial.client.ShaderCompat;
import com.mojang.blaze3d.vertex.VertexBuffer;
import java.util.*;
import static org.lwjgl.opengl.GL32C.*;

/** Only buffers allocated by our partial transfer path are eligible. */
public final class VboPool {
    private static final long CAP=Boolean.getBoolean("asyncrail.disableVboPool")?0:
        Math.clamp(Integer.getInteger("asyncrail.vboPoolMiB",64),0,512)*1024L*1024;
    static final GpuPool<Integer> pool=new GpuPool<>(CAP,4L<<20,8L<<20,
        key->BufferClasses.capacity(key),id->RenderSystem.glDeleteBuffers(id),key->key,key->key);
    private record Owned(GpuPool.Block<Integer> vertex,GpuPool.Block<Integer> index) {}
    private static final Map<VertexBuffer,Owned> live=Collections.synchronizedMap(new WeakHashMap<>());

    static boolean supported(){return pool.enabled() && GpuPools.enter() && !ShaderCompat.active();}

    private static void check() {
        int error=glGetError();
        if(error!=GL_NO_ERROR)throw new IllegalStateException("VBO pool GL error "+error);
    }
    private static void storage(int id,int size) {
        int previous=glGetInteger(GL_COPY_WRITE_BUFFER);
        try {
            glBindBuffer(GL_COPY_WRITE_BUFFER,id);
            glBufferData(GL_COPY_WRITE_BUFFER,size,GL_STATIC_DRAW);
            check();
        }finally{glBindBuffer(GL_COPY_WRITE_BUFFER,previous);}
    }

    private static GpuPool.Block<Integer> allocate(VboAccess target,boolean index,int needed) {
        int original=index?target.asyncrailIndexId():target.asyncrailVertexId();
        int key=BufferClasses.bin(needed);
        if(key<0 || !pool.eligible(key) || !supported()) {
            storage(original,needed);
            return null;
        }
        GpuPool.Block<Integer> reused=pool.acquire(key);
        if(reused!=null && !valid(reused)) {
            RenderSystem.glDeleteBuffers(reused.id());
            reused=null;
        }
        if(reused!=null) {
            int id=reused.id();
            if(index)target.asyncrailIndexId(id);
            else target.asyncrailVertexId(id);
            RenderSystem.glDeleteBuffers(original);
            return reused;
        }
        long start=System.nanoTime();
        int capacity=BufferClasses.capacity(key);
        try {storage(original,capacity);}
        catch(RuntimeException failure) {
            pool.failed(key);
            storage(original,needed);
            return null;
        }
        pool.allocated(key,System.nanoTime()-start);
        return new GpuPool.Block<>(key,original,capacity);
    }

    static void initialize(VertexBuffer vbo,int vertexBytes,int indexBytes) {
        VboAccess access=(VboAccess)vbo;
        GpuPool.Block<Integer> vertex=allocate(access,false,vertexBytes);
        GpuPool.Block<Integer> index=allocate(access,true,indexBytes);
        if(vertex!=null || index!=null)live.put(vbo,new Owned(vertex,index));
    }

    // Other upload paths may change the storage or VAO. Let vanilla own those objects afterwards.
    public static void modified(VertexBuffer vbo){live.remove(vbo);}

    public static void release(VertexBuffer vbo) {
        if(!live.containsKey(vbo))return;
        boolean canRetire=supported();
        Owned owner=live.remove(vbo);
        if(owner==null || !canRetire)return;
        VboAccess access=(VboAccess)vbo;
        if(owner.vertex!=null && owner.vertex.id()==access.asyncrailVertexId() && retire(owner.vertex,access.asyncrailArrayId()))
            access.asyncrailVertexId(-1);
        if(owner.index!=null && owner.index.id()==access.asyncrailIndexId() && retire(owner.index,access.asyncrailArrayId()))
            access.asyncrailIndexId(-1);
    }

    private static boolean valid(GpuPool.Block<Integer> block) {
        if(!glIsBuffer(block.id()))return false;
        int previous=glGetInteger(GL_COPY_WRITE_BUFFER);
        try {
            glBindBuffer(GL_COPY_WRITE_BUFFER,block.id());
            return glGetBufferParameteri64(GL_COPY_WRITE_BUFFER,GL_BUFFER_SIZE)==block.bytes();
        }finally{glBindBuffer(GL_COPY_WRITE_BUFFER,previous);}
    }

    private static boolean retire(GpuPool.Block<Integer> block,int ownVao) {
        int id=block.id();
        if(!glIsBuffer(id))return false;
        // Foreign bindings take the ordinary deletion path. Our own VAO is deleted by vanilla.
        if(glGetInteger(GL_COPY_WRITE_BUFFER)==id || glGetInteger(GL_COPY_READ_BUFFER)==id ||
            glGetInteger(GL_ELEMENT_ARRAY_BUFFER_BINDING)==id && glGetInteger(GL_VERTEX_ARRAY_BINDING)!=ownVao)
            return false;
        if(glGetInteger(GL_ARRAY_BUFFER_BINDING)==id)
            GlStateManager._glBindBuffer(GL_ARRAY_BUFFER,0);
        try{return pool.retire(block);}
        catch(RuntimeException failure){return false;}
    }

    static int preallocate(Integer key) {
        int id=glGenBuffers();
        try{storage(id,BufferClasses.capacity(key));return id;}
        catch(RuntimeException failure){RenderSystem.glDeleteBuffers(id);return 0;}
    }

    static void clear(){pool.clear();live.clear();}
    static void abandon(){pool.abandon();live.clear();}
}
