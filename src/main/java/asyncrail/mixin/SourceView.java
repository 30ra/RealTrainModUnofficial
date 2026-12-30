// SPDX-License-Identifier: LGPL-3.0-only
// Copyright (c) 2026 RTMU Optimization contributors.

package asyncrail.mixin;

import com.portofino.realtrainmodunofficial.client.render.MeshCapture;
import net.minecraft.client.renderer.RenderType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value=MeshCapture.Source.class, remap=false)
public interface SourceView {
    @Accessor("sinks") java.util.Map<RenderType, ?> asyncrailSinks();
}
