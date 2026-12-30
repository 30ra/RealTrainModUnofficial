// SPDX-License-Identifier: LGPL-3.0-only
// Copyright (c) 2026 RTMU Optimization contributors.

package asyncrail.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(targets="com.portofino.realtrainmodunofficial.client.render.MeshCapture$Sink", remap=false)
public interface SinkView {
    @Accessor("data") float[] asyncrailData();
    @Accessor("meta") int[] asyncrailMeta();
    @Accessor("count") int asyncrailCount();
}
