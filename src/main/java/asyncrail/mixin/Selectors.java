// SPDX-License-Identifier: LGPL-3.0-only
// Copyright (c) 2026 RTMU Optimization contributors.

package asyncrail.mixin;

import asyncrail.Patterns;
import jp.ngt.rtm.render.RailPartsRenderer;
import javax.script.ScriptEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

@Mixin(value=RailPartsRenderer.class,remap=false)
abstract class Selectors {
    @Redirect(method="shouldRenderObject",at=@At(value="INVOKE",
        target="Ljp/ngt/ngtlib/io/ScriptUtil;doScriptIgnoreError(Ljavax/script/ScriptEngine;Ljava/lang/String;[Ljava/lang/Object;)Ljava/lang/Object;"))
    private Object cached(ScriptEngine se,String fn,Object[] args) {
        return Patterns.select(se,fn,args);
    }
}
