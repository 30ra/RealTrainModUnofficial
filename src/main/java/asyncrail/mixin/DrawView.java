// SPDX-License-Identifier: LGPL-3.0-only
// Copyright (c) 2026 RTMU Optimization contributors.

package asyncrail.mixin;
import com.mojang.blaze3d.vertex.VertexBuffer;
import org.joml.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(targets="com.portofino.realtrainmodunofficial.client.render.RailDrawQueue$Draw",remap=false)
public interface DrawView {
    @Accessor("vbo") VertexBuffer asyncrailVbo();
    @Accessor("modelView") Matrix4f asyncrailPose();
    @Accessor("normal") Matrix3f asyncrailNormal();
}
