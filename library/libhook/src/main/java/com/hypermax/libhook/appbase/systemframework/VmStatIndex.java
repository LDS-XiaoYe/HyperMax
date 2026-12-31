// SPDX-License-Identifier: AGPL-3.0-or-later
package com.hypermax.libhook.appbase.systemframework;

import java.util.Arrays;

final class VmStatIndex {
    static void refresh(byte[] buf, int size, byte[][] keys, int[] offsets) {
        for (int i = 0; i < keys.length; i++) {
            int pos = offsets[i];
            if (pos < 0) continue; // Optional kernel counters can be absent.
            byte[] key = keys[i];
            int end = pos + key.length;
            if (end < size && (pos == 0 || buf[pos - 1] == '\n') && buf[end] == ' '
                    && Arrays.equals(buf, pos, end, key, 0, key.length)) continue;

            // A changed digit count can shift every following line. Reindex once, in place.
            Arrays.fill(offsets, -1);
            for (int start = 0; start < size;) {
                int split = start;
                while (split < size && buf[split] != ' ' && buf[split] != '\n') split++;
                int next = split;
                while (next < size && buf[next] != '\n') next++;
                if (split + 1 < next) {
                    for (int j = 0; j < keys.length; j++) {
                        byte[] candidate = keys[j];
                        if (candidate.length == split - start
                                && Arrays.equals(buf, start, split, candidate, 0, candidate.length)) {
                            offsets[j] = start;
                            break;
                        }
                    }
                }
                start = next + 1;
            }
            return;
        }
    }
}
