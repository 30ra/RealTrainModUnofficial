// SPDX-License-Identifier: LGPL-3.0-only
// Copyright (c) 2026 RTMU Optimization contributors.

package asyncrail.mixin;

import net.minecraft.client.renderer.texture.AbstractTexture;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value=AbstractTexture.class,remap=false)
public interface TextureAccess {
    @Accessor("id") int asyncrailId();
    @Accessor("id") void asyncrailId(int id);
}
