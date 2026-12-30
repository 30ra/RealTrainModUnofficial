// SPDX-License-Identifier: LGPL-3.0-only
// Copyright (c) 2026 RTMU Optimization contributors.

package asyncrail;

import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GLCapabilities;

/** Shared scheduler for the two inventories. At most one speculative allocation per frame. */
final class GpuPools {
    private static final boolean prewarm=!Boolean.getBoolean("asyncrail.disablePoolPrewarm");

    private static final boolean diagnostics=Boolean.getBoolean("asyncrail.poolStats");
    private static GLCapabilities context;
    private static int frames;

    static boolean enter() {
        if(!TextureTransfers.context())return false;
        GLCapabilities current=GL.getCapabilities();
        if(context!=current){
            if(context!=null){VboPool.abandon();TexturePool.abandon();}
            context=current;
        }
        return true;
    }
    static boolean same(GLCapabilities expected) {
        return enter() && context==expected;
    }

    static void tick() {
        if(!enter())return;
        VboPool.pool.tick();
        TexturePool.pool.tick();
        if(diagnostics && ++frames%300==0) {
            var logger=System.getLogger("AsyncRail");
            logger.log(System.Logger.Level.INFO,"VBO pool "+VboPool.pool.stats());
            logger.log(System.Logger.Level.INFO,"Texture pool "+TexturePool.pool.stats());
        }
    }

    static void prewarm(boolean idle) {
        if(!prewarm || !idle || !enter())return;
        long spare=UploadBudget.spareForPrewarm();
        if(spare<=0)return;
        var vbo=VboPool.supported()?VboPool.pool.candidate(spare):null;
        var image=TexturePool.supported()?TexturePool.pool.candidate(spare):null;
        if(vbo!=null && (image==null || vbo.score()>=image.score()))
            VboPool.pool.warm(vbo,VboPool::preallocate);
        else if(image!=null)
            TexturePool.pool.warm(image,TexturePool::preallocate);
    }

    static void clearVbo() {
        if(enter())VboPool.clear();
    }

    static void clearTextures() {
        if(enter())TexturePool.clear();
    }
}
