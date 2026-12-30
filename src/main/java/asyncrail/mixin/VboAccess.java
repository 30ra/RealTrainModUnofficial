// SPDX-License-Identifier: LGPL-3.0-only
// Copyright (c) 2026 RTMU Optimization contributors.

package asyncrail.mixin;

import com.mojang.blaze3d.vertex.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value=VertexBuffer.class,remap=false)
public interface VboAccess {
    @Accessor("vertexBufferId") int asyncrailVertexId();
    @Accessor("indexBufferId") int asyncrailIndexId();
    @Accessor("arrayObjectId") int asyncrailArrayId();
    @Accessor("vertexBufferId") void asyncrailVertexId(int id);
    @Accessor("indexBufferId") void asyncrailIndexId(int id);
    @Accessor("format") void asyncrailFormat(VertexFormat format);
    @Accessor("mode") void asyncrailMode(VertexFormat.Mode mode);
    @Accessor("indexCount") void asyncrailCount(int count);
    @Accessor("indexType") void asyncrailIndexType(VertexFormat.IndexType type);
}
