// SPDX-License-Identifier: LGPL-3.0-only
// Copyright (c) 2026 RTMU Optimization contributors.

package asyncrail;

/** Four second-level size classes per power of two, starting at 16 KiB.
 * Whole GL objects are stored in the bins; this is not a shared-address arena.
 */
final class BufferClasses {
    static final int MIN=16*1024;
    static final int COUNT=48;
    private BufferClasses() {}

    static int capacity(int bin) {
        if(bin<0 || bin>=COUNT)throw new IllegalArgumentException("buffer class");
        int base=MIN<<(bin/4);
        return base+(base/4)*(bin%4);
    }

    static int bin(int bytes) {
        if(bytes<0 || bytes>capacity(COUNT-1))return -1;
        if(bytes<=MIN)return 0;
        int level=31-Integer.numberOfLeadingZeros(bytes)-Integer.numberOfTrailingZeros(MIN);
        int base=MIN<<level;
        int step=base/4;
        int result=level*4+(bytes-base+step-1)/step;
        return result<COUNT?result:-1;
    }
}
