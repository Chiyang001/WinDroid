package app.windroid;

import com.winlator.R;

import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipFile;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.zip.CRC32;

final class WindowsZipImport {
    private static final int MAX_ENTRIES = 20_000;
    private static final int MAX_DEPTH = 40;

    static void extract(File archive, Path folder, long space) throws IOException {
        Map<String, String> names = new HashMap<>();
        byte[] buffer = new byte[128 * 1024];
        int entries = 0;
        try (ZipFile zip = ZipFile.builder().setFile(archive).setCharset(Charset.forName("CP437")).get()) {
            Enumeration<ZipArchiveEntry> files = zip.getEntries();
            while (files.hasMoreElements()) {
                ZipArchiveEntry entry = files.nextElement();
                if (++entries > MAX_ENTRIES || entry.isUnixSymlink() || !zip.canReadEntryData(entry)) {
                    throw new WinDroidException(R.string.wd_error_zip_entry);
                }
                String name = entry.getName().replace('\\', '/');
                boolean directory = entry.isDirectory() || name.endsWith("/");
                if (directory) name = name.substring(0, name.length() - 1);
                Path output = outputPath(folder, name, names);
                if (directory) {
                    Files.createDirectories(output);
                    continue;
                }
                long size = entry.getSize();
                if (size < 0) throw new WinDroidException(R.string.wd_error_zip_entry);
                if (size > space) throw new WinDroidException(R.string.wd_error_import_space);
                Files.createDirectories(output.getParent());
                try (InputStream source = zip.getInputStream(entry);
                     OutputStream destination = Files.newOutputStream(output, StandardOpenOption.CREATE_NEW,
                             StandardOpenOption.WRITE)) {
                    CRC32 checksum = new CRC32();
                    long copied = 0;
                    int count;
                    while ((count = source.read(buffer)) != -1) {
                        copied += count;
                        if (copied > size) throw new WinDroidException(R.string.wd_error_zip_entry);
                        destination.write(buffer, 0, count);
                        checksum.update(buffer, 0, count);
                    }
                    if (copied != size || checksum.getValue() != entry.getCrc()) {
                        throw new WinDroidException(R.string.wd_error_zip_entry);
                    }
                }
                space -= size;
            }
        }
        catch (IOException error) {
            if (error instanceof WinDroidException) throw error;
            throw new WinDroidException(R.string.wd_error_zip_entry, error);
        }
    }

    private static Path outputPath(Path root, String name, Map<String, String> names) throws IOException {
        String[] parts = name.split("/", -1);
        if (parts.length > MAX_DEPTH) throw new WinDroidException(R.string.wd_error_zip_entry);
        Path output = root;
        for (String part : parts) {
            if (!WindowsEnvironment.isWindowsFilename(part)) throw new WinDroidException(R.string.wd_error_zip_entry);
            output = output.resolve(part);
            String path = root.relativize(output).toString();
            String previous = names.putIfAbsent(path.toLowerCase(Locale.ROOT), path);
            if (previous != null && !previous.equals(path)) throw new WinDroidException(R.string.wd_error_zip_entry);
        }
        return output;
    }
}
