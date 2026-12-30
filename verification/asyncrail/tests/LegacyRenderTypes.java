// SPDX-License-Identifier: LGPL-3.0-only
// Copyright (c) 2026 RTMU Optimization contributors.

package com.portofino.realtrainmodunofficial.client.render;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.client.renderer.RenderType;
public class LegacyRenderTypes {
 public static boolean writesDepth(boolean value){return true;}
 public static RenderType select(RenderType t, ResourceLocation loc, boolean a,boolean b,boolean c,VertexFormat.Mode m){return t;}
}
