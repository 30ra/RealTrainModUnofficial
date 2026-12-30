// SPDX-License-Identifier: LGPL-3.0-only
// Copyright (c) 2026 RTMU Optimization contributors.

package asyncrail;

import java.nio.ByteBuffer;
import static org.lwjgl.opengl.GL32C.*;

/** Optional two-slot pixel unpack ring. A busy slot is never waited on or overwritten. */
final class PixelBuffers {
    private static final boolean enabled=Boolean.getBoolean("asyncrail.pbo")
        && !Boolean.getBoolean("asyncrail.disableUploadFence");
    private static final Slot[] slots={new Slot(),new Slot()};
    private static boolean failed;
    static int submissions;
    private static final class Slot {
        int id;
        final TransferFence fence=new TransferFence();
    }
    static boolean upload(ByteBuffer data,int y,int width,int height) {
        if(!enabled || failed || data.remaining()>TransferSize.MAX)return false;
        try {
            for(Slot slot:slots) {
                if(!slot.fence.ready())continue;
                if(slot.id==0) {
                    slot.id=glGenBuffers();
                    glBindBuffer(GL_PIXEL_UNPACK_BUFFER,slot.id);
                    glBufferData(GL_PIXEL_UNPACK_BUFFER,TransferSize.MAX,GL_STREAM_DRAW);
                }else glBindBuffer(GL_PIXEL_UNPACK_BUFFER,slot.id);
                glBufferSubData(GL_PIXEL_UNPACK_BUFFER,0,data);
                if(glGetError()!=GL_NO_ERROR)throw new IllegalStateException("PBO allocation/copy");
                glTexSubImage2D(GL_TEXTURE_2D,0,0,y,width,height,GL_RGBA,GL_UNSIGNED_BYTE,0L);
                if(glGetError()!=GL_NO_ERROR)throw new IllegalStateException("PBO image upload");
                slot.fence.insert();
                submissions++;
                return true;
            }
        } catch(RuntimeException failure) {
            failed=true;
            clear();
        }
        return false;
    }
    static void clear() {
        for(Slot slot:slots) {
            slot.fence.close();
            if(slot.id!=0){glDeleteBuffers(slot.id);slot.id=0;}
        }
    }
}
