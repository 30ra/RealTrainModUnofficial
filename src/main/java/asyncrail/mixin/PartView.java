// SPDX-License-Identifier: LGPL-3.0-only
// Copyright (c) 2026 RTMU Optimization contributors.

package asyncrail.mixin;

import jp.ngt.ngtlib.renderer.GLRecorder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(targets="com.portofino.realtrainmodunofficial.client.render.RailScriptRenderers$Part", remap=false)
public interface PartView {
    @Accessor("meshDirty") boolean asyncrailDirty();
    @Accessor("stale") boolean asyncrailStale();
    @Accessor("recorder") GLRecorder asyncrailRecorder();
    @Accessor("mesh") java.util.List<?> asyncrailMesh();
    @Accessor("model") com.portofino.realtrainmodunofficial.client.model.MqoModelLoader.MqoModel asyncrailModel();
}
