// SPDX-License-Identifier: AGPL-3.0-or-later
package com.hypermax.libhook.appbase.systemframework;

import java.util.Arrays;

final class VmStatIndex {
    // The offsets belong to UMMS. Never clear its table or enable an absent slot.
    static int refresh(byte[] buf, int size, byte[][] keys, int[] offsets) {
        if (size <= 0 || size > buf.length || buf[size - 1] != '\n') return 0;
        int first = 0;
        while (first < keys.length) {
            int pos = offsets[first];
            if (pos >= 0 && !matches(buf, size, keys[first], pos)) break;
            first++;
        }
        if (first == keys.length) return 0;

        // A counter growing by one digit can move several lines. Scan the snapshot once.
        int repaired = 0;
        for (int start = 0; start < size;) {
            int split = start;
            while (buf[split] != ' ' && buf[split] != '\n') split++;
            int next = split;
            while (buf[next] != '\n') next++;
            for (int j = first; j < keys.length; j++) {
                int pos = offsets[j];
                byte[] key = keys[j];
                if (pos < 0 || pos == start || key.length != split - start
                        || !Arrays.equals(buf, start, split, key, 0, key.length)
                        || matches(buf, size, key, pos)) continue;
                int end = next > split && buf[next - 1] == '\r' ? next - 1 : next;
                int value = split + 1;
                int digit = value;
                while (digit < end && buf[digit] >= '0' && buf[digit] <= '9') digit++;
                if (digit > value && digit == end) {
                    offsets[j] = start;
                    repaired++;
                }
                break;
            }
            start = next + 1;
        }
        return repaired;
    }

    private static boolean matches(byte[] buf, int size, byte[] key, int pos) {
        return pos < size - key.length && (pos == 0 || buf[pos - 1] == '\n')
                && buf[pos + key.length] == ' '
                && Arrays.equals(buf, pos, pos + key.length, key, 0, key.length);
    }
}
