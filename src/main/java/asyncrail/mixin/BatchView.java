// SPDX-License-Identifier: LGPL-3.0-only
// Copyright (c) 2026 RTMU Optimization contributors.

package asyncrail.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(targets="com.portofino.realtrainmodunofficial.client.model.MqoModelLoader$Batch", remap=false)
public interface BatchView {
    @org.spongepowered.asm.mixin.gen.Invoker("triangleIndices") int[] asyncrailIndices();
    @Accessor("texture") net.minecraft.resources.ResourceLocation asyncrailTexture();
    @Accessor("data") float[] asyncrailVertices();
    @Accessor("vertexCount") int asyncrailCount();
}
