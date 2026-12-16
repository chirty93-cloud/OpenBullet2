package org.openbullet.rurilib.values;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FileUtilsTest {
    private static final boolean WINDOWS = File.separatorChar == '\\';

    @Test
    void trimsOnlyAfterCleaningAndPreservesOrdinaryDots() {
        assertEquals("  a_b.txt_", FileUtils.replaceInvalidFileNameChars("  a///b.txt/..."));
        assertEquals("a_b.txt_", StringExtensions.toValidFileName("\u00a0 a///b.txt/...", true));
        assertEquals("ab.txt", StringExtensions.toValidFileName("  a///b.txt/...", false));
        assertEquals("report.", StringExtensions.toValidFileName("report.  "));
        assertEquals(".hidden", StringExtensions.toValidFileName(".hidden"));
        assertEquals("_", StringExtensions.toValidFileName("..."));
    }

    @Test
    void replacementIsLiteralAndMayBeEmpty() {
        assertEquals("ab", FileUtils.replaceInvalidFileNameChars("a\0/b...", null));
        assertEquals("a$1b$1", FileUtils.replaceInvalidFileNameChars("a//b...", "$1"));
        assertEquals("a\\b", FileUtils.replaceInvalidFileNameChars("a/b", "\\"));
        assertEquals("a_b", FileUtils.replaceInvalidFileNameChars("a" + "/".repeat(20000) + "b"));
    }

    @Test
    void followsHostFileNameRules() {
        String name = "a\\:*?\"<>|\tb";
        assertEquals(WINDOWS ? "a_b" : name, StringExtensions.toValidFileName(name));
        assertEquals("żółć_🌍", StringExtensions.toValidFileName("żółć/\0🌍"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", ".", "file.txt", "./file.txt", "a/../b", "a\\b/file.txt", "a\\..\\b"})
    void resolvesRelativePathsInsideTheBase(String path, @TempDir Path temp) {
        assertTrue(StringExtensions.isSubPathOf(path, temp.toString()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"..", "../outside", "a/../../outside", "..\\outside", "x\\..\\..\\outside"})
    void rejectsRelativePathsOutsideTheBase(String path, @TempDir Path temp) {
        assertFalse(StringExtensions.isSubPathOf(path, temp.toString()));
    }

    @Test
    void comparesEntirePathComponentsUsingHostCaseRules(@TempDir Path temp) {
        String base = temp.resolve("data").toString();
        assertTrue(StringExtensions.isSubPathOf(base, base));
        assertTrue(StringExtensions.isSubPathOf(base + "/file", base));
        assertFalse(StringExtensions.isSubPathOf(base + "-copy/file", base));
        assertFalse(StringExtensions.isSubPathOf(base + "/../other", base));
        assertEquals(WINDOWS, StringExtensions.isSubPathOf(temp.resolve("DATA/file").toString(), base));
    }

    @Test
    void allowsMissingFilesOnlyWithinTheWorkingDirectory() throws IOException {
        FileUtils.throwIfNotInCwd(Path.of("."));
        FileUtils.throwIfNotInCwd(Path.of("new-folder", "nested", "file.txt"));
        assertThrows(AccessDeniedException.class, () -> FileUtils.throwIfNotInCwd(Path.of("..")));
        assertThrows(AccessDeniedException.class, () -> FileUtils.throwIfNotInCwd(Path.of("folder/../../other")));
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    void checksExistingSymlinksAndDoesNotReuseDanglingNames(@TempDir Path outside) throws IOException {
        Path dir = Files.createTempDirectory(Path.of("."), "links-");
        Path link = dir.resolve("outside");
        Path dangling = dir.resolve("gone.txt");
        try {
            Files.createSymbolicLink(link, outside.toAbsolutePath());
            Files.createSymbolicLink(dangling, outside.resolve("absent").toAbsolutePath());
            assertTrue(StringExtensions.isSubPathOf("outside/report", dir.toString()));
            assertThrows(AccessDeniedException.class, () -> FileUtils.throwIfNotInCwd(link.resolve("report")));
            assertThrows(AccessDeniedException.class, () -> FileUtils.throwIfNotInCwd(link.resolve("..")));
            assertThrows(IOException.class, () -> FileUtils.throwIfNotInCwd(dangling));
            assertEquals(dir.resolve("gone1.txt"), FileUtils.getFirstAvailableFileName(dangling));
        } finally {
            Files.deleteIfExists(dangling);
            Files.deleteIfExists(link);
            Files.delete(dir);
        }
    }

    @ParameterizedTest
    @CsvSource({"report.txt,report1.txt,report2.txt", "a.b.zip,a.b1.zip,a.b2.zip",
            ".hidden,1.hidden,2.hidden", "data,data1,data2", "file7.txt,file71.txt,file72.txt"})
    void findsTheFirstGapWithoutCreatingAFile(String name, String first, String second,
                                              @TempDir Path temp) throws IOException {
        Path file = temp.resolve(name);
        assertEquals(file, FileUtils.getFirstAvailableFileName(file));
        Files.createFile(file);
        assertEquals(temp.resolve(first), FileUtils.getFirstAvailableFileName(file));
        Files.createFile(temp.resolve(first));
        assertEquals(temp.resolve(second), FileUtils.getFirstAvailableFileName(file));
        assertFalse(Files.exists(temp.resolve(second)));
    }

    @Test
    void treatsDirectoriesAsOccupiedAndRejectsDirectoryMarkers(@TempDir Path temp) throws IOException {
        Path folder = Files.createDirectory(temp.resolve("data"));
        assertEquals(temp.resolve("data1"), FileUtils.getFirstAvailableFileName(folder));
        assertThrows(IllegalArgumentException.class, () -> FileUtils.getFirstAvailableFileName(Path.of(".")));
        assertThrows(IllegalArgumentException.class, () -> FileUtils.getFirstAvailableFileName(Path.of("")));
    }

    @Test
    void createsOnlyMissingParentsAndPreservesFiles(@TempDir Path temp) throws IOException {
        Path file = temp.resolve("a/b/report.txt");
        FileUtils.createPath(file);
        assertTrue(Files.isDirectory(file.getParent()));
        assertFalse(Files.exists(file));
        Files.writeString(file, "existing");
        FileUtils.createPath(file);
        assertEquals("existing", Files.readString(file));
        assertThrows(IOException.class, () -> FileUtils.createPath(file.resolve("nested/child")));
    }

    @Test
    void distinguishesEmptyFilesAndFinalUnterminatedLines(@TempDir Path temp) throws IOException {
        Path file = temp.resolve("text");
        assertThrows(NoSuchFileException.class, () -> FileUtils.countLines(file));
        assertEquals(0, FileUtils.countLines(Files.createFile(file)));
        assertEquals(1, FileUtils.countLines(Files.writeString(file, "\n")));
        assertEquals(3, FileUtils.countLines(Files.writeString(file, "\r\n\r\r\n")));
        assertEquals(4, FileUtils.countLines(Files.writeString(file, "a\rb\nc\r\nd")));
        assertEquals(1, FileUtils.countLines(Files.writeString(file, "a".repeat(100000))));
    }

    @ParameterizedTest
    @ValueSource(strings = {"UTF-8", "UTF-16LE", "UTF-16BE", "UTF-32LE", "UTF-32BE"})
    void detectsByteOrderMarksAndCountsCrLfAcrossBuffers(String name, @TempDir Path temp) throws IOException {
        Path file = temp.resolve("lines.txt");
        Charset charset = Charset.forName(name);
        assertEquals(0, FileUtils.countLines(Files.writeString(file, "\ufeff", charset)));
        String text = "\ufeff" + "a".repeat(8191) + "\r\nżółć 🌍\r\nend";
        assertEquals(3, FileUtils.countLines(Files.writeString(file, text, charset)));
    }
}
