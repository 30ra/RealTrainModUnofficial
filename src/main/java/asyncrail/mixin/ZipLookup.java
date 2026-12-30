// SPDX-License-Identifier: LGPL-3.0-only
// Copyright (c) 2026 RTMU Optimization contributors.

package asyncrail.mixin;

import com.portofino.realtrainmodunofficial.client.model.MqoModelLoader;
import java.util.zip.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(value=MqoModelLoader.class, remap=false)
public interface ZipLookup {
    @Invoker("findEntry")
    static ZipEntry find(ZipFile zip, String name) { throw new AssertionError(); }
}
