package nlipse.io;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.File;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryFlag;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AtomicFilesTest {
    @TempDir
    Path temporaryDirectory;

    @Test
    void replacesTheDestinationOnlyAfterTheWriterCompletes() throws Exception {
        final Path target = temporaryDirectory.resolve("plot.txt");
        Files.writeString(target, "old", StandardCharsets.UTF_8);

        AtomicFiles.writeString(target, "new", StandardCharsets.UTF_8);

        assertEquals("new", Files.readString(target, StandardCharsets.UTF_8));
        assertFalse(hasTemporarySibling(target));
    }

    @Test
    void failedWritersLeaveTheOldDestinationAndNoTemporaryFile() throws Exception {
        final Path target = temporaryDirectory.resolve("plot.txt");
        Files.writeString(target, "old", StandardCharsets.UTF_8);

        assertThrows(IOException.class, () -> AtomicFiles.replace(target, temporary -> {
            Files.writeString(temporary, "partial", StandardCharsets.UTF_8);
            throw new IOException("simulated failure");
        }));

        assertEquals("old", Files.readString(target, StandardCharsets.UTF_8));
        assertFalse(hasTemporarySibling(target));
    }

    @Test
    void cleanupFailureDoesNotHideTheWriterFailure() throws Exception {
        final Path target = temporaryDirectory.resolve("plot.txt");
        Files.writeString(target, "old", StandardCharsets.UTF_8);

        final IOException failure = assertThrows(IOException.class,
                () -> AtomicFiles.replace(target, temporary -> {
                    Files.delete(temporary);
                    Files.createDirectory(temporary);
                    Files.writeString(temporary.resolve("child"), "partial",
                            StandardCharsets.UTF_8);
                    throw new IOException("primary writer failure");
                }));

        assertEquals("primary writer failure", failure.getMessage());
        assertEquals(1, failure.getSuppressed().length);
        assertEquals("old", Files.readString(target, StandardCharsets.UTF_8));
    }

    /** The message was only a path, and that of the temporary file. */
    @Test
    void aMissingFolderIsNamed() {
        final Path folder = temporaryDirectory.resolve("missing");
        assertFailure("The folder does not exist: " + folder, folder.resolve("plot.txt"));
    }

    @Test
    void aFolderWithoutWritePermissionIsNamed() throws Exception {
        final Path folder = Files.createDirectory(temporaryDirectory.resolve("closed"));
        allow(folder, "r-x------", EnumSet.complementOf(EnumSet.of(AclEntryPermission.ADD_FILE)));
        try {
            assumeTrue(!Files.isWritable(folder), "root may write everywhere");
            assertFailure("No permission to write to the folder: " + folder, folder.resolve("plot.txt"));
        } finally {
            allow(folder, "rwx------", EnumSet.allOf(AclEntryPermission.class));
        }
    }

    /** Inside a folder that the user may not look into, such as somebody else's, others look like missing ones. */
    @Test
    void aFolderOutOfSightIsNotCalledMissing() throws Exception {
        final Path outer = Files.createDirectory(temporaryDirectory.resolve("outer"));
        final Path inner = Files.createDirectory(outer.resolve("inner"));
        allow(inner, "---------", Set.of());
        allow(outer, "---------", Set.of());
        try {
            assumeTrue(!Files.isDirectory(inner), "root may look everywhere");
            assertFailure("No permission to write to the folder: " + inner, inner.resolve("plot.txt"));
        } finally {
            allow(outer, "rwx------", EnumSet.allOf(AclEntryPermission.class));
            allow(inner, "rwx------", EnumSet.allOf(AclEntryPermission.class));
        }
    }

    /** Windows can let one make files but not rename them. The message was only the two paths. */
    @Test
    void aFolderWithoutPermissionToRenameIsNamed() throws Exception {
        assumeTrue(File.separatorChar == '\\');
        final Path folder = Files.createDirectory(temporaryDirectory.resolve("dropped"));
        final Path old = Files.writeString(folder.resolve("old.txt"), "old", StandardCharsets.UTF_8);
        allow(folder, "", EnumSet.complementOf(
                EnumSet.of(AclEntryPermission.DELETE, AclEntryPermission.DELETE_CHILD)));
        try {
            assertFailure("No permission to rename files in the folder: " + folder, folder.resolve("new.txt"));
            assertFailure("No permission to rename files in the folder: " + folder, old);
            assertEquals("old", Files.readString(old, StandardCharsets.UTF_8));
        } finally {
            allow(folder, "", EnumSet.allOf(AclEntryPermission.class));
        }
    }

    /** Windows can let one make files but not write to them. The message was only the path of the temporary file. */
    @Test
    void aFolderWhoseFilesCannotBeWrittenIsNamed() throws Exception {
        assumeTrue(File.separatorChar == '\\');
        final Path folder = Files.createDirectory(temporaryDirectory.resolve("empty"));
        final Set<AclEntryPermission> all = EnumSet.allOf(AclEntryPermission.class);
        allow(folder, all, EnumSet.complementOf(EnumSet.of(AclEntryPermission.WRITE_DATA)));
        try {
            assertFailure("No permission to write to the folder: " + folder, folder.resolve("plot.txt"));
            assertFalse(hasTemporarySibling(folder.resolve("plot.txt")));
        } finally {
            allow(folder, all, all);
        }
    }

    /** Leaves the user who runs the test these rights to a folder, on Windows also to the files made in it. */
    private static void allow(final Path folder, final String posix, final Set<AclEntryPermission> windows)
            throws IOException {
        if (File.separatorChar == '\\') {
            allow(folder, windows, windows);
        } else {
            Files.setPosixFilePermissions(folder, PosixFilePermissions.fromString(posix));
        }
    }

    /** Leaves the user who runs the test these rights to a folder and those to the files made in it. */
    private static void allow(final Path folder, final Set<AclEntryPermission> rights,
            final Set<AclEntryPermission> toFiles) throws IOException {
        final AclEntry.Builder entry = AclEntry.newBuilder().setType(AclEntryType.ALLOW)
                .setPrincipal(folder.getFileSystem().getUserPrincipalLookupService()
                        .lookupPrincipalByName(System.getProperty("user.name")));
        Files.getFileAttributeView(folder, AclFileAttributeView.class).setAcl(List.of(
                entry.setPermissions(rights).build(),
                entry.setPermissions(toFiles).setFlags(AclEntryFlag.FILE_INHERIT, AclEntryFlag.INHERIT_ONLY).build()));
    }

    /** Windows lets nobody replace a file that is read-only or open in another program. */
    @Test
    void aFileThatCannotBeReplacedOnWindowsIsNamed() throws Exception {
        assumeTrue(File.separatorChar == '\\');
        final Path target = temporaryDirectory.resolve("plot.txt");
        Files.writeString(target, "old", StandardCharsets.UTF_8);
        assertTrue(target.toFile().setReadOnly());
        assertFailure("The file is read-only: " + target, target);
        assertTrue(target.toFile().setWritable(true));
        try (var open = new RandomAccessFile(target.toFile(), "r")) {
            assertFailure("The file cannot be replaced; another program may have it open: " + target, target);
            assertEquals(3, open.length());
        }
        assertEquals("old", Files.readString(target, StandardCharsets.UTF_8));
        assertFalse(hasTemporarySibling(target));
    }

    private static void assertFailure(final String message, final Path target) {
        assertEquals(message, assertThrows(IOException.class,
                () -> AtomicFiles.writeString(target, "new", StandardCharsets.UTF_8)).getMessage());
    }

    @Test
    void longTargetNamesStillSave() throws Exception {
        // 244 characters is a valid name; the whole of it in the temporary
        // file's name, plus the random suffix, was not
        final Path target = temporaryDirectory.resolve("a".repeat(240) + ".txt");

        AtomicFiles.writeString(target, "saved", StandardCharsets.UTF_8);

        assertEquals("saved", Files.readString(target, StandardCharsets.UTF_8));
        assertFalse(hasTemporarySibling(target));
    }

    /**
     * On POSIX systems a new file gets the umask's permissions and a replaced one
     * keeps its own: the owner-only temporary file made every save private.
     */
    @Test
    void savedFilesKeepOrdinaryPermissions() throws Exception {
        assumeTrue(temporaryDirectory.getFileSystem().supportedFileAttributeViews().contains("posix"));
        final Path control = Files.createFile(temporaryDirectory.resolve("control.txt"));
        final Path created = temporaryDirectory.resolve("created.txt");
        AtomicFiles.writeString(created, "new", StandardCharsets.UTF_8);
        assertEquals(Files.getPosixFilePermissions(control), Files.getPosixFilePermissions(created));

        final Path shared = temporaryDirectory.resolve("shared.txt");
        Files.writeString(shared, "old", StandardCharsets.UTF_8);
        final Set<PosixFilePermission> groupWritable = PosixFilePermissions.fromString("rw-rw-r--");
        Files.setPosixFilePermissions(shared, groupWritable);
        AtomicFiles.writeString(shared, "new", StandardCharsets.UTF_8);
        assertEquals(groupWritable, Files.getPosixFilePermissions(shared));
    }

    /**
     * Replacing a file is up to its directory, so a read-only target is replaced
     * and stays read-only. Its mode used to reach the temporary file before the
     * writer opened it, which then failed.
     */
    @Test
    void readOnlyTargetsAreReplacedAndStayReadOnly() throws Exception {
        assumeTrue(temporaryDirectory.getFileSystem().supportedFileAttributeViews().contains("posix"));
        final Path target = temporaryDirectory.resolve("locked.txt");
        Files.writeString(target, "old", StandardCharsets.UTF_8);
        final Set<PosixFilePermission> readOnly = PosixFilePermissions.fromString("r--r--r--");
        Files.setPosixFilePermissions(target, readOnly);

        AtomicFiles.writeString(target, "new", StandardCharsets.UTF_8);

        assertEquals("new", Files.readString(target, StandardCharsets.UTF_8));
        assertEquals(readOnly, Files.getPosixFilePermissions(target));
        assertFalse(hasTemporarySibling(target));
    }

    /**
     * Closing the window interrupts an export, and a writer may finish without
     * noticing, as Files.writeString does: the move then replaced the file that
     * "Close now" promised to keep.
     */
    @Test
    void interruptedWritesKeepTheOldDestination() throws Exception {
        final Path target = temporaryDirectory.resolve("plot.svg");
        Files.writeString(target, "old", StandardCharsets.UTF_8);
        try {
            assertThrows(InterruptedIOException.class, () -> AtomicFiles.replace(target, temporary -> {
                Files.writeString(temporary, "new", StandardCharsets.UTF_8);
                Thread.currentThread().interrupt();
            }));
        } finally {
            Thread.interrupted();
        }

        assertEquals("old", Files.readString(target, StandardCharsets.UTF_8));
        assertFalse(hasTemporarySibling(target));
    }

    private static boolean hasTemporarySibling(final Path target) throws IOException {
        try (Stream<Path> siblings = Files.list(target.toAbsolutePath().getParent())) {
            return siblings.anyMatch(path -> path.getFileName().toString().endsWith(".tmp"));
        }
    }
}
