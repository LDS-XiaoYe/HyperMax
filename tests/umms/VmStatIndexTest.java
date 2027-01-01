// SPDX-License-Identifier: AGPL-3.0-or-later
package com.hypermax.libhook.appbase.systemframework;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

public final class VmStatIndexTest {
    public static void main(String[] args) throws Exception {
        String sample = Files.readString(Path.of(args[0]));
        String[] fields = {"pgmajfault", "pgsteal_kswapd", "pgsteal_direct",
                "workingset_refault_file", "workingset_refault"};
        byte[][] keys = Arrays.stream(fields).map(s -> s.getBytes(StandardCharsets.US_ASCII))
                .toArray(byte[][]::new);
        int[] offsets = Arrays.stream(fields).mapToInt(s -> sample.indexOf(s + " ")).toArray();
        String longer = "extra 1234567890\n" + sample.replaceFirst("nr_free_pages [0-9]+",
                "nr_free_pages 123456789012");
        byte[] buf = new byte[longer.length() + sample.length()];
        for (String input : new String[]{sample, longer, longer, sample}) {
            byte[] data = input.getBytes(StandardCharsets.US_ASCII);
            System.arraycopy(data, 0, buf, 0, data.length);
            int expected = 0;
            for (int i = 0; i < fields.length; i++) {
                if (offsets[i] != input.indexOf(fields[i] + " ")) expected++;
            }
            if (VmStatIndex.refresh(buf, data.length, keys, offsets) != expected) {
                throw new AssertionError("unexpected repair count");
            }
            for (int i = 0; i < fields.length; i++) {
                if (offsets[i] != input.indexOf(fields[i] + " ")) throw new AssertionError(fields[i]);
            }
        }

        String snapshot = "pgmajfault 2\nworkingset_refault_anon 301\nworkingset_refault_file 402\npgsteal_direct 8\n";
        byte[] data = snapshot.getBytes(StandardCharsets.US_ASCII);
        int anon = snapshot.indexOf("workingset_refault_anon");
        int file = snapshot.indexOf("workingset_refault_file");
        int[] slots = {0, -1, -1, anon, -1};
        int[] original = slots.clone();
        for (String invalid : new String[]{snapshot.substring(0, file + 8),
                snapshot.replace("402", "40x"), snapshot.replace("refault_file", "other_field")}) {
            byte[] partial = invalid.getBytes(StandardCharsets.US_ASCII);
            if (VmStatIndex.refresh(partial, partial.length, keys, slots) != 0 || !Arrays.equals(slots, original)) {
                throw new AssertionError("unconfirmed replacement");
            }
        }
        if (VmStatIndex.refresh(data, data.length, keys, slots) != 1
                || !Arrays.equals(slots, new int[]{0, -1, -1, file, -1})
                || VmStatIndex.refresh(data, data.length, keys, slots) != 0) {
            throw new AssertionError("only refault_file should move, once");
        }
        System.out.println("PASS: device growth/shrink, stable 0, invalid 0, refault 1 then 0, absent slots unchanged");
    }
}
