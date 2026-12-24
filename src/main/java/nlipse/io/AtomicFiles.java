package nlipse.io;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.charset.Charset;
import java.nio.file.AccessDeniedException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.ThreadLocalRandom;

/** Same-directory temporary writes followed by atomic destination replacement where supported. */
public final class AtomicFiles {
    /** Code points of the target's name that the temporary file's name keeps. */
    private static final int TEMPORARY_NAME_STEM = 40;
    private static final String CLOSED_FOLDER = "No permission to write to the folder: ";

    @FunctionalInterface
    public interface TemporaryWriter {
        void write(Path temporary) throws IOException;
    }

    private AtomicFiles() {
    }

    public static void writeString(final Path target, final CharSequence content,
            final Charset charset) throws IOException {
        replace(target, temporary -> Files.writeString(temporary, content, charset));
    }

    public static void replace(final Path target, final TemporaryWriter writer)
            throws IOException {
        if (target == null || writer == null) {
            throw new IllegalArgumentException("Target and writer are required");
        }
        final Path absolute = target.toAbsolutePath();
        final Path parent = absolute.getParent();
        if (parent == null) {
            throw new IOException("Target file has no parent directory: " + target);
        }
        // The temporary name starts like the target's, but not with all of it: a
        // long name plus the random suffix would pass the 255-character limit
        final String stem = absolute.getFileName().toString().codePoints()
                .limit(TEMPORARY_NAME_STEM)
                .collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append)
                .toString();
        final Path temporary = createSibling(parent, "." + stem + '-');
        boolean moved = false;
        Throwable primaryFailure = null;
        try {
            try {
                writer.write(temporary);
            } catch (final AccessDeniedException denied) {
                // Windows can let one make a file, but not write to it afterwards
                throw new IOException(CLOSED_FOLDER + parent, denied);
            }
            // Only after writing: a read-only target's mode would lock the writer out
            keepPermissions(absolute, temporary);
            if (Thread.currentThread().isInterrupted()) {
                // A cancelled write keeps the old file, also from a writer that
                // ignores interrupts, as Files.writeString does
                throw new InterruptedIOException("Writing " + target + " was interrupted");
            }
            try {
                Files.move(temporary, absolute,
                        StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (final AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary, absolute, StandardCopyOption.REPLACE_EXISTING);
            } catch (final AccessDeniedException denied) {
                throw new IOException(whyRefused(temporary, absolute), denied);
            }
            moved = true;
        } catch (final IOException | RuntimeException | Error failure) {
            primaryFailure = failure;
            throw failure;
        } finally {
            if (!moved) {
                try {
                    Files.deleteIfExists(temporary);
                } catch (final IOException | RuntimeException cleanupFailure) {
                    if (primaryFailure != null) {
                        primaryFailure.addSuppressed(cleanupFailure);
                    } else {
                        throw cleanupFailure;
                    }
                }
            }
        }
    }

    /**
     * Why Windows did not move the temporary file to its target. To rename a file takes the same
     * permission as to delete it, so deleting it, which is due anyway, tells whether that is missing.
     */
    private static String whyRefused(final Path temporary, final Path target) {
        try {
            Files.delete(temporary);
        } catch (final IOException kept) {
            return "No permission to rename files in the folder: " + target.getParent();
        }
        return (Files.isWritable(target)
                ? "The file cannot be replaced; another program may have it open: "
                : "The file is read-only: ") + target;
    }

    /**
     * A new empty file beside the target. {@code Files.createTempFile} would make
     * it owner-only on POSIX systems, and the move keeps that, so every saved or
     * exported file became private; a plain new file gets the umask's permissions.
     * If the folder is missing or closed, it shows here: the exceptions for that say
     * nothing but the path, and it is the candidate's. A folder inside one that is closed
     * looks like a missing one, but the access to it is denied.
     */
    private static Path createSibling(final Path parent, final String prefix) throws IOException {
        while (true) {
            final Path candidate = parent.resolve(
                    prefix + Long.toUnsignedString(ThreadLocalRandom.current().nextLong(), 36) + ".tmp");
            try {
                return Files.createFile(candidate);
            } catch (final FileAlreadyExistsException taken) {
                // Another writer's name; draw again
            } catch (final NoSuchFileException | AccessDeniedException refused) {
                throw new IOException((refused instanceof AccessDeniedException || Files.isDirectory(parent)
                        ? CLOSED_FOLDER : "The folder does not exist: ") + parent, refused);
            }
        }
    }

    /** A replaced file keeps its POSIX permissions; replacing must not narrow or widen them. */
    private static void keepPermissions(final Path target, final Path temporary) throws IOException {
        if (!temporary.getFileSystem().supportedFileAttributeViews().contains("posix")) {
            return;
        }
        try {
            Files.setPosixFilePermissions(temporary, Files.getPosixFilePermissions(target));
        } catch (final NoSuchFileException newTarget) {
            // A new file keeps the umask's permissions
        }
    }
}
