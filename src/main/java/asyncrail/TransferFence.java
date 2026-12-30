// SPDX-License-Identifier: LGPL-3.0-only
// Copyright (c) 2026 RTMU Optimization contributors.

package asyncrail;

import static org.lwjgl.opengl.GL32C.*;

final class TransferFence implements AutoCloseable {
    private long sync;
    void insert() {
        if(Boolean.getBoolean("asyncrail.disableUploadFence"))return;
        sync=glFenceSync(GL_SYNC_GPU_COMMANDS_COMPLETE,0);
        if(sync==0)throw new IllegalStateException("Cannot create GL transfer fence");
    }
    boolean ready() {
        if(sync==0)return true;
        int status=glClientWaitSync(sync,GL_SYNC_FLUSH_COMMANDS_BIT,0);
        if(status==GL_TIMEOUT_EXPIRED)return false;
        if(status==GL_WAIT_FAILED)throw new IllegalStateException("GL transfer fence failed");
        close();
        return true;
    }
    public void close() {
        if(sync!=0){glDeleteSync(sync);sync=0;}
    }
}
