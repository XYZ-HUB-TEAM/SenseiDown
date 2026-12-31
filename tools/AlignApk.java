import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.*;

/**
 * Pure-Java APK packager & aligner:
 * - Stores resources.arsc uncompressed & 4-byte aligned (required for API 30+)
 * - Stores lib/*.so uncompressed & 16384-byte (16 KB) aligned (Android 15+ ready)
 * - Keeps all other entries compressed (DEFLATED) and preserves entry data cleanly
 * - Adds res/raw/ytdlp uncompressed or deflated cleanly
 */
public class AlignApk {
    private static void writeLe16(OutputStream out, int v) throws IOException {
        out.write(v & 0xff);
        out.write((v >>> 8) & 0xff);
    }

    private static void writeLe32(OutputStream out, long v) throws IOException {
        out.write((int) (v & 0xff));
        out.write((int) ((v >>> 8) & 0xff));
        out.write((int) ((v >>> 16) & 0xff));
        out.write((int) ((v >>> 24) & 0xff));
    }

    private static class CentralEntry {
        String name;
        byte[] nameBytes;
        int method;
        long crc;
        long compSize;
        long uncompSize;
        long localHeaderOffset;
        int modTime;
        int modDate;
    }

    private static long computeCrc(byte[] data) {
        CRC32 crc = new CRC32();
        crc.update(data);
        return crc.getValue();
    }

    private static byte[] deflateBytes(byte[] data) {
        Deflater def = new Deflater(Deflater.DEFAULT_COMPRESSION, true);
        def.setInput(data);
        def.finish();
        ByteArrayOutputStream bos = new ByteArrayOutputStream(data.length / 2 + 16);
        byte[] buf = new byte[16384];
        while (!def.finished()) {
            int n = def.deflate(buf);
            bos.write(buf, 0, n);
        }
        def.end();
        return bos.toByteArray();
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[32768];
        int n;
        while ((n = in.read(buf)) != -1) {
            bos.write(buf, 0, n);
        }
        return bos.toByteArray();
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 3) {
            System.err.println("Usage: AlignApk <input.apk> <output.apk> <extraDir>");
            System.exit(1);
        }
        File inputApk = new File(args[0]);
        File outputApk = new File(args[1]);
        File extraDir = new File(args[2]);

        LinkedHashMap<String, byte[]> files = new LinkedHashMap<>();

        try (ZipInputStream zin = new ZipInputStream(new BufferedInputStream(new FileInputStream(inputApk)))) {
            ZipEntry e;
            while ((e = zin.getNextEntry()) != null) {
                if (e.isDirectory()) continue;
                String name = e.getName();
                if (name.startsWith("META-INF/")) continue;
                files.put(name, readAll(zin));
            }
        }

        // Add files from extraDir (e.g. classes*.dex, lib/arm64-v8a/*.so)
        collectFiles(extraDir, extraDir, files);

        List<CentralEntry> central = new ArrayList<>();
        long offset = 0L;

        try (BufferedOutputStream out = new BufferedOutputStream(new FileOutputStream(outputApk), 65536)) {
            for (Map.Entry<String, byte[]> entry : files.entrySet()) {
                String name = entry.getKey();
                byte[] raw = entry.getValue();
                byte[] nameBytes = name.getBytes(StandardCharsets.UTF_8);

                boolean storeUncompressed = name.equals("resources.arsc")
                        || name.endsWith(".so")
                        || name.equals("res/raw/ytdlp");
                int align = 0;
                if (name.equals("resources.arsc")) {
                    align = 4;
                } else if (name.endsWith(".so")) {
                    align = 16384; // 16 KB alignment for Android 15/16
                } else if (storeUncompressed) {
                    align = 4;
                }

                long crc = computeCrc(raw);
                byte[] payload;
                int method;
                if (storeUncompressed) {
                    payload = raw;
                    method = 0; // STORED
                } else {
                    byte[] def = deflateBytes(raw);
                    if (def.length < raw.length) {
                        payload = def;
                        method = 8; // DEFLATED
                    } else {
                        payload = raw;
                        method = 0;
                        align = 4;
                    }
                }

                int extraLen = 0;
                if (method == 0 && align > 1) {
                    long dataStart = offset + 30 + nameBytes.length;
                    long rem = dataStart % align;
                    if (rem != 0) {
                        extraLen = (int) (align - rem);
                    }
                }

                CentralEntry ce = new CentralEntry();
                ce.name = name;
                ce.nameBytes = nameBytes;
                ce.method = method;
                ce.crc = crc;
                ce.compSize = payload.length;
                ce.uncompSize = raw.length;
                ce.localHeaderOffset = offset;
                ce.modTime = 0;
                ce.modDate = 0x5421; // deterministic date
                central.add(ce);

                // Local File Header
                writeLe32(out, 0x04034b50L);
                writeLe16(out, 20);
                writeLe16(out, 0x0800); // UTF-8
                writeLe16(out, method);
                writeLe16(out, ce.modTime);
                writeLe16(out, ce.modDate);
                writeLe32(out, crc);
                writeLe32(out, payload.length);
                writeLe32(out, raw.length);
                writeLe16(out, nameBytes.length);
                writeLe16(out, extraLen);
                out.write(nameBytes);
                if (extraLen > 0) {
                    out.write(new byte[extraLen]);
                }
                out.write(payload);
                offset += 30 + nameBytes.length + extraLen + payload.length;
            }

            long cdOffset = offset;
            long cdSize = 0L;
            for (CentralEntry ce : central) {
                writeLe32(out, 0x02014b50L);
                writeLe16(out, 20);
                writeLe16(out, 20);
                writeLe16(out, 0x0800);
                writeLe16(out, ce.method);
                writeLe16(out, ce.modTime);
                writeLe16(out, ce.modDate);
                writeLe32(out, ce.crc);
                writeLe32(out, ce.compSize);
                writeLe32(out, ce.uncompSize);
                writeLe16(out, ce.nameBytes.length);
                writeLe16(out, 0); // extra length
                writeLe16(out, 0); // comment length
                writeLe16(out, 0); // disk start
                writeLe16(out, 0); // internal attrs
                writeLe32(out, 0); // external attrs
                writeLe32(out, ce.localHeaderOffset);
                out.write(ce.nameBytes);
                cdSize += 46 + ce.nameBytes.length;
            }

            // End of Central Directory
            writeLe32(out, 0x06054b50L);
            writeLe16(out, 0);
            writeLe16(out, 0);
            writeLe16(out, central.size());
            writeLe16(out, central.size());
            writeLe32(out, cdSize);
            writeLe32(out, cdOffset);
            writeLe16(out, 0);
        }

        System.out.println("Aligned APK written: " + outputApk.getAbsolutePath() + " (" + central.size() + " entries, " + outputApk.length() + " bytes)");
    }

    private static void collectFiles(File root, File cur, LinkedHashMap<String, byte[]> out) throws IOException {
        File[] children = cur.listFiles();
        if (children == null) return;
        Arrays.sort(children, Comparator.comparing(File::getName));
        for (File f : children) {
            if (f.isDirectory()) {
                collectFiles(root, f, out);
            } else {
                String rel = root.toURI().relativize(f.toURI()).getPath().replace(File.separatorChar, '/');
                try (FileInputStream in = new FileInputStream(f)) {
                    out.put(rel, readAll(in));
                }
            }
        }
    }
}
