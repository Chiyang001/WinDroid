package app.windroid;

import com.winlator.R;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;

public class WindowsZipImportTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    @Test public void keepsNestedFilesTogether() throws IOException {
        File archive = archive("setup.exe", "配套数据/game.dat", "配套数据/notes.txt");
        Path contents = temporary.newFolder("contents").toPath();
        WindowsZipImport.extract(archive, contents, 1024);
        assertEquals("配套数据/game.dat", new String(Files.readAllBytes(contents.resolve("配套数据/game.dat")),
                StandardCharsets.UTF_8));
        assertEquals("setup.exe", new String(Files.readAllBytes(contents.resolve("setup.exe")), StandardCharsets.UTF_8));
    }

    @Test public void rejectsPathsOutsideTheImportFolder() throws IOException {
        File archive = archive("..\\outside.txt");
        Path contents = temporary.newFolder("contents").toPath();
        assertThrows(WinDroidException.class, () -> WindowsZipImport.extract(archive, contents, 1024));
        assertFalse(Files.exists(contents.resolveSibling("outside.txt")));
    }

    @Test public void rejectsCaseCollisionsInWindowsPaths() throws IOException {
        File archive = archive("Data/game.dat", "data/notes.txt");
        Path contents = temporary.newFolder("contents").toPath();
        assertThrows(WinDroidException.class, () -> WindowsZipImport.extract(archive, contents, 1024));
    }

    @Test public void stopsWhenTheExtractedFilesExceedAvailableSpace() throws IOException {
        File archive = archive("large.dat");
        Path contents = temporary.newFolder("contents").toPath();
        WinDroidException error = assertThrows(WinDroidException.class,
                () -> WindowsZipImport.extract(archive, contents, 1));
        assertEquals(R.string.wd_error_import_space, error.messageId);
        assertFalse(Files.exists(contents.resolve("large.dat")));
    }

    private File archive(String... names) throws IOException {
        File archive = temporary.newFile("import.zip");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(archive.toPath()))) {
            for (String name : names) {
                zip.putNextEntry(new ZipEntry(name));
                zip.write(name.getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
        return archive;
    }
}
