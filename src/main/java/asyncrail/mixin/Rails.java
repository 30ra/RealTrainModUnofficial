// SPDX-License-Identifier: LGPL-3.0-only
// Copyright (c) 2026 RTMU Optimization contributors.

package asyncrail.mixin;

import asyncrail.*;
import javax.script.ScriptEngine;
import jp.ngt.ngtlib.io.ScriptUtil;
import jp.ngt.rtm.render.RailPartsRenderer;
import jp.ngt.ngtlib.renderer.GLRecorder;
import com.portofino.realtrainmodunofficial.client.render.*;
import jp.ngt.rtm.rail.TileEntityLargeRailCore;
import jp.ngt.rtm.rail.util.RailMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import java.util.List;

@Mixin(value=RailScriptRenderers.class, remap=false)
abstract class Rails {
    @Inject(method="bake", at=@At("HEAD"), cancellable=true)
    private static void poll(@Coerce Object part, int light, int overlay,
                             CallbackInfoReturnable<List<MeshCapture.Section>> result) {
        var ready = Packing.poll(part, light, overlay);
        if (ready != null) result.setReturnValue(ready.orElse(null));
        else if (Packing.postpone(part) || Packing.startReplay(part, light, overlay)) result.setReturnValue(null);
    }

    @Redirect(method="bake", at=@At(value="INVOKE", target="Lcom/portofino/realtrainmodunofficial/client/render/MeshCapture$Source;upload()Ljava/util/List;"))
    private static List<MeshCapture.Section> prepare(MeshCapture.Source source, @Coerce Object part, int light, int overlay) {
        return Packing.useOriginal(part) ? source.upload() : Packing.submit(source, part, light, overlay);
    }

    @Redirect(method="beginCore",at=@At(value="INVOKE",target="Ljava/lang/Math;floorMod(II)I"))
    private static int distribute(int hash,int period,TileEntityLargeRailCore core) {
        return Lights.phase(core.getBlockPos().asLong(),1+core.subRails.size(),hash,period);
    }

    @Redirect(method="refreshLight",at=@At(value="INVOKE",target="Ljp/ngt/ngtlib/renderer/GLRecorder;resampleBrightness(Ljp/ngt/ngtlib/renderer/GLRecorder$BrightnessSampler;)Z"))
    private static boolean sample(GLRecorder recorder, GLRecorder.BrightnessSampler sampler) {
        return Lights.resample(recorder,sampler);
    }

    @Inject(method="refreshLight", at=@At("RETURN"))
    private static void refresh(TileEntityLargeRailCore core, RailMap[] maps, @Coerce Object part, CallbackInfo ci) {
        PartView view=(PartView)part;
        Lights.checked(core.getBlockPos().asLong(),1+core.subRails.size());
        Packing.afterLight(part,view.asyncrailDirty(),view.asyncrailStale());
    }

    @Inject(method="beginFrame", at=@At("HEAD"))
    private static void frame(CallbackInfo ci) { Packing.tick(); }

    @Inject(method="beginFrame", at=@At("RETURN"))
    private static void scan(CallbackInfo ci) { Assets.tick(); }

    @Inject(method="clearRenderCaches", at=@At("HEAD"))
    private static void reset(CallbackInfo ci) { Packing.clear(); }

    @Redirect(method="create",at=@At(value="INVOKE",target="Ljp/ngt/ngtlib/io/ScriptUtil;doScript(Ljava/lang/String;Ljava/lang/String;)Ljavax/script/ScriptEngine;"))
    private static ScriptEngine examine(String source,String path) {
        ScriptEngine script=ScriptUtil.doScript(source,path);
        Patterns.observe(script,source);
        return script;
    }

    @Redirect(method="drawDynamic",at=@At(value="INVOKE",target="Ljp/ngt/rtm/render/RailPartsRenderer;hasDynamicParts()Z"))
    private static boolean hasWork(RailPartsRenderer renderer) {
        if(renderer.getClass()==RailPartsRenderer.class && Patterns.empty(renderer.getScript()))return false;
        return renderer.hasDynamicParts();
    }

    @Inject(method="invalidateAll",at=@At("HEAD"))
    private static void clearPatterns(CallbackInfo ci){Patterns.reset();}
}
