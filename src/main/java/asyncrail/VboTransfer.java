// SPDX-License-Identifier: LGPL-3.0-only
// Copyright (c) 2026 RTMU Optimization contributors.

package asyncrail;

import asyncrail.mixin.VboAccess;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.vertex.*;
import java.nio.*;
import org.lwjgl.opengl.GL;
import static org.lwjgl.opengl.GL32C.*;

/** Uploads into an unpublished VAO. The shared scratch never outlives a GL call. */
final class VboTransfer implements AutoCloseable {
    private static final boolean disabled=Boolean.getBoolean("asyncrail.disablePartialVbo");
    private static final TransferSize sizing=new TransferSize();
    private static ByteBuffer scratch;
    private final Packing.Packed packed;
    private final VertexFormat.IndexType indexType;
    private final int indexBytes;
    private final TransferFence fence=new TransferFence();
    private VertexBuffer vbo;
    private int vertexOffset,indexOffset;
    private boolean submitted;

    static boolean supports(Packing.Packed p) {
        if(disabled || p.bytes().length<256*1024)return false;
        try {
            if(!GL.getCapabilities().OpenGL32)return false;
        }catch(IllegalStateException noContext){return false;}
        var state=p.state();
        return p.bytes().length==(long)state.vertexCount()*state.format().getVertexSize()
            && (state.mode()==VertexFormat.Mode.TRIANGLES && state.indexCount()%3==0
             || state.mode()==VertexFormat.Mode.QUADS && state.vertexCount()%4==0 &&
                state.indexCount()==state.vertexCount()/4*6)
            && (p.elements()!=null ? p.elements().length==(long)state.indexCount()*state.indexType().bytes
               : state.mode()!=VertexFormat.Mode.TRIANGLES || state.vertexCount()==state.indexCount());
    }

    VboTransfer(Packing.Packed packed) {
        this.packed=packed;
        indexType=packed.elements()!=null?packed.state().indexType():VertexFormat.IndexType.least(packed.state().vertexCount());
        indexBytes=Math.multiplyExact(packed.state().indexCount(),indexType.bytes);
    }
    private static ByteBuffer scratch(int size) {
        if(scratch==null)scratch=ByteBuffer.allocateDirect(TransferSize.MAX).order(ByteOrder.nativeOrder());
        scratch.clear().limit(size);
        return scratch;
    }
    private static void checked() {
        int error=glGetError();
        if(error!=GL_NO_ERROR)throw new IllegalStateException("VBO GL error "+error);
    }

    private void allocate() {
        long start=System.nanoTime();
        vbo=new VertexBuffer(VertexBuffer.Usage.STATIC);
        try {VboPool.initialize(vbo,packed.bytes().length,indexBytes);}
        finally {UploadBudget.charge(System.nanoTime()-start);}
    }

    private void chunk(boolean index) {
        long start=System.nanoTime();
        var access=(VboAccess)vbo;
        int offset=index?indexOffset:vertexOffset;
        int end=index?indexBytes:packed.bytes().length;
        int unit=index?indexType.bytes:1;
        int size=Math.min(end-offset, Math.max(unit,sizing.bytes()/unit*unit));
        ByteBuffer data=scratch(size);
        byte[] bytes=index?packed.elements():packed.bytes();
        if(bytes!=null)data.put(bytes,offset,size);
        else {
            int first=offset/indexType.bytes;
            for(int i=0;i<size/indexType.bytes;i++) {
                int n=first+i;
                int value=packed.state().mode()==VertexFormat.Mode.QUADS?
                    n/6*4+switch(n%6){case 0,5->0;case 1->1;case 2,3->2;default->3;}:n;
                if(indexType==VertexFormat.IndexType.SHORT)data.putShort((short)value);
                else data.putInt(value);
            }
        }
        data.flip();
        int previous=glGetInteger(GL_COPY_WRITE_BUFFER);
        try {
            glBindBuffer(GL_COPY_WRITE_BUFFER,index?access.asyncrailIndexId():access.asyncrailVertexId());
            glBufferSubData(GL_COPY_WRITE_BUFFER,offset,data);
            checked();
            if(index)indexOffset+=size;
            else vertexOffset+=size;
        } finally {
            glBindBuffer(GL_COPY_WRITE_BUFFER,previous);
            long elapsed=System.nanoTime()-start;
            UploadBudget.charge(elapsed);
            UploadBudget.chargeBytes(size);
            sizing.measured(size,elapsed);
        }
    }

    VertexBuffer step() {
        if(vbo==null) {
            if(!UploadBudget.available())return null;
            allocate();
        }
        while(!submitted && UploadBudget.available()) {
            if(vertexOffset<packed.bytes().length)chunk(false);
            else if(indexOffset<indexBytes)chunk(true);
            else {fence.insert();submitted=true;}
        }
        if(!submitted || !fence.ready())return null;
        long start=System.nanoTime();
        var access=(VboAccess)vbo;
        var state=packed.state();
        int previous=glGetInteger(GL_ARRAY_BUFFER_BINDING);
        try {
            vbo.bind();
            GlStateManager._glBindBuffer(GL_ARRAY_BUFFER,access.asyncrailVertexId());
            state.format().setupBufferState();
            GlStateManager._glBindBuffer(GL_ELEMENT_ARRAY_BUFFER,access.asyncrailIndexId());
            checked();
            access.asyncrailFormat(state.format());
            access.asyncrailMode(state.mode());
            access.asyncrailCount(state.indexCount());
            access.asyncrailIndexType(indexType);
            VertexBuffer complete=vbo;
            vbo=null;
            return complete;
        } finally {
            VertexBuffer.unbind();
            GlStateManager._glBindBuffer(GL_ARRAY_BUFFER,previous);
            UploadBudget.charge(System.nanoTime()-start);
        }
    }

    public void close() {
        fence.close();
        if(vbo!=null){vbo.close();vbo=null;}
    }
}
