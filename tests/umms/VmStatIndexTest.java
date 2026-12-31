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
            VmStatIndex.refresh(buf, data.length, keys, offsets);
            for (int i = 0; i < fields.length; i++) {
                if (offsets[i] != input.indexOf(fields[i] + " ")) throw new AssertionError(fields[i]);
            }
        }
        System.out.println("PASS: device vmstat, growth, stable repeat, shrink and optional counter");
    }
}
