// SPDX-License-Identifier: LGPL-3.0-only
// Copyright (c) 2026 RTMU Optimization contributors.
// RTMU-derived portions: Copyright (c) 2026 325-Sunnygo and upstream contributors.
// Modified through 2026-12-30. Adapted RTMU MqoModelLoader.register in registerExact; see CHANGES.md.

package asyncrail.mixin;

import asyncrail.Assets;
import asyncrail.Normals;
import org.spongepowered.asm.mixin.Shadow;
import java.util.*;
import com.portofino.realtrainmodunofficial.client.model.MqoModelLoader;
import com.portofino.realtrainmodunofficial.client.model.MqoModelLoader.MqoModel;
import com.portofino.realtrainmodunofficial.rail.RailDefinition;
import com.portofino.realtrainmodunofficial.vehicle.VehicleDefinition;
import jp.ngt.ngtlib.renderer.model.MqoReader;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import java.lang.invoke.MethodHandles;

@Mixin(value = MqoModelLoader.class, remap = false)
abstract class Models {
    private static final String OWNER = "Lcom/portofino/realtrainmodunofficial/client/model/MqoModelLoader";
    private static final String RESULT = ")" + OWNER + "$MqoModel;";
    private static final String LOAD = OWNER + ";loadInternal(Ljava/nio/file/Path;Ljava/lang/String;Ljava/util/Map;Z";
    private static final String VEHICLE = LOAD + "FLjp/ngt/ngtlib/renderer/model/VecAccuracy;" + RESULT;
    private static final String RESOURCE = "(" + OWNER + "$ResourceSearchResult;)Ljava/lang/String;";

    @Inject(method="findModelForRail", at=@At("HEAD"))
    private static void observe(RailDefinition def, CallbackInfoReturnable<MqoModel> result) {
        if (asyncrail.Features.prefetch) asyncrail.Lookahead.observe(MethodHandles.lookup(),def);
    }

    @Inject(method="findModelForRail", at=@At(value="INVOKE", target=LOAD + RESULT), cancellable=true)
    private static void rail(RailDefinition def, CallbackInfoReturnable<MqoModel> result) {
        if (Assets.defer(MethodHandles.lookup(), def.getPackName(), def.getModelFile(), List.of(def, new HashMap<>(def.getTextureOverrides())), def.getTextureOverrides())) result.setReturnValue(null);
    }

    @Inject(method="findModelForVehicle", at=@At(value="INVOKE", target=VEHICLE), cancellable=true)
    private static void train(VehicleDefinition def, CallbackInfoReturnable<MqoModel> result) {
        if (Assets.defer(MethodHandles.lookup(), def.getPackName(), def.getModelFile(), List.of(def, def.isSmoothing(), new HashMap<>(def.getTextureOverrides())), def.getTextureOverrides())) result.setReturnValue(null);
    }

    @Inject(method="loadModelFromPack", at=@At(value="INVOKE", target=LOAD + RESULT), cancellable=true)
    private static void object(String pack, String file, Map<String,String> textures, String script,
                               boolean smooth, CallbackInfoReturnable<MqoModel> result) {
        if (Assets.defer(MethodHandles.lookup(), pack, file, Arrays.asList(pack, file, textures == null ? Map.of() : new HashMap<>(textures), script, smooth), textures)) result.setReturnValue(null);
    }

    @Inject(method={"readText" + RESOURCE, "readCompressedMqo" + RESOURCE}, at=@At("HEAD"), cancellable=true, require=2)
    private static void read(@Coerce Object resource, CallbackInfoReturnable<String> result) {
        String prepared = Assets.take(resource);
        if (prepared != null) result.setReturnValue(prepared);
    }

    @Redirect(method="bake", at=@At(value="INVOKE", target="Ljp/ngt/ngtlib/renderer/model/MqoReader;read(Ljava/lang/String;Ljp/ngt/ngtlib/renderer/model/MqoReader$Handler;)V"))
    private static void parse(String text, MqoReader.Handler handler) { Assets.parse(text, handler); }

    @Inject(method="loadInternal", at=@At("RETURN"))
    private static void finish(CallbackInfoReturnable<MqoModel> result) { Assets.finish(); }

    @Inject(method="invalidateModels", at=@At("HEAD"))
    private static void reset(CallbackInfo ci) { asyncrail.Packing.modelsChanged(); Assets.reset(); asyncrail.Signs.reset(); }

    @Inject(method="openTexture", at=@At("HEAD"), cancellable=true)
    private static void texture(java.nio.file.Path path, String name, CallbackInfoReturnable<java.io.InputStream> result) {
        var stream = asyncrail.Signs.prepared(path, name);
        if (stream == null) stream = asyncrail.Images.open(path,name);
        if (stream != null) result.setReturnValue(stream);
    }

    @Redirect(method="addFace",at=@At(value="INVOKE",target=OWNER+";addPolygonFan(Ljava/util/List;[I[FI"+OWNER+"$BatchBuilder;I)V"))
    private static void polygon(List<?> vertices,int[] indices,float[] uv,int count,@Coerce Object builder,int mirror) {
        asyncrail.Faces.emit(MethodHandles.lookup(),vertices,indices,uv,count,builder,mirror);
    }

    @Redirect(method={"registerTextureFromZip","loadOptionalTexture","tryLoadOptionalTexture(Ljava/lang/String;"+OWNER+"$TextureOpener;Ljava/lang/String;Lcom/mojang/blaze3d/platform/NativeImage;)Lnet/minecraft/resources/ResourceLocation;"},
        at=@At(value="INVOKE",target="Lcom/mojang/blaze3d/platform/NativeImage;read(Ljava/io/InputStream;)Lcom/mojang/blaze3d/platform/NativeImage;"),require=3)
    private static com.mojang.blaze3d.platform.NativeImage decoded(java.io.InputStream source) throws java.io.IOException {
        return asyncrail.Images.consume(source);
    }

    @Shadow private static void applyObjectWideSmoothing(Collection<?> builders, boolean smooth) {
        throw new AssertionError();
    }

    @Inject(method="bake", at=@At(value="INVOKE", target=OWNER+";applyObjectWideSmoothing(Ljava/util/Collection;Z)V"),
        locals=LocalCapture.CAPTURE_FAILHARD, cancellable=true)
    private static void prepareNormals(String text, @Coerce Object opener, Map<?,?> overrides, boolean smoothing,
        CallbackInfoReturnable<MqoModel> result, String diskId, MqoModel hit, List<Object> names,
        List<Object> paths, List<?> alphas, List<?> colors, List<?> vertices, Map<Object,Object> groups) {
        if (Normals.transfer(groups, names, paths, smoothing, Models::applyObjectWideSmoothing, MethodHandles.lookup()))
            result.setReturnValue(null);
    }

    @Redirect(method="bake", at=@At(value="INVOKE", target=OWNER+";applyObjectWideSmoothing(Ljava/util/Collection;Z)V"))
    private static void smooth(Collection<?> builders, boolean smoothing) {
        if (!Normals.restored()) applyObjectWideSmoothing(builders, smoothing);
    }

    @Redirect(method={"findModelForRail","findModelForVehicle","loadModelFromPack"},
        at=@At(value="INVOKE", target="Ljava/util/Set;add(Ljava/lang/Object;)Z"), require=4)
    private static boolean failed(Set<Object> failures, Object key) {
        return !Normals.deferred() && failures.add(key);
    }

    // The exact-coordinate index only contributes to shading. Preserve the separate bias grid.
    @Redirect(method="applySmoothNormalsAcrossBatches", at=@At(value="INVOKE",ordinal=0,
        target=OWNER+";register(Ljava/util/Map;"+OWNER+"$PosKey;"+OWNER+"$SmoothFace;)V"))
    private static void registerExact(Map<Object,List<Object>> index,@Coerce Object position,
                                      @Coerce Object face,Collection<?> builders,boolean smooth) {
        if(!smooth && !asyncrail.Features.fullNormals) return;
        List<Object> list=index.computeIfAbsent(position,ignored->new ArrayList<>());
        if(list.isEmpty() || list.getLast()!=face) list.add(face);
    }
    @Redirect(method={"registerTextureFromZip","loadOptionalTexture","tryLoadOptionalTexture(Ljava/lang/String;"+OWNER+"$TextureOpener;Ljava/lang/String;Lcom/mojang/blaze3d/platform/NativeImage;)Lnet/minecraft/resources/ResourceLocation;"},
        at=@At(value="INVOKE",target="Lcom/portofino/realtrainmodunofficial/client/render/DynamicTextureRegistry;register(Lnet/minecraft/resources/ResourceLocation;Lcom/mojang/blaze3d/platform/NativeImage;Lcom/portofino/realtrainmodunofficial/client/render/LegacyTextureSampling;)Lnet/minecraft/client/renderer/texture/DynamicTexture;"),require=3)
    private static net.minecraft.client.renderer.texture.DynamicTexture timedTexture(
            net.minecraft.resources.ResourceLocation key, com.mojang.blaze3d.platform.NativeImage image,
            com.portofino.realtrainmodunofficial.client.render.LegacyTextureSampling sampling) {
        long start = System.nanoTime();
        try {
            return com.portofino.realtrainmodunofficial.client.render.DynamicTextureRegistry.register(key,image,sampling);
        } finally {
            if (com.mojang.blaze3d.systems.RenderSystem.isOnRenderThread())
                asyncrail.UploadBudget.charge(System.nanoTime()-start);
        }
    }
}
