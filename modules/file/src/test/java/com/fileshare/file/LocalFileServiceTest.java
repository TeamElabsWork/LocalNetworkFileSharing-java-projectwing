package com.fileshare.file;

import com.fileshare.contracts.config.AppConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class LocalFileServiceTest {

  @TempDir
  Path dir;

  private LocalFileService createService() {
    AppConfig config = new AppConfig(
        "test-device",
        "Test Device",
        5000, // discoveryPort
        6000, // tcpPort
        1000L,
        5000L,
        8192,
        dir.resolve("downloads"),
        0L);

    return new LocalFileService(config);
  }

  @Test
  void partFileIsCreatedInsideTargetDirectory() throws Exception {
    LocalFileService service = createService();
    Path targetDir = dir.resolve("downloads");

    Path partFile = service.partFileFor(targetDir, "hello.txt");

    assertEquals(targetDir.toRealPath(), partFile.getParent());
    assertTrue(partFile.getFileName().toString().endsWith(".part"));
    assertFalse(Files.exists(partFile));
  }

  @Test
  void partFileNamesAreUnique() throws Exception {
    LocalFileService service = createService();
    Path targetDir = dir.resolve("downloads");

    Path first = service.partFileFor(targetDir, "hello.txt");
    Path second = service.partFileFor(targetDir, "hello.txt");

    assertNotEquals(first, second);
  }

  @Test
  void finalizeDownloadMovesPartFileToDestination() throws Exception {
    LocalFileService service = createService();
    Path targetDir = dir.resolve("downloads");

    Path partFile = service.partFileFor(targetDir, "hello.txt");
    Files.writeString(partFile, "hello world");

    Path result = service.finalizeDownload(
        partFile, targetDir, "hello.txt");

    assertEquals("hello.txt", result.getFileName().toString());
    assertEquals("hello world", Files.readString(result));
    assertFalse(Files.exists(partFile));
  }

  @Test
  void finalizeDownloadDoesNotOverwriteExistingFile() throws Exception {
    LocalFileService service = createService();
    Path targetDir = dir.resolve("downloads");

    Files.createDirectories(targetDir);

    Path existingFile = targetDir.resolve("hello.txt");
    Files.writeString(existingFile, "original content");

    Path partFile = service.partFileFor(targetDir, "hello.txt");
    Files.writeString(partFile, "new content");

    Path result = service.finalizeDownload(
        partFile, targetDir, "hello.txt");

    assertNotEquals(existingFile, result);
    assertEquals("original content", Files.readString(existingFile));
    assertEquals("new content", Files.readString(result));
  }

  @Test
  void describeRejectsUnreadableFile() throws Exception {
    LocalFileService service = createService();

    Path source = dir.resolve("unreadable.txt");
    Files.writeString(source, "secret content");

    try {
      source.toFile().setReadable(false, false);

      // Some Windows environments may still report the file as readable.
      // Skip this test if the OS does not allow us to make the file unreadable.
      assumeFalse(Files.isReadable(source),
          "Could not make the file unreadable in this environment.");

      assertThrows(
          IOException.class,
          () -> service.describe(source, "transfer-123"));

    } finally {
      source.toFile().setReadable(true, false);
    }
  }

  @Test
  void deletePartFileDeletesExistingFile() throws Exception {
    LocalFileService service = createService();
    Path targetDir = dir.resolve("downloads");
    Path partFile = service.partFileFor(targetDir, "test.txt");

    Files.writeString(partFile, "temporary data");

    service.deletePartFile(partFile);

    assertFalse(Files.exists(partFile));
  }

  @Test
  void finalizeDownloadCreatesMissingDestinationDirectory() throws Exception {
    LocalFileService service = createService();
    Path targetDir = dir.resolve("new-downloads");

    Path partFile = service.partFileFor(targetDir, "hello.txt");
    Files.writeString(partFile, "hello world");

    Path result = service.finalizeDownload(
        partFile, targetDir, "hello.txt");

    assertTrue(Files.isDirectory(targetDir));
    assertTrue(Files.exists(result));
    assertEquals("hello world", Files.readString(result));
  }

  @Test
  void deletePartFileHandlesMissingFile() {
    LocalFileService service = createService();
    Path missingFile = dir.resolve("missing.part");

    assertDoesNotThrow(() -> service.deletePartFile(missingFile));
  }

  @Test
  void deletePartFileHandlesNullPath() {
    LocalFileService service = createService();

    assertDoesNotThrow(() -> service.deletePartFile(null));
  }

  @Test
  void finalizeDownloadRejectsPartFileOutsideTargetDirectory() throws Exception {
    LocalFileService service = createService();
    Path targetDir = dir.resolve("downloads");

    Files.createDirectories(targetDir);

    Path outsidePartFile = dir.resolve("outside.part");
    Files.writeString(outsidePartFile, "some content");

    assertThrows(
        IOException.class,
        () -> service.finalizeDownload(
            outsidePartFile, targetDir, "hello.txt"));

    assertTrue(Files.exists(outsidePartFile));
  }

  @Test
  void finalizeDownloadCreatesNumberedNamesForMultipleDuplicates() throws Exception {
    LocalFileService service = createService();
    Path targetDir = dir.resolve("downloads");

    Files.createDirectories(targetDir);

    Files.writeString(targetDir.resolve("hello.txt"), "original");

    Path firstPart = service.partFileFor(targetDir, "hello.txt");
    Files.writeString(firstPart, "first download");

    Path firstResult = service.finalizeDownload(
        firstPart, targetDir, "hello.txt");

    Path secondPart = service.partFileFor(targetDir, "hello.txt");
    Files.writeString(secondPart, "second download");

    Path secondResult = service.finalizeDownload(
        secondPart, targetDir, "hello.txt");

    assertEquals("hello (1).txt", firstResult.getFileName().toString());
    assertEquals("hello (2).txt", secondResult.getFileName().toString());

    assertEquals("original", Files.readString(targetDir.resolve("hello.txt")));
    assertEquals("first download", Files.readString(firstResult));
    assertEquals("second download", Files.readString(secondResult));
  }

  @Test
  void describeReturnsCorrectMetadataAndSha256() throws Exception {
    LocalFileService service = createService();

    Path source = dir.resolve("hello.txt");
    Files.writeString(source, "hello");

    var metadata = service.describe(source, "transfer-123");

    assertEquals("transfer-123", metadata.transferId());
    assertEquals("hello.txt", metadata.fileName());
    assertEquals(5, metadata.sizeBytes());
    assertEquals(
        "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824",
        metadata.sha256());
  }

  @Test
  void describeRejectsMissingFile() {
    LocalFileService service = createService();

    assertThrows(
        IOException.class,
        () -> service.describe(dir.resolve("missing.txt"), "transfer-123"));
  }

  @Test
  void finalizeDownloadRejectsPathTraversalFilename() throws Exception {
    LocalFileService service = createService();
    Path targetDir = dir.resolve("downloads");

    Path partFile = service.partFileFor(targetDir, "hello.txt");
    Files.writeString(partFile, "some content");

    assertThrows(
        IllegalArgumentException.class,
        () -> service.finalizeDownload(
            partFile, targetDir, "../outside.txt"));

    assertTrue(Files.exists(partFile));
    assertFalse(Files.exists(dir.resolve("outside.txt")));
  }

  @Test
  void finalizeDownloadRejectsSymbolicLinkPartFile() throws Exception {
    LocalFileService service = createService();
    Path targetDir = dir.resolve("downloads");

    Files.createDirectories(targetDir);

    Path originalFile = dir.resolve("original.txt");
    Files.writeString(originalFile, "original content");

    Path link = targetDir.resolve("linked.part");

    try {
      Files.createSymbolicLink(link, originalFile);
    } catch (UnsupportedOperationException | IOException | SecurityException exception) {
      assumeTrue(false,
          "Symbolic links unavailable: " + exception.getMessage());
      return;
    }

    assertThrows(
        IOException.class,
        () -> service.finalizeDownload(link, targetDir, "hello.txt"));

    assertEquals("original content", Files.readString(originalFile));
  }

  @Test
  void deletePartFileDoesNotDeleteFileOutsideDownloadDirectory() throws Exception {
    LocalFileService service = createService();

    Path outsideFile = dir.resolve("outside.part");
    Files.writeString(outsideFile, "important data");

    service.deletePartFile(outsideFile);

    assertTrue(Files.exists(outsideFile));
    assertEquals("important data", Files.readString(outsideFile));
  }

  @Test
  void deletePartFileDoesNotDeleteNonPartFile() throws Exception {
    LocalFileService service = createService();
    Path targetDir = dir.resolve("downloads");
    Files.createDirectories(targetDir);

    Path ordinaryFile = targetDir.resolve("important.txt");
    Files.writeString(ordinaryFile, "important data");

    service.deletePartFile(ordinaryFile);

    assertTrue(Files.exists(ordinaryFile));
  }
  @Test
void finalizeDownloadDoesNotOverwriteExistingNumberedDuplicate() throws Exception {
    LocalFileService service = createService();
    Path targetDir = dir.resolve("downloads");
    Files.createDirectories(targetDir);

    Files.writeString(targetDir.resolve("hello.txt"), "original");
    Files.writeString(targetDir.resolve("hello (1).txt"), "first duplicate");

    Path partFile = service.partFileFor(targetDir, "hello.txt");
    Files.writeString(partFile, "new content");

    Path result = service.finalizeDownload(partFile, targetDir, "hello.txt");

    assertEquals("hello (2).txt", result.getFileName().toString());
    assertEquals("original", Files.readString(targetDir.resolve("hello.txt")));
    assertEquals("first duplicate", Files.readString(targetDir.resolve("hello (1).txt")));
    assertEquals("new content", Files.readString(result));
}

  @Test
  void describeRejectsOversizedFile() throws Exception {
    AppConfig config = new AppConfig(
        "test-device",
        "Test Device",
        5000,
        6000,
        1000L,
        5000L,
        8192,
        dir.resolve("downloads"),
        4L);

    LocalFileService service = new LocalFileService(config);

    Path source = dir.resolve("large.txt");
    Files.writeString(source, "hello");

    assertThrows(
        IOException.class,
        () -> service.describe(source, "transfer-123"));
  }

  @Test
  void finalizeDownloadKeepsDuplicateFilenameWithin255Bytes() throws Exception {
    LocalFileService service = createService();
    Path targetDir = dir.resolve("downloads");

    Files.createDirectories(targetDir);

    String longName = "a".repeat(251) + ".txt";

    Path existingFile = targetDir.resolve(longName);
    Files.writeString(existingFile, "original");

    Path partFile = service.partFileFor(targetDir, longName);
    Files.writeString(partFile, "new content");

    Path result = service.finalizeDownload(
        partFile, targetDir, longName);

    int filenameBytes = result.getFileName().toString()
        .getBytes(java.nio.charset.StandardCharsets.UTF_8).length;

    assertTrue(filenameBytes <= 255);
    assertEquals("original", Files.readString(existingFile));
    assertEquals("new content", Files.readString(result));
  }

  @Test
  void partFileRejectsInvalidFileName() {
    LocalFileService service = createService();

    assertThrows(
        IllegalArgumentException.class,
        () -> service.partFileFor(dir.resolve("downloads"), ".."));
  }
}
