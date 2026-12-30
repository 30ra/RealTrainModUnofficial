// SPDX-License-Identifier: LGPL-3.0-only
// Copyright (c) 2026 RTMU Optimization contributors.

package asyncrail;

import asyncrail.mixin.ImageAccess;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.renderer.texture.DynamicTexture;
import org.lwjgl.opengl.GL;
import org.lwjgl.system.MemoryUtil;
import java.nio.ByteBuffer;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import static org.lwjgl.opengl.GL32C.*;

/** Unregistered textures are owned here until the original registry claims a byte-exact match. */
public final class TextureTransfers {
    private static final boolean disabled=Boolean.getBoolean("asyncrail.disablePartialTexture");
    private static final AtomicLong reserved=new AtomicLong();
    private static final long CAP=64L<<20;
    private static final TransferSize sizing=new TransferSize();
    private static final Map<NativeImage,Prepared> offered=new IdentityHashMap<>();
    private static int frame;

    static boolean context() {
        if(!RenderSystem.isOnRenderThread())return false;
        try{return GL.getCapabilities().OpenGL32;}
        catch(IllegalStateException noContext){return false;}
    }

    private static ByteBuffer pixels(NativeImage image,int offset,int length) {
        long address=((ImageAccess)(Object)image).asyncrailPixels();
        if(address==0)throw new IllegalStateException("Closed image");
        return MemoryUtil.memByteBuffer(address+offset,length);
    }

    static Prepared prepare(NativeImage image) {
        long bytes=(long)image.getWidth()*image.getHeight()*4;
        if(disabled || image.format()!=NativeImage.Format.RGBA || bytes<512*1024 || bytes>CAP)return null;
        long old;
        do {
            old=reserved.get();
            if(old+bytes>CAP)return null;
        }while(!reserved.compareAndSet(old,old+bytes));
        NativeImage snapshot=null;
        try {
            snapshot=new NativeImage(image.getWidth(),image.getHeight(),false);
            snapshot.copyFrom(image);
            return new Prepared(snapshot,bytes);
        } catch(RuntimeException | Error failure) {
            if(snapshot!=null)snapshot.close();
            reserved.addAndGet(-bytes);
            if(failure instanceof Error error && !(error instanceof OutOfMemoryError))throw error;
            return null;
        }
    }

    static final class Prepared implements AutoCloseable {
        private final NativeImage snapshot;
        private final long bytes;
        private final TransferFence fence=new TransferFence();
        private DynamicTexture texture;
        private int rows;
        private boolean submitted,claimed,closed;
        private volatile boolean complete;
        private int offerFrame;
        Prepared(NativeImage snapshot,long bytes){this.snapshot=snapshot;this.bytes=bytes;}
        boolean pending(){return !complete && !closed;}

        // One allocation or one stripe per invocation. Allows mesh uploads to share the frame.
        void step() {
            if(!pending())return;
            if(!context() || !UploadBudget.available())return;
            int previousTexture=glGetInteger(GL_TEXTURE_BINDING_2D);
            int previousPbo=glGetInteger(GL_PIXEL_UNPACK_BUFFER_BINDING);
            int alignment=glGetInteger(GL_UNPACK_ALIGNMENT),rowLength=glGetInteger(GL_UNPACK_ROW_LENGTH);
            int skipRows=glGetInteger(GL_UNPACK_SKIP_ROWS),skipPixels=glGetInteger(GL_UNPACK_SKIP_PIXELS);
            long start=System.nanoTime();
            int transferred=0;
            try {
                int width=snapshot.getWidth(),height=snapshot.getHeight();
                glBindBuffer(GL_PIXEL_UNPACK_BUFFER,0);
                if(texture==null) {
                    texture=TexturePool.create(snapshot);
                    texture.bind();
                    glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_NEAREST);
                    glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_NEAREST);
                }else if(rows<height) {
                    texture.bind();
                    int stripe=Math.min(height-rows,Math.max(1,sizing.bytes()/(width*4)));
                    transferred=stripe*width*4;
                    ByteBuffer data=pixels(snapshot,rows*width*4,transferred);
                    glPixelStorei(GL_UNPACK_ALIGNMENT,4);
                    glPixelStorei(GL_UNPACK_ROW_LENGTH,0);
                    glPixelStorei(GL_UNPACK_SKIP_PIXELS,0);
                    glPixelStorei(GL_UNPACK_SKIP_ROWS,0);
                    if(!PixelBuffers.upload(data,rows,width,stripe)) {
                        glBindBuffer(GL_PIXEL_UNPACK_BUFFER,0);
                        glTexSubImage2D(GL_TEXTURE_2D,0,0,rows,width,stripe,GL_RGBA,GL_UNSIGNED_BYTE,data);
                    }
                    rows+=stripe;
                }else if(!submitted) {
                    fence.insert();
                    submitted=true;
                }else if(fence.ready())complete=true;
                int error=glGetError();
                if(error!=GL_NO_ERROR)throw new IllegalStateException("Texture GL error "+error);
            } catch(RuntimeException failure) {
                System.getLogger("AsyncRail").log(System.Logger.Level.WARNING,"Partial texture upload failed; using ordinary RTMU registration",failure);
                close();
            } finally {
                glBindBuffer(GL_PIXEL_UNPACK_BUFFER,previousPbo);
                glPixelStorei(GL_UNPACK_ALIGNMENT,alignment);
                glPixelStorei(GL_UNPACK_ROW_LENGTH,rowLength);
                glPixelStorei(GL_UNPACK_SKIP_ROWS,skipRows);
                glPixelStorei(GL_UNPACK_SKIP_PIXELS,skipPixels);
                GlStateManager._bindTexture(previousTexture);
                long elapsed=System.nanoTime()-start;
                UploadBudget.charge(elapsed);
                UploadBudget.chargeBytes(transferred);
                sizing.measured(transferred,elapsed);
            }
        }

        DynamicTexture claim(NativeImage image) {
            if(!complete || closed || texture==null || image.format()!=snapshot.format()
                || image.getWidth()!=snapshot.getWidth() || image.getHeight()!=snapshot.getHeight()
                || !pixels(image,0,(int)bytes).equals(pixels(snapshot,0,(int)bytes)))return null;
            DynamicTexture result=texture;
            result.setPixels(image);
            texture=null;
            claimed=true;
            close();
            return result;
        }

        public void close() {
            if(closed)return;
            closed=true;
            reserved.addAndGet(-bytes);
            if(texture!=null) {
                DynamicTexture old=texture;
                texture=null;
                Runnable release=()->{
                    if(context()){fence.close();old.close();}
                    else snapshot.close();
                };
                if(RenderSystem.isOnRenderThread())release.run();
                else RenderSystem.recordRenderCall(release::run);
            }else if(!claimed)snapshot.close();
        }
    }

    static void offer(NativeImage image,Prepared prepared) {
        if(prepared==null)return;
        if(!context() || prepared.pending() || prepared.closed){prepared.close();return;}
        prepared.offerFrame=frame;
        Prepared old=offered.put(image,prepared);
        if(old!=null)old.close();
    }

    public static void discard(NativeImage image) {
        if(context()) {
            Prepared prepared=offered.remove(image);
            if(prepared!=null)prepared.close();
        }
    }

    public static DynamicTexture take(NativeImage image) {
        if(context()) {
            Prepared prepared=offered.remove(image);
            if(prepared!=null) {
                try {
                    DynamicTexture result=prepared.claim(image);
                    if(result!=null)return result;
                }catch(RuntimeException ignored){ /* original registration owns image */ }
                finally {prepared.close();}
            }
        }
        return new DynamicTexture(image);
    }

    static void tick() {
        if(!context())return;
        frame++;
        offered.values().removeIf(p->{
            if(frame-p.offerFrame<=120)return false;
            p.close();return true;
        });
    }
    static void reset() {
        if(RenderSystem.isOnRenderThread())clear();
        else RenderSystem.recordRenderCall(TextureTransfers::clear);
    }
    private static void clear() {
        offered.values().forEach(Prepared::close);
        offered.clear();
        if(context()){PixelBuffers.clear();GpuPools.clearTextures();}
    }
}
