package app.windroid;

import com.winlator.win32.PEParser;

import org.tukaani.xz.LZMAInputStream;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.zip.CRC32;

final class InnoExternalFiles {
    private static final int MAX_HEADER = 4 * 1024 * 1024;
    private static final byte[] SOURCE = "{src}\\".getBytes(StandardCharsets.UTF_16LE);
    private static final Pattern VERSION = Pattern.compile("Inno Setup Setup Data \\((?:5|6)\\.[\\d.]+\\) \\(u\\)");
    private static final Pattern LITERAL_PATH = Pattern.compile("[^{}:*?\"<>|/\\p{Cntrl}]+(?:\\\\[^{}:*?\"<>|/\\p{Cntrl}]+)*");

    static List<String> missing(File drive, File installer) {
        try {
            ByteBuffer loader = PEParser.readRawResource(installer, 11111, 128);
            if (loader == null || loader.limit() < 44 || loader.getInt(12) != 1
                    || !validCrc(loader.array(), 0, 40, loader.getInt(40))) return Collections.emptyList();
            long offset = Integer.toUnsignedLong(loader.getInt(32));
            Set<String> missing = new LinkedHashSet<>();
            for (String path : sourcePaths(readHeader(installer, offset))) {
                File source = WindowsAppInfo.resolveWindowsFile(drive, installer.getParentFile(), path);
                if (source == null) missing.add(path);
            }
            return new ArrayList<>(missing);
        }
        catch (IOException | RuntimeException ignored) {
            // Header detection is advisory. Unknown formats can still run normally.
            return Collections.emptyList();
        }
    }

    private static byte[] readHeader(File installer, long offset) throws IOException {
        try (RandomAccessFile input = new RandomAccessFile(installer, "r")) {
            input.seek(offset);
            byte[] version = new byte[64];
            input.readFully(version);
            if (!VERSION.matcher(new String(version, StandardCharsets.US_ASCII).trim()).matches()) return new byte[0];

            int checksum = Integer.reverseBytes(input.readInt());
            byte[] block = new byte[5];
            input.readFully(block);
            int size = ByteBuffer.wrap(block).order(ByteOrder.LITTLE_ENDIAN).getInt();
            if (size <= 4 || size > MAX_HEADER || size > input.length() - input.getFilePointer()
                    || !validCrc(block, 0, block.length, checksum)) return new byte[0];
            ByteArrayOutputStream payload = new ByteArrayOutputStream(size);
            byte[] chunk = new byte[4096];
            while (size > 4) {
                int expected = Integer.reverseBytes(input.readInt());
                int count = Math.min(chunk.length, size - 4);
                input.readFully(chunk, 0, count);
                if (!validCrc(chunk, 0, count, expected)) return new byte[0];
                payload.write(chunk, 0, count);
                size -= count + 4;
            }
            if (size != 0) return new byte[0];
            byte[] bytes = payload.toByteArray();
            if (block[4] == 0) return bytes;
            if (block[4] != 1 || bytes.length < 5) return new byte[0];
            int dictionary = ByteBuffer.wrap(bytes, 1, 4).order(ByteOrder.LITTLE_ENDIAN).getInt();
            if (dictionary < 0 || dictionary > 16 * 1024 * 1024) return new byte[0];
            try (InputStream decoded = new LZMAInputStream(
                    new ByteArrayInputStream(bytes, 5, bytes.length - 5), -1, bytes[0], dictionary)) {
                ByteArrayOutputStream result = new ByteArrayOutputStream();
                int count;
                while ((count = decoded.read(chunk)) != -1) {
                    if (result.size() + count > MAX_HEADER) return new byte[0];
                    result.write(chunk, 0, count);
                }
                return result.toByteArray();
            }
        }
    }

    private static List<String> sourcePaths(byte[] header) {
        ByteBuffer bytes = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN);
        List<String> paths = new ArrayList<>();
        // Inno's file records start with consecutive length-prefixed source and destination strings.
        // Only report concrete source paths followed by an {app} destination.
        for (int start = 4; start <= header.length - SOURCE.length - 12; start++) {
            if (header[start] != SOURCE[0]) continue;
            int length = bytes.getInt(start - 4);
            if (length <= SOURCE.length || length > 2048 || (length & 1) != 0
                    || length > header.length - start - 4) continue;
            int matched = 0;
            while (matched < SOURCE.length && header[start + matched] == SOURCE[matched]) matched++;
            if (matched != SOURCE.length) continue;
            int next = start + length;
            int destinationLength = bytes.getInt(next);
            if (destinationLength < 10 || destinationLength > 2048 || (destinationLength & 1) != 0
                    || destinationLength > header.length - next - 4
                    || !new String(header, next + 4, 10, StandardCharsets.UTF_16LE).equals("{app}")) continue;
            String path = new String(header, start + SOURCE.length, length - SOURCE.length, StandardCharsets.UTF_16LE);
            if (LITERAL_PATH.matcher(path).matches()) paths.add(path);
        }
        return paths;
    }

    private static boolean validCrc(byte[] data, int start, int size, int expected) {
        CRC32 crc = new CRC32();
        crc.update(data, start, size);
        return (int)crc.getValue() == expected;
    }
}
