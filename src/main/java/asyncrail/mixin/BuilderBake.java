// SPDX-License-Identifier: LGPL-3.0-only
// Copyright (c) 2026 RTMU Optimization contributors.

package asyncrail.mixin;

import asyncrail.Normals;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets="com.portofino.realtrainmodunofficial.client.model.MqoModelLoader$BatchBuilder",remap=false)
abstract class BuilderBake {
    @Inject(method="bake",at=@At("HEAD"),cancellable=true)
    private void reuse(CallbackInfoReturnable<Object> result) {
        Object baked=Normals.baked(this);
        if (baked!=null) result.setReturnValue(baked);
    }
}
