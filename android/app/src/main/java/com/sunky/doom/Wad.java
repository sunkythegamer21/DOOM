package com.sunky.doom;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** Works out which game an IWAD is. */
final class Wad {
    /** Names the engine looks for (see IdentifyVersion in d_main.c). */
    static final String[] NAMES = {
        "doom2.wad", "plutonia.wad", "tnt.wad", "doomu.wad", "doom.wad", "doom1.wad"
    };

    static String engineName(File file, String originalName) throws IOException {
        Set<String> lumps = new HashSet<>();
        try (RandomAccessFile in = new RandomAccessFile(file, "r")) {
            byte[] id = new byte[4];
            in.readFully(id);
            if (!"IWAD".equals(new String(id, StandardCharsets.US_ASCII))) {
                throw new IOException("No es un IWAD (los mods PWAD todavia no se cargan).");
            }
            int count = Integer.reverseBytes(in.readInt());
            int offset = Integer.reverseBytes(in.readInt());
            if (count <= 0 || offset < 12 || offset + count * 16L > in.length()) {
                throw new IOException("El archivo WAD esta incompleto o danado.");
            }
            byte[] directory = new byte[count * 16];
            in.seek(offset);
            in.readFully(directory);
            for (int i = 0; i < count; i++) {
                String name = new String(directory, i * 16 + 8, 8, StandardCharsets.US_ASCII);
                int end = name.indexOf('\0');
                lumps.add(end < 0 ? name : name.substring(0, end));
            }
        }
        String original = originalName.toLowerCase(Locale.ROOT);
        if (lumps.contains("MAP01")) {
            if (original.startsWith("tnt")) return "tnt.wad";
            if (original.startsWith("plutonia")) return "plutonia.wad";
            return "doom2.wad";
        }
        if (lumps.contains("E4M1")) return "doomu.wad";
        if (lumps.contains("E2M1")) return "doom.wad";
        if (lumps.contains("E1M1")) return "doom1.wad";
        throw new IOException("Este WAD no tiene mapas de DOOM.");
    }

    private Wad() {}
}
