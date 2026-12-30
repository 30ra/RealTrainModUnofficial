// SPDX-License-Identifier: LGPL-3.0-only
// Copyright (c) 2026 RTMU Optimization contributors.

package net.minecraft.client.renderer;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.resources.ResourceLocation;
public class RenderType {
 static final RenderType type=new RenderType();
 public static RenderType entityCutoutNoCull(ResourceLocation t){return type;}
 public static RenderType entityCutout(ResourceLocation t){return type;}
 public VertexFormat.Mode mode(){return VertexFormat.Mode.QUADS;}
 public VertexFormat format(){return DefaultVertexFormat.NEW_ENTITY;}
}
