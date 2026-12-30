// SPDX-License-Identifier: LGPL-3.0-only
// Copyright (c) 2026 RTMU Optimization contributors.

package asyncrail;

import asyncrail.mixin.TextureAccess;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.platform.TextureUtil;
import com.mojang.blaze3d.systems.RenderSystem;
import com.portofino.realtrainmodunofficial.client.ShaderCompat;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.DynamicTexture;
import org.lwjgl.opengl.*;
import java.util.*;
import static org.lwjgl.opengl.GL32C.*;

/**
 * Retains immutable storage under a hidden texture name. Exposed textures are fresh
 * OpenGL views, so deletion still unbinds the old name exactly as vanilla expects.
 */
public final class TexturePool {
    record Size(int width,int height) {
        long bytes(){return (long)width*height*4;}
    }
    private record Owned(Size size,int storage,int view,GLCapabilities context) {}
    private static final long CAP=Boolean.getBoolean("asyncrail.disableTexturePool")?0:
        Math.clamp(Integer.getInteger("asyncrail.texturePoolMiB",96),0,512)*1024L*1024;
    static final GpuPool<Size> pool=new GpuPool<>(CAP,8L<<20,64L<<20,
        Size::bytes,TextureUtil::releaseTextureId,null,null);
    private static final Map<AbstractTexture,Owned> live=Collections.synchronizedMap(new IdentityHashMap<>());
    private static final ThreadLocal<Scope> scope=new ThreadLocal<>();
    private static final class Scope {
        final NativeImage image;
        DynamicTexture texture;
        Scope(NativeImage image){this.image=image;}
    }

    static boolean supported() {
        if(!pool.enabled() || !GpuPools.enter() || ShaderCompat.active())return false;
        var gl=GL.getCapabilities();
        return (gl.OpenGL43 || gl.GL_ARB_texture_view) &&
               (gl.OpenGL42 || gl.GL_ARB_texture_storage);
    }

    static DynamicTexture create(NativeImage image) {
        Scope old=scope.get();
        Scope current=new Scope(image);
        scope.set(current);
        try {return new DynamicTexture(image);}
        catch(RuntimeException | Error failure) {
            if(current.texture!=null){
                Owned owner=live.remove(current.texture);
                if(owner!=null)TextureUtil.releaseTextureId(owner.storage);
                current.texture.releaseId();
            }
            throw failure;
        } finally {
            if(old==null)scope.remove();
            else scope.set(old);
        }
    }

    private static boolean scoped(DynamicTexture texture) {
        Scope current=scope.get();
        return current!=null && current.image==texture.getPixels();
    }

    /** Constructor redirect: other DynamicTexture instances take their original path. */
    public static void initialUpload(DynamicTexture texture) {
        if(!scoped(texture))texture.upload();
    }

    public static void prepare(DynamicTexture texture,int view,int width,int height) {
        Size size=new Size(width,height);
        if(scoped(texture))scope.get().texture=texture;
        if(!scoped(texture) || !supported() || !pool.eligible(size)){
            TextureUtil.prepareImage(view,width,height);
            return;
        }
        GpuPool.Block<Size> storage=pool.acquire(size);
        if(storage==null) {
            long start=System.nanoTime();
            int id=preallocate(size);
            pool.allocated(size,System.nanoTime()-start);
            if(id!=0)storage=new GpuPool.Block<>(size,id,size.bytes());
            else pool.failed(size);
        }
        if(storage==null){
            TextureUtil.prepareImage(view,width,height);
            return;
        }
        try {
            var gl=GL.getCapabilities();
            if(gl.OpenGL43)GL43C.glTextureView(view,GL_TEXTURE_2D,storage.id(),GL_RGBA8,0,1,0,1);
            else ARBTextureView.glTextureView(view,GL_TEXTURE_2D,storage.id(),GL_RGBA8,0,1,0,1);
            checked();
            GlStateManager._bindTexture(view);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_BASE_LEVEL,0);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAX_LEVEL,0);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_LOD,0);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAX_LOD,0);
            glTexParameterf(GL_TEXTURE_2D,GL_TEXTURE_LOD_BIAS,0);
            checked();
            live.put(texture,new Owned(size,storage.id(),view,GL.getCapabilities()));
        }catch(RuntimeException failure) {
            // A failed view name may already be initialized. Always fall back with a fresh name.
            TextureUtil.releaseTextureId(storage.id());
            TextureUtil.releaseTextureId(view);
            int replacement=TextureUtil.generateTextureId();
            ((TextureAccess)(Object)texture).asyncrailId(replacement);
            TextureUtil.prepareImage(replacement,width,height);
        }
    }

    private static void checked() {
        int error=glGetError();
        if(error!=GL_NO_ERROR)throw new IllegalStateException("Texture storage/view GL error "+error);
    }

    static int preallocate(Size size) {
        if(!supported())return 0;
        int previous=glGetInteger(GL_TEXTURE_BINDING_2D);
        int pbo=glGetInteger(GL_PIXEL_UNPACK_BUFFER_BINDING);
        int id=TextureUtil.generateTextureId();
        try {
            glBindBuffer(GL_PIXEL_UNPACK_BUFFER,0);
            GlStateManager._bindTexture(id);
            if(GL.getCapabilities().OpenGL42)GL42C.glTexStorage2D(GL_TEXTURE_2D,1,GL_RGBA8,size.width,size.height);
            else ARBTextureStorage.glTexStorage2D(GL_TEXTURE_2D,1,GL_RGBA8,size.width,size.height);
            checked();
            return id;
        }catch(RuntimeException failure) {
            TextureUtil.releaseTextureId(id);
            return 0;
        }finally {
            GlStateManager._bindTexture(previous);
            glBindBuffer(GL_PIXEL_UNPACK_BUFFER,pbo);
        }
    }

    public static void release(AbstractTexture texture) {
        if(!live.containsKey(texture))return;
        if(RenderSystem.isOnRenderThread())GpuPools.enter();
        Owned owner=live.remove(texture);
        if(owner==null)return;
        if(!RenderSystem.isOnRenderThread()) {
            // The normal release call may itself be queued. Never recycle storage in this case.
            RenderSystem.recordRenderCall(()->{if(GpuPools.same(owner.context))TextureUtil.releaseTextureId(owner.storage);});
            return;
        }
        if(!GpuPools.same(owner.context))return;
        int view=((TextureAccess)(Object)texture).asyncrailId();
        if(view==owner.view && supported()) {
            try {
                if(pool.retire(new GpuPool.Block<>(owner.size,owner.storage,owner.size.bytes())))return;
            }catch(RuntimeException ignored){ /* the original view still owns storage until deletion */ }
        }
        TextureUtil.releaseTextureId(owner.storage);
    }

    static void abandon(){pool.abandon();live.clear();}

    static void clear() {
        pool.clear();
        synchronized(live){
            // GL texture views keep their storage alive even after the hidden name is deleted.
            live.values().forEach(owner->TextureUtil.releaseTextureId(owner.storage));
            live.clear();
        }
    }
}
