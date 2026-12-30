// SPDX-License-Identifier: LGPL-3.0-only
// Copyright (c) 2026 RTMU Optimization contributors.

package asyncrail;
import static org.lwjgl.opengl.GL32C.*;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import java.nio.*;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL;
import java.util.*;
import java.nio.file.Path;

public class Graphics {
    static native int open();
    static native void close();
    static int module(int kind,String text){
        int m=glCreateShader(kind);glShaderSource(m,text);glCompileShader(m);
        if(glGetShaderi(m,GL_COMPILE_STATUS)==0)throw new AssertionError(glGetShaderInfoLog(m));
        return m;
    }
    static int program(){
        int p=glCreateProgram();
        glAttachShader(p,module(GL_VERTEX_SHADER,"""
          #version 150
          in vec3 Position;
          in vec4 Color;
          uniform mat4 ModelViewMat;
          uniform mat4 ProjMat;
          uniform vec3 tint;
          out vec4 shade;
          void main() {
            gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
            shade=Color*vec4(tint,1);
          }
          """));
        glAttachShader(p,module(GL_FRAGMENT_SHADER,"""
          #version 150
          in vec4 shade;
          uniform vec4 multiplier;
          uniform int enabled;
          out vec4 fragColor;
          void main(){fragColor=enabled==1 ? shade*multiplier : vec4(0);}
          """));
        glBindAttribLocation(p,0,"Position");glBindAttribLocation(p,1,"Color");
        glBindFragDataLocation(p,0,"fragColor");glLinkProgram(p);
        if(glGetProgrami(p,GL_LINK_STATUS)==0)throw new AssertionError(glGetProgramInfoLog(p));
        return p;
    }
    static void clean(){glClearColor(0,0,0,0);glClear(GL_COLOR_BUFFER_BIT);}
    static byte[] pixels(){
        var buf=ByteBuffer.allocateDirect(128*128*4);
        glReadPixels(0,0,128,128,GL_RGBA,GL_UNSIGNED_BYTE,buf);
        byte[] bytes=new byte[buf.remaining()];buf.get(bytes);
        int count=0;
        for(byte b:bytes)if(b!=0)count++;
        if(count<200 || glGetError()!=GL_NO_ERROR)throw new AssertionError("GL error/empty frame "+count);
        return bytes;
    }
    static Packing.Packed mesh(float scale,boolean indexed){
        float[] x={-scale,scale,scale,-scale},y={-scale,-scale,scale,scale};
        var b=Geometry.nativeView(new byte[36*(indexed?4:6)]);
        int[] tri={0,1,2,0,2,3};
        var indices=indexed?new Geometry.Indices(6):null;
        for(int j: indexed?indices.compress(tri):tri){
            int pos=b.position();
            b.putFloat(x[j]).putFloat(y[j]).putFloat(0).putInt(-1);b.position(pos+36);
        }
        var state=new MeshData.DrawState(DefaultVertexFormat.NEW_ENTITY,b.capacity()/36,6,VertexFormat.Mode.TRIANGLES,VertexFormat.IndexType.SHORT);
        return new Packing.Packed(null,state,b.array(),indexed?indices.finish():null,true);
    }
    static void test(){
        glViewport(0,0,128,128);
        int p=program();glUseProgram(p);
        glUniformMatrix4fv(glGetUniformLocation(p,"ProjMat"),false,new Matrix4f().get(new float[16]));
        glUniform4f(glGetUniformLocation(p,"multiplier"),0.9f,0.7f,0.8f,1);
        glUniform3f(glGetUniformLocation(p,"tint"),0.75f,0.5f,0.35f);
        glUniform1i(glGetUniformLocation(p,"enabled"),1);
        Matrix4f[] poses={new Matrix4f().translation(-.55f,.1f,0),new Matrix4f().translation(.1f,-.3f,0),new Matrix4f().translation(.55f,.35f,0)};
        int loc=glGetUniformLocation(p,"ModelViewMat");
        var a=mesh(.18f,false);
        var b=mesh(.18f,true);
        byte[] combined=Regions.combine(List.of(a,b,a),18*36);
        var state=new MeshData.DrawState(DefaultVertexFormat.NEW_ENTITY,18,18,VertexFormat.Mode.TRIANGLES,VertexFormat.IndexType.SHORT);
        try(var original=Packing.buffer(a);var index=Packing.buffer(b);var group=Packing.buffer(new Packing.Packed(null,state,combined));
            var ranges=new GroupProgram(p,false);var inst=new GroupProgram(p,true)){
            clean();original.bind();
            for(var mat:poses){glUniformMatrix4fv(loc,false,mat.get(new float[16]));original.draw();}
            byte[] ref=pixels();
            clean();index.bind();
            for(var mat:poses){glUniformMatrix4fv(loc,false,mat.get(new float[16]));index.draw();}
            if(!Arrays.equals(ref,pixels()))throw new AssertionError("indices");
            System.out.println("Indexed VBO pixel match");
            clean();group.bind();
            if(!ranges.render(poses,new int[]{6,12,18},group::draw) || !Arrays.equals(ref,pixels()))throw new AssertionError("range");
            System.out.println("Three-range VBO pixel match");
            clean();index.bind();
            if(!inst.render(poses,null,()->glDrawElementsInstanced(GL_TRIANGLES,6,GL_UNSIGNED_SHORT,0L,3)) ||
                !Arrays.equals(ref,pixels()) || glGetInteger(GL_CURRENT_PROGRAM)!=p)throw new AssertionError("instances");
            System.out.println("Three instances pixel match, shader restored");
        }
    }
    @SuppressWarnings("unchecked")
    static void staging() throws Exception {
        var field=Packing.class.getDeclaredField("jobs");
        field.setAccessible(true);
        var jobs=(Map<Object,Packing.Job>)field.get(null);
        var part=new Checks.Part();
        var payload=java.util.concurrent.CompletableFuture.completedFuture(List.of(mesh(.5f,false),mesh(.4f,false)));
        for(boolean cancel:List.of(true,false)){
            Packing.tick();
            var job=new Packing.Job(part.rec,2,3,1,payload);
            jobs.put(part,job);
            if(Packing.poll(part,2,3).isPresent() || job.staged().size()!=1)throw new AssertionError("partial upload");
            if(cancel){
                Packing.afterLight(part,true,false);
                if(!job.staged().isEmpty() || !Packing.useOriginal(part))throw new AssertionError("cancel");
            }else{
                Packing.tick();
                var result=Packing.poll(part,2,3).orElseThrow();
                if(result.size()!=2)throw new AssertionError("resume");
                result.forEach(section->section.close());
            }
        }
        System.out.println("GPU budget: two-frame upload, unpublished partial cancellation and resume OK");
    }
    private static Packing.Packed large(boolean quads, boolean indexed) {
        int vertices=quads?70000:72000;
        ByteBuffer bytes=ByteBuffer.allocate(vertices*36).order(ByteOrder.nativeOrder());
        byte[] source=mesh(.18f,false).bytes();
        for(int i=0;i<vertices;i++)bytes.put(source,(i%6)*36,36);
        int count=quads?vertices/4*6:vertices;
        VertexFormat.IndexType type=VertexFormat.IndexType.least(vertices);
        byte[] indices=null;
        if(indexed){
            ByteBuffer e=ByteBuffer.allocate(count*type.bytes).order(ByteOrder.nativeOrder());
            for(int i=0;i<count;i++)e.putInt(count-1-i);
            indices=e.array();
        }
        var state=new MeshData.DrawState(DefaultVertexFormat.NEW_ENTITY,vertices,count,
            quads?VertexFormat.Mode.QUADS:VertexFormat.Mode.TRIANGLES,type);
        return new Packing.Packed(null,state,bytes.array(),indices,true);
    }
    private static ByteBuffer readBuffer(int id,int length) {
        ByteBuffer data=ByteBuffer.allocateDirect(length).order(ByteOrder.nativeOrder());
        glBindBuffer(GL_COPY_READ_BUFFER,id);
        glGetBufferSubData(GL_COPY_READ_BUFFER,0,data);
        glBindBuffer(GL_COPY_READ_BUFFER,0);
        if(glGetError()!=GL_NO_ERROR)throw new AssertionError("buffer readback");
        return data;
    }
    private static VertexBuffer complete(VboTransfer transfer) {
        for(int frame=1;frame<1024;frame++){
            UploadBudget.begin(System.nanoTime());
            VertexBuffer result=transfer.step();
            if(result!=null){
                if(frame<3)throw new AssertionError("not split");
                return result;
            }
        }
        throw new AssertionError("VBO timeout");
    }
    @SuppressWarnings("unchecked")
    static void partialJob() throws Exception {
        var field=Packing.class.getDeclaredField("jobs");field.setAccessible(true);
        var jobs=(Map<Object,Packing.Job>)field.get(null);
        var part=new Checks.Part();
        var payload=java.util.concurrent.CompletableFuture.completedFuture(List.of(large(true,false)));
        for(boolean cancel:List.of(true,false)) {
            var job=new Packing.Job(part.rec,7,8,1,payload);
            jobs.put(part,job);
            UploadBudget.begin(System.nanoTime());
            if(Packing.poll(part,7,8).isPresent() || !job.staged().isEmpty() || job.partial().isEmpty())
                throw new AssertionError("part was published before transfer");
            if(cancel){
                var transfer=job.partial().getFirst();
                var vboField=VboTransfer.class.getDeclaredField("vbo");vboField.setAccessible(true);
                var vbo=(VertexBuffer)vboField.get(transfer);
                int id=((asyncrail.mixin.VboAccess)vbo).asyncrailVertexId();
                Packing.afterLight(part,true,false);
                if(!vbo.isInvalid() || !job.partial().isEmpty() || !Packing.useOriginal(part))
                    throw new AssertionError("partial part cancellation");
            }else {
                java.util.Optional<List<com.portofino.realtrainmodunofficial.client.render.MeshCapture.Section>> result;
                int n=0;
                do {
                    UploadBudget.begin(System.nanoTime());
                    result=Packing.poll(part,7,8);
                    if(result==null || n++>1024)throw new AssertionError("part timeout");
                }while(result.isEmpty());
                if(n<3 || result.get().size()!=1)throw new AssertionError("part not resumed");
                result.get().forEach(com.portofino.realtrainmodunofficial.client.render.MeshCapture.Section::close);
            }
        }
        System.out.println("Packing.poll: large part remains unpublished, light invalidation frees partial GPU storage, resume OK");
    }

    static void partialVbo() throws Exception {
        for(var packed:List.of(large(false,false),large(true,false),large(false,true))) {
            if(!VboTransfer.supports(packed))throw new AssertionError("unsupported");
            try(var transfer=new VboTransfer(packed);var actual=complete(transfer);var original=Packing.buffer(packed)){
                var access=(asyncrail.mixin.VboAccess)actual;
                if(!readBuffer(access.asyncrailVertexId(),packed.bytes().length).equals(ByteBuffer.wrap(packed.bytes())))
                    throw new AssertionError("vertex bytes");
                int count=packed.state().indexCount();
                ByteBuffer elements=readBuffer(access.asyncrailIndexId(),count*4);
                for(int i=0;i<count;i++){
                    int expected=packed.elements()!=null?count-1-i:
                        packed.state().mode()==VertexFormat.Mode.QUADS?i/6*4+new int[]{0,1,2,2,3,0}[i%6]:i;
                    if(elements.getInt()!=expected)throw new AssertionError("element "+i);
                }
                int program=program();glUseProgram(program);
                glUniformMatrix4fv(glGetUniformLocation(program,"ProjMat"),false,new Matrix4f().get(new float[16]));
                glUniformMatrix4fv(glGetUniformLocation(program,"ModelViewMat"),false,new Matrix4f().get(new float[16]));
                glUniform3f(glGetUniformLocation(program,"tint"),1,1,1);
                glUniform4f(glGetUniformLocation(program,"multiplier"),1,1,1,1);
                glUniform1i(glGetUniformLocation(program,"enabled"),1);
                clean();original.bind();original.draw();byte[] ref=pixels();
                clean();actual.bind();actual.draw();
                if(!Arrays.equals(ref,pixels()))throw new AssertionError("partial VBO pixels");
                glUseProgram(0);glDeleteProgram(program);
            }
        }
        try(var transfer=new VboTransfer(large(false,false))){
            UploadBudget.begin(System.nanoTime());
            if(transfer.step()!=null)throw new AssertionError("early publish");
            var field=VboTransfer.class.getDeclaredField("vbo");field.setAccessible(true);
            var partial=(VertexBuffer)field.get(transfer);
            int id=((asyncrail.mixin.VboAccess)partial).asyncrailVertexId();
            transfer.close();
            if(!partial.isInvalid())throw new AssertionError("canceled VBO still exposed");
        }
        System.out.println("Partial VBO: 2.5 MiB streams, implicit triangles/quads and explicit indices, exact bytes/pixels and cancel OK");
    }
    static byte[] png() throws Exception {
        var image=new java.awt.image.BufferedImage(1024,512,java.awt.image.BufferedImage.TYPE_INT_ARGB);
        for(int y=0;y<512;y++)for(int x=0;x<1024;x++)image.setRGB(x,y,((x+y)&255)<<24 | (x&255)<<16 | (y&255)<<8 | (x^y)&255);
        var out=new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(image,"png",out);
        return out.toByteArray();
    }
    static ByteBuffer readTexture(net.minecraft.client.renderer.texture.DynamicTexture texture) {
        texture.bind();
        ByteBuffer data=ByteBuffer.allocateDirect(1024*512*4);
        glPixelStorei(GL_PACK_ALIGNMENT,4);
        glGetTexImage(GL_TEXTURE_2D,0,GL_RGBA,GL_UNSIGNED_BYTE,data);
        if(glGetError()!=GL_NO_ERROR)throw new AssertionError("texture readback");
        return data;
    }
    static void partialTextures() throws Exception {
        var path=Path.of("partial.zip");
        byte[] png=png();
        for(boolean mutate:List.of(false,true)){
            Images.reset();
            long generation=Images.generation();
            java.util.concurrent.CompletableFuture.runAsync(()->Images.decode(path,"a.png",png,generation)).get();
            int frame=0;
            while(Images.pending(path,Set.of("a.png")) && frame++<1024) {
                UploadBudget.begin(System.nanoTime());
                Images.tick();
            }
            if(frame<3 || frame>=1024)throw new AssertionError("texture not staged "+frame);
            var image=Images.consume(Images.open(path,"a.png"));
            var offered=TextureTransfers.class.getDeclaredField("offered");offered.setAccessible(true);
            Object staged=((Map<?,?>)offered.get(null)).get(image);
            if(staged==null)throw new AssertionError("no staged texture");
            var tex=staged.getClass().getDeclaredField("texture");tex.setAccessible(true);
            var old=(net.minecraft.client.renderer.texture.DynamicTexture)tex.get(staged);
            int oldId=old.getId();
            try(var reference=Images.decodeNative(png)){
                if(mutate){image.setPixelRGBA(3,2,0xdeadbeef);reference.setPixelRGBA(3,2,0xdeadbeef);}
                try(var actual=TextureTransfers.take(image);
                    var expected=new net.minecraft.client.renderer.texture.DynamicTexture(
                        Images.decodeNative(png))) {
                    if(mutate){expected.getPixels().setPixelRGBA(3,2,0xdeadbeef);expected.upload();}
                    if((actual==old)==mutate)throw new AssertionError("ownership/fallback");
                    if(!readTexture(actual).equals(readTexture(expected)))throw new AssertionError("texture bytes");
                }
                if(glIsTexture(oldId))throw new AssertionError("texture leaked");
            }
        }
        Images.reset();
        Images.decode(path,"a.png",png,Images.generation());
        UploadBudget.begin(System.nanoTime());Images.tick();
        if(!Images.pending(path,Set.of("a.png")))throw new AssertionError("no pending image");
        Images.reset();
        if(Images.open(path,"a.png")!=null)throw new AssertionError("stale image");
        if(Boolean.getBoolean("asyncrail.pbo") && PixelBuffers.submissions==0)throw new AssertionError("PBO not used");
        System.out.println("Partial texture: 2 MiB exact RGBA, mutation fallback, ownership and reset OK; PBO submissions="+PixelBuffers.submissions);
    }
    static void largeTexture() throws Exception {
        final int width=4096,height=4096,bytes=width*height*4;
        boolean pooled=TexturePool.supported();
        int retained=0;
        long firstAlloc=0;
        for(int pass=0;pass<(pooled?2:1);pass++) {
            int fill=pass==0?0x5a:0xc3;
            var image=new com.mojang.blaze3d.platform.NativeImage(width,height,false);
            long pointer=((asyncrail.mixin.ImageAccess)(Object)image).asyncrailPixels();
            org.lwjgl.system.MemoryUtil.memSet(pointer,fill,bytes);
            TextureTransfers.Prepared transfer=java.util.concurrent.CompletableFuture.supplyAsync(()->TextureTransfers.prepare(image)).get();
            if(transfer==null)throw new AssertionError("4K texture rejected");
            try(transfer){
                int frame=0;
                while(transfer.pending() && frame++<4096){
                    UploadBudget.begin(System.nanoTime());
                    transfer.step();
                }
                if(frame<3 || frame>=4096)throw new AssertionError("4K transfer did not split: "+frame);
                var stagedField=transfer.getClass().getDeclaredField("texture");stagedField.setAccessible(true);
                Object staged=stagedField.get(transfer);
                TextureTransfers.offer(image,transfer);
                try(var texture=TextureTransfers.take(image)){
                    if(texture!=staged || texture.getPixels()!=image)throw new AssertionError("4K ownership");
                    if(pooled) {
                        int owner=backing(texture);
                        if(pass==0){retained=owner;firstAlloc=TexturePool.pool.allocations;}
                        else if(retained!=owner || TexturePool.pool.allocations!=firstAlloc)
                            throw new AssertionError("4K storage not reused");
                    }
                    texture.bind();
                    ByteBuffer buffer=ByteBuffer.allocateDirect(bytes);
                    glGetTexImage(GL_TEXTURE_2D,0,GL_RGBA,GL_UNSIGNED_BYTE,buffer);
                    for(int i=0;i<bytes;i++)if(buffer.get(i)!=(byte)fill)throw new AssertionError("4K pixel "+i);
                    if(glGetError()!=GL_NO_ERROR)throw new AssertionError("4K readback");
                }
                System.out.println("4096x4096 texture: all 64 MiB RGBA matched after "+frame+" simulated frame iterations (software GL)");
            }finally{image.close();}
            if(pooled)drain(TexturePool.pool);
        }
        if(pooled)System.out.println("4096x4096 texture pool: same 64 MiB backing, zero additional storage allocations");
        TextureTransfers.reset();
    }
    static void drain(GpuPool<?> pool) {
        glFlush();
        for(int i=0;i<1024 && pool.pending()>0;i++)pool.tick();
        if(pool.pending()!=0)throw new AssertionError("retirement fence timeout");
    }

    static void vboPool() {
        if(!VboPool.supported())return;
        VboPool.clear();
        var original=large(false,false);
        int vertex,index;
        VertexBuffer old;
        long misses=VboPool.pool.misses;
        try(var transfer=new VboTransfer(original)){
            old=complete(transfer);
            var access=(asyncrail.mixin.VboAccess)old;
            vertex=access.asyncrailVertexId();
            index=access.asyncrailIndexId();
            old.bind();
            old.close();
            if(!old.isInvalid() || VboPool.pool.pending()!=2 || !glIsBuffer(vertex) || !glIsBuffer(index))
                throw new AssertionError("VBO retirement/old reference");
        }
        drain(VboPool.pool);
        long allocations=VboPool.pool.allocations,hits=VboPool.pool.hits;
        var replacement=large(false,false);
        replacement.bytes()[0]=(byte)(replacement.bytes()[0]^0x33);
        try(var transfer=new VboTransfer(replacement);var fresh=complete(transfer)){
            var access=(asyncrail.mixin.VboAccess)fresh;
            if(access.asyncrailVertexId()!=vertex || access.asyncrailIndexId()!=index
                || VboPool.pool.hits!=hits+2 || VboPool.pool.allocations!=allocations
                || !old.isInvalid() || fresh.isInvalid())throw new AssertionError("VBO storage reuse");
            if(!readBuffer(vertex,replacement.bytes().length).equals(ByteBuffer.wrap(replacement.bytes())))
                throw new AssertionError("VBO old contents");
        }
        if(VboPool.pool.misses<misses+2)throw new AssertionError("miss accounting");
        VboPool.clear();
        if(glIsBuffer(vertex) || glIsBuffer(index) || VboPool.pool.bytes()!=0)
            throw new AssertionError("VBO pool eviction");
        try(var transfer=new VboTransfer(original)){
            var offthread=complete(transfer);
            var access=(asyncrail.mixin.VboAccess)offthread;
            int v=access.asyncrailVertexId(),i=access.asyncrailIndexId();
            try {
                java.util.concurrent.CompletableFuture.runAsync(offthread::close).join();
                throw new AssertionError("vanilla off-thread close should refuse");
            }catch(java.util.concurrent.CompletionException expected) {
                if(!(expected.getCause() instanceof IllegalStateException))throw expected;
            }
            if(!glIsBuffer(v) || !glIsBuffer(i))throw new AssertionError("worker touched GL");
            offthread.close();
            if(!offthread.isInvalid() || glIsBuffer(v) || glIsBuffer(i) || VboPool.pool.pending()!=0)
                throw new AssertionError("ordinary render-thread VBO release");
        }
        System.out.println("VBO pool: fresh Java/VAO ownership, exact reused vertex/index IDs, no new storage allocation, overwrite/reset and vanilla thread guard OK");
    }

    static int backing(net.minecraft.client.renderer.texture.DynamicTexture texture) throws Exception {
        var field=TexturePool.class.getDeclaredField("live");field.setAccessible(true);
        Object owned=((Map<?,?>)field.get(null)).get(texture);
        if(owned==null)throw new AssertionError("no hidden texture storage");
        var storage=owned.getClass().getDeclaredField("storage");storage.setAccessible(true);
        return storage.getInt(owned);
    }
    static net.minecraft.client.renderer.texture.DynamicTexture pooledImage(int fill) {
        var image=new com.mojang.blaze3d.platform.NativeImage(1024,512,false);
        long address=((asyncrail.mixin.ImageAccess)(Object)image).asyncrailPixels();
        org.lwjgl.system.MemoryUtil.memSet(address,fill,1024*512*4L);
        var transfer=TextureTransfers.prepare(image);
        if(transfer==null)throw new AssertionError("texture stage");
        int frame=0;
        while(transfer.pending() && frame++<1024){
            UploadBudget.begin(System.nanoTime());
            transfer.step();
        }
        if(frame>=1024)throw new AssertionError("texture transfer timeout");
        TextureTransfers.offer(image,transfer);
        return TextureTransfers.take(image);
    }
    static void texturePool() throws Exception {
        if(!TexturePool.supported())return;
        TextureTransfers.reset();
        int storage,view;
        var key=new TexturePool.Size(1024,512);
        TexturePool.pool.acquire(key);
        TexturePool.pool.acquire(key);
        TexturePool.pool.allocated(key,25_000);
        for(int f=0;f<10;f++)TexturePool.pool.tick();
        var warm=TexturePool.pool.candidate(1_000_000);
        if(warm==null)throw new AssertionError("texture prewarm candidate");
        TexturePool.pool.warm(warm,TexturePool::preallocate);
        if(TexturePool.pool.pending()!=1)throw new AssertionError("texture warm fence");
        drain(TexturePool.pool);
        long warmedAllocations=TexturePool.pool.allocations;
        var first=pooledImage(0x12);
        if(TexturePool.pool.allocations!=warmedAllocations)throw new AssertionError("warm texture unused");
        storage=backing(first);view=first.getId();
        if(storage==view)throw new AssertionError("view aliases owner name");
        first.close();
        if(glIsTexture(view) || !glIsTexture(storage) || TexturePool.pool.pending()!=1)
            throw new AssertionError("texture view retirement");
        drain(TexturePool.pool);
        long allocations=TexturePool.pool.allocations,hits=TexturePool.pool.hits;
        try(var second=pooledImage(0x8a)){
            if(backing(second)!=storage || TexturePool.pool.allocations!=allocations
                || TexturePool.pool.hits!=hits+1)throw new AssertionError("texture storage not reused");
            ByteBuffer bytes=readTexture(second);
            for(int i=0;i<bytes.remaining();i++)if(bytes.get(i)!=(byte)0x8a)throw new AssertionError("stale texture pixel");
            int secondView=second.getId();
            TexturePool.clear();
            if(glIsTexture(storage) || !glIsTexture(secondView))throw new AssertionError("view lifetime after owner deletion");
            bytes=readTexture(second);
            for(int i=0;i<bytes.remaining();i++)if(bytes.get(i)!=(byte)0x8a)throw new AssertionError("live view invalidated");
        }
        if(TexturePool.pool.bytes()!=0 || TexturePool.pool.pending()!=0)
            throw new AssertionError("old generation repooled");
        var offthread=pooledImage(0x34);
        int oldBacking=backing(offthread),oldView=offthread.getId();
        java.util.concurrent.CompletableFuture.runAsync(offthread::close).join();
        RenderSystem.replayQueue();
        if(glIsTexture(oldBacking) || glIsTexture(oldView) || TexturePool.pool.pending()!=0)
            throw new AssertionError("off-thread texture deletion");
        System.out.println("Texture pool: prewarmed/reused immutable backing, old view deleted, all new pixels, active view survives owner eviction and off-thread release OK");
    }

    static void prewarmPolicy() {
        int key=BufferClasses.bin(200000);
        var demo=new GpuPool<Integer>(1L<<20,64L<<10,512L<<10,
            k->BufferClasses.capacity(k),id->RenderSystem.glDeleteBuffers(id),k->k,k->k);
        if(demo.acquire(key)!=null || demo.acquire(key)!=null)throw new AssertionError("empty pool");
        demo.allocated(key,25_000);
        for(int i=0;i<10;i++)demo.tick();
        long raised=demo.target();
        if(raised<=64*1024 || raised>1024*1024 || demo.candidate(10_000)!=null)
            throw new AssertionError("cap or expensive reserve");
        var candidate=demo.candidate(1_000_000);
        if(candidate==null)throw new AssertionError("repeated miss did not create candidate");
        demo.warm(candidate,VboPool::preallocate);
        if(demo.preallocations!=1 || demo.pending()!=1 || demo.free()!=0)
            throw new AssertionError("prewarm published before fence");
        drain(demo);
        var block=demo.acquire(key-1);
        if(block==null || block.key()!=key || demo.hits!=1)
            throw new AssertionError("segregated fit");
        if(!demo.retire(block))throw new AssertionError("retire warmed block");
        drain(demo);
        for(int i=0;i<850;i++)demo.tick();
        if(demo.target()>=raised || demo.bytes()!=0 || glIsBuffer(block.id()))
            throw new AssertionError("idle shrink/eviction");
        demo.clear();
        System.out.println("Adaptive pool: repeated miss, budget-gated one allocation, mandatory fence, adjacent class fit and idle shrink OK");
    }

    public static void main(String[] args) throws Exception {
        System.load(Path.of("alpha6/sim/egl.so").toAbsolutePath().toString());
        int rc=open();
        if(rc!=0)throw new AssertionError("EGL "+rc);
        try{
            GL.createCapabilities();
            System.out.println(glGetString(GL_RENDERER)+" "+glGetString(GL_VERSION));
            RenderSystem.initRenderThread();
            if(args.length>0 && args[0].equals("large"))largeTexture();
            else if(args.length>0 && args[0].equals("pool")){vboPool();texturePool();prewarmPolicy();}
            else {test();staging();partialVbo();partialJob();partialTextures();vboPool();texturePool();prewarmPolicy();}
        }finally{close();}
    }
}
