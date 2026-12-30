// SPDX-License-Identifier: LGPL-3.0-only
// Copyright (c) 2026 RTMU Optimization contributors.

package asyncrail;

public final class Features {
    private Features() {}
    public static final boolean fullNormals = Boolean.getBoolean("asyncrail.disableNormalIndex");
    static final boolean share = !Boolean.getBoolean("asyncrail.disableNormalSharing");
    static final boolean keepMesh = !Boolean.getBoolean("asyncrail.disableKeepMesh");
    static final boolean backpressure = !Boolean.getBoolean("asyncrail.disableQueueControl");
    public static final boolean prefetch = Boolean.getBoolean("asyncrail.prefetch");
    static final boolean indexing = Boolean.getBoolean("asyncrail.indexed");
    static final boolean regions = Boolean.getBoolean("asyncrail.regions");
    static final boolean instances = Boolean.getBoolean("asyncrail.instances");
    static final boolean patterns = Boolean.getBoolean("asyncrail.periodic");
    static final boolean skipEmpty = Boolean.getBoolean("asyncrail.skipEmpty");
    static final boolean cache = !Boolean.getBoolean("asyncrail.disableCache");
}
