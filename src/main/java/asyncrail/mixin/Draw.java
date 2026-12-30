// SPDX-License-Identifier: LGPL-3.0-only
// Copyright (c) 2026 RTMU Optimization contributors.

package asyncrail.mixin;

import asyncrail.Replay;
import com.mojang.blaze3d.vertex.PoseStack;
import com.portofino.realtrainmodunofficial.client.model.MqoModelLoader;
import net.minecraft.client.renderer.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value=MqoModelLoader.MqoModel.class, remap=false)
abstract class Draw {
    @Inject(method="emitBatch", at=@At("HEAD"), cancellable=true)
    private static void record(@Coerce Object batch, MultiBufferSource buffer, RenderType type, boolean triangles,
                               PoseStack pose, int light, int overlay, int r, int g, int b, int a,
                               boolean interior, CallbackInfo ci) {
        if (buffer instanceof Replay plan) {
            plan.draw((BatchView)batch, type, triangles, light, overlay, r, g, b, a, interior);
            ci.cancel();
        }
    }
}
