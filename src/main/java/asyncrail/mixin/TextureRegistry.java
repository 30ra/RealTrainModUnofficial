// SPDX-License-Identifier: LGPL-3.0-only
// Copyright (c) 2026 RTMU Optimization contributors.

package asyncrail.mixin;

import asyncrail.TextureTransfers;
import com.mojang.blaze3d.platform.NativeImage;
import com.portofino.realtrainmodunofficial.client.render.DynamicTextureRegistry;
import net.minecraft.client.renderer.texture.DynamicTexture;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import com.portofino.realtrainmodunofficial.client.render.LegacyTextureSampling;
import net.minecraft.resources.ResourceLocation;

@Mixin(value=DynamicTextureRegistry.class,remap=false)
abstract class TextureRegistry {
    @Inject(method="register(Lnet/minecraft/resources/ResourceLocation;Lcom/mojang/blaze3d/platform/NativeImage;Lcom/portofino/realtrainmodunofficial/client/render/LegacyTextureSampling;)Lnet/minecraft/client/renderer/texture/DynamicTexture;",
        at=@At("RETURN"))
    private static void releaseUnused(ResourceLocation key,NativeImage image,LegacyTextureSampling sampling,
            CallbackInfoReturnable<DynamicTexture> result) {
        TextureTransfers.discard(image);
    }

    @Redirect(method="register(Lnet/minecraft/resources/ResourceLocation;Lcom/mojang/blaze3d/platform/NativeImage;Lcom/portofino/realtrainmodunofficial/client/render/LegacyTextureSampling;)Lnet/minecraft/client/renderer/texture/DynamicTexture;",
        at=@At(value="NEW",target="(Lcom/mojang/blaze3d/platform/NativeImage;)Lnet/minecraft/client/renderer/texture/DynamicTexture;"))
    private static DynamicTexture usePrepared(NativeImage image) {
        return TextureTransfers.take(image);
    }
}
