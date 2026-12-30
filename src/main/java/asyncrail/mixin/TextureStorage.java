// SPDX-License-Identifier: LGPL-3.0-only
// Copyright (c) 2026 RTMU Optimization contributors.

package asyncrail.mixin;

import asyncrail.TexturePool;
import net.minecraft.client.renderer.texture.DynamicTexture;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value=DynamicTexture.class,remap=false)
abstract class TextureStorage {
    @Redirect(method="<init>(Lcom/mojang/blaze3d/platform/NativeImage;)V",
        at=@At(value="INVOKE",target="Lcom/mojang/blaze3d/platform/TextureUtil;prepareImage(III)V"))
    private void storage(int id,int width,int height) {
        TexturePool.prepare((DynamicTexture)(Object)this,id,width,height);
    }

    @Redirect(method="<init>(Lcom/mojang/blaze3d/platform/NativeImage;)V",
        at=@At(value="INVOKE",target="Lnet/minecraft/client/renderer/texture/DynamicTexture;upload()V"))
    private void upload(DynamicTexture texture) {
        TexturePool.initialUpload(texture);
    }
}
