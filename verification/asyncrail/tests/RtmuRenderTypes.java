// SPDX-License-Identifier: LGPL-3.0-only
// Copyright (c) 2026 RTMU Optimization contributors.

package com.portofino.realtrainmodunofficial.client.render;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.client.renderer.RenderType;
public class RtmuRenderTypes {
 static final RenderType type=new RenderType(){public VertexFormat.Mode mode(){return VertexFormat.Mode.TRIANGLES;}};
 public static RenderType entityCutoutNoCullTriangles(ResourceLocation t){return type;}
 public static RenderType entityCutoutTriangles(ResourceLocation t){return type;}
}
