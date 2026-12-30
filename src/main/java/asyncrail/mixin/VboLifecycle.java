// SPDX-License-Identifier: LGPL-3.0-only
// Copyright (c) 2026 RTMU Optimization contributors.

package asyncrail.mixin;

import asyncrail.VboPool;
import com.mojang.blaze3d.vertex.VertexBuffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value=VertexBuffer.class,remap=false)
abstract class VboLifecycle {
    @Inject(method="close",at=@At("HEAD"))
    private void release(CallbackInfo ci) {
        VboPool.release((VertexBuffer)(Object)this);
    }

    @Inject(method={"upload(Lcom/mojang/blaze3d/vertex/MeshData;)V","uploadIndexBuffer(Lcom/mojang/blaze3d/vertex/ByteBufferBuilder$Result;)V"},
        at=@At("HEAD"),require=2)
    private void modified(CallbackInfo ci) {
        VboPool.modified((VertexBuffer)(Object)this);
    }
}
