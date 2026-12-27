package com.fileshare.file;

import com.fileshare.contracts.config.AppConfig;
import com.fileshare.contracts.model.FileMetadata;
import com.fileshare.contracts.port.FileService;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.UUID;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Real local filesystem implementation of FileService.
 * Provides file metadata, safe temporary paths, and download finalization.
 */
public class LocalFileService implements FileService {

    private final AppConfig config;

    public LocalFileService(AppConfig config) {
        this.config = config;
    }

    private static final ConcurrentHashMap<Path, ReentrantLock> FINALIZATION_LOCKS = new ConcurrentHashMap<>();

    @Override
    public FileMetadata describe(Path file, String transferId) throws IOException {
        if (file == null || !Files.isRegularFile(file) || !Files.isReadable(file)) {
            throw new IOException("Not a readable regular file: " + file);
        }

        long size = Files.size(file);

        if (config.maxFileSizeBytes() > 0 && size > config.maxFileSizeBytes()) {
            throw new IOException("File exceeds maximum allowed size");
        }

        String sha256 = FileHasher.sha256(file);

        return new FileMetadata(
                transferId,
                file.getFileName().toString(),
                size,
                sha256);
    }

    @Override
    public void deletePartFile(Path partFile) {
        if (partFile == null) {
            return;
        }

        try {
            Path candidate = partFile.toAbsolutePath().normalize();

            if (candidate.getFileName() == null
                    || !candidate.getFileName().toString().endsWith(".part")
                    || Files.isSymbolicLink(candidate)) {
                return;
            }

            Path parent = candidate.getParent();

            if (parent == null || !Files.isDirectory(parent)) {
                return;
            }

            // Resolve the real parent to prevent directory traversal
            // through symbolic links.
            Path realParent = parent.toRealPath();
            Path safePath = realParent.resolve(candidate.getFileName());

            if (Files.isSymbolicLink(safePath)
                    || !Files.isRegularFile(safePath, LinkOption.NOFOLLOW_LINKS)) {
                return;
            }

            Files.deleteIfExists(safePath);

        } catch (IOException | SecurityException | IllegalArgumentException ignored) {
            // Best-effort cleanup: never throw.
        }
    }

    @Override
    public Path partFileFor(Path targetDir, String untrustedFileName) throws IOException {
        if (targetDir == null) {
            throw new IOException("Target directory must not be null");
        }

        // Validate and sanitize the incoming filename.
        String safeName = ValidationUtils.sanitizeFileName(untrustedFileName);

        // Create the destination directory if it does not exist.
        Path directory = Files.createDirectories(targetDir).toRealPath();

        if (!Files.isDirectory(directory)) {
            throw new IOException("Target path is not a directory");
        }

        if (!Files.isWritable(directory)) {
            throw new IOException("Target directory is not writable");
        }

        // Generate a unique temporary filename.
        String suffix = "." + UUID.randomUUID() + ".part";
        int availableBytes = 255 - suffix.getBytes(StandardCharsets.UTF_8).length;

        StringBuilder prefix = new StringBuilder();
        int usedBytes = 0;

        for (int offset = 0; offset < safeName.length();) {
            int codePoint = safeName.codePointAt(offset);
            String character = new String(Character.toChars(codePoint));
            int bytes = character.getBytes(StandardCharsets.UTF_8).length;

            if (usedBytes + bytes > availableBytes) {
                break;
            }

            prefix.append(character);
            usedBytes += bytes;
            offset += Character.charCount(codePoint);
        }

        String partFileName = prefix + suffix;
        Path candidate = directory.resolve(partFileName);

        // Verify that the generated path remains inside the destination.
        return ValidationUtils.requireInside(directory, candidate);
    }

    @Override
    public Path finalizeDownload(
            Path partFile,
            Path targetDir,
            String untrustedFileName) throws IOException {

        if (partFile == null || targetDir == null) {
            throw new IOException("Part file and target directory must not be null");
        }

        String safeName = ValidationUtils.sanitizeFileName(untrustedFileName);
        Path directory = Files.createDirectories(targetDir).toRealPath();

        if (!Files.isDirectory(directory) || !Files.isWritable(directory)) {
            throw new IOException("Target directory is not writable");
        }

        Path safePartFile;

        try {
            safePartFile = ValidationUtils.requireInside(directory, partFile);
        } catch (IllegalArgumentException exception) {
            throw new IOException("Invalid part file location", exception);
        }

        if (!safePartFile.getParent().equals(directory)
                || Files.isSymbolicLink(safePartFile)
                || !Files.isRegularFile(safePartFile, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Invalid temporary part file");
        }

        int dot = safeName.lastIndexOf('.');
        String baseName = dot > 0 ? safeName.substring(0, dot) : safeName;
        String extension = dot > 0 ? safeName.substring(dot) : "";

        for (int index = 0;; index++) {
            String candidateName;

            if (index == 0) {
                candidateName = safeName;
            } else {
                String suffix = " (" + index + ")";
                int maxBaseBytes = 255
                        - suffix.getBytes(StandardCharsets.UTF_8).length
                        - extension.getBytes(StandardCharsets.UTF_8).length;

                if (maxBaseBytes < 0) {
                    throw new IOException("Filename extension is too long");
                }

                StringBuilder shortenedBase = new StringBuilder();
                int usedBytes = 0;

                for (int offset = 0; offset < baseName.length();) {
                    int codePoint = baseName.codePointAt(offset);
                    String character = new String(Character.toChars(codePoint));
                    int bytes = character.getBytes(StandardCharsets.UTF_8).length;

                    if (usedBytes + bytes > maxBaseBytes) {
                        break;
                    }

                    shortenedBase.append(character);
                    usedBytes += bytes;
                    offset += Character.charCount(codePoint);
                }

                candidateName = shortenedBase + suffix + extension;
            }

            Path destination = directory.resolve(candidateName);

            try {
                // Atomic, no-clobber publication: fails if destination exists.
                Files.createLink(destination, safePartFile);

                // Destination now references the complete file.
                // Cleanup is best-effort because publication has succeeded.
                try {
                    Files.deleteIfExists(safePartFile);
                } catch (IOException ignored) {
                    // The published destination remains valid.
                }

                return destination;

            } catch (FileAlreadyExistsException ignored) {
                // Another download already claimed this name.
                // Try the next numbered filename.

            } catch (UnsupportedOperationException exception) {
                // Hard links aren't supported by this filesystem.
                return moveWithoutReplacement(safePartFile, destination);

            } catch (IOException linkException) {
                // Try a normal no-replacement move if hard-link creation fails.
                try {
                    return moveWithoutReplacement(safePartFile, destination);
                } catch (FileAlreadyExistsException ignored) {
                    // Destination was claimed concurrently. Try another name.
                } catch (IOException moveException) {
                    moveException.addSuppressed(linkException);
                    throw moveException;
                }
            }
        }
    }

    private Path moveWithoutReplacement(Path source, Path destination)
            throws IOException {
        return Files.move(source, destination);
    }

}
