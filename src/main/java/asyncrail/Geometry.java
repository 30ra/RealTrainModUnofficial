// SPDX-License-Identifier: LGPL-3.0-only
// Copyright (c) 2026 RTMU Optimization contributors.

package asyncrail;

import com.mojang.blaze3d.vertex.*;
import java.nio.*;
import java.util.*;
import asyncrail.Packing.Packed;

/** Only used on opaque NEW_ENTITY triangle streams, never across material boundaries. */
final class Geometry {
    static final int STRIDE=36;
    static final boolean extras=Features.regions || Features.instances;
    static ByteBuffer nativeView(byte[] b){return ByteBuffer.wrap(b).order(ByteOrder.nativeOrder());}

    static final class Indices {
        private final ByteBuffer data;
        final VertexFormat.IndexType type;
        private int base;
        Indices(int count){
            type=VertexFormat.IndexType.least(count);
            data=nativeView(new byte[count*type.bytes]);
        }
        private void add(int ix){
            if(type==VertexFormat.IndexType.SHORT)data.putShort((short)ix);
            else data.putInt(ix);
        }
        // Preserve the exact winding and diagonal. Only reuse source indices from this invocation.
        int[] compress(int[] order){
            int[] out=new int[order.length];
            int n=0;
            for(int i=0;i<order.length;){
                boolean quad=i+5<order.length && order[i]==order[i+3] && order[i+2]==order[i+4];
                add(base+n);add(base+n+1);add(base+n+2);
                if(quad){add(base+n);add(base+n+2);add(base+n+3);}
                out[n++]=order[i++];out[n++]=order[i++];out[n++]=order[i++];
                if(quad){out[n++]=order[i+2];i+=3;}
            }
            base+=n;
            return n==order.length?order:Arrays.copyOf(out,n);
        }
        byte[] finish(){
            if(data.hasRemaining())throw new IllegalStateException("Incomplete element stream");
            return data.array();
        }
    }

    static Packed finish(Packed raw,Indices stream,boolean eligible){
        if(!eligible)return raw;
        var state=raw.state();
        byte[] indices=stream==null?null:stream.finish();
        if(indices!=null){
            state=new MeshData.DrawState(state.format(),state.vertexCount(),indices.length/stream.type.bytes,
                state.mode(),stream.type);
        }
        return new Packed(raw.type(),state,raw.bytes(),indices,true);
    }

    static byte[] expand(Packed p){
        if(p.elements()==null)return p.bytes();
        int count=p.state().indexCount(),stride=p.state().format().getVertexSize();
        byte[] dst=new byte[count*stride];
        var src=nativeView(p.elements());
        for(int i=0;i<count;i++){
            int ix=p.state().indexType()==VertexFormat.IndexType.SHORT?Short.toUnsignedInt(src.getShort()):src.getInt();
            System.arraycopy(p.bytes(),ix*stride,dst,i*stride,stride);
        }
        return dst;
    }

}
