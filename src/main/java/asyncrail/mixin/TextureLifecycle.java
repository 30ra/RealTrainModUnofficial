// SPDX-License-Identifier: LGPL-3.0-only
// Copyright (c) 2026 RTMU Optimization contributors.

package asyncrail.mixin;

import asyncrail.TexturePool;
import net.minecraft.client.renderer.texture.AbstractTexture;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value=AbstractTexture.class,remap=false)
abstract class TextureLifecycle {
    @Inject(method="releaseId",at=@At("HEAD"))
    private void retire(CallbackInfo ci) {
        TexturePool.release((AbstractTexture)(Object)this);
    }
}
