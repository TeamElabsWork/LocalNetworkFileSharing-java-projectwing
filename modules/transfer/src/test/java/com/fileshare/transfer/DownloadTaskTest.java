package com.fileshare.transfer;

import com.fileshare.contracts.model.FileMetadata;
import com.fileshare.contracts.model.TransferDirection;
import com.fileshare.contracts.model.TransferSession;
import com.fileshare.contracts.model.TransferStatus;
import com.fileshare.contracts.port.FileService;
import com.fileshare.contracts.port.PeerConnection;
import com.fileshare.contracts.protocol.MessageType;
import com.fileshare.contracts.protocol.ProtocolMessage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DownloadTaskTest {

  @TempDir
  Path dir;

  private static String sha256(byte[] data) throws Exception {
    return HexFormat.of().formatHex(
        MessageDigest.getInstance("SHA-256").digest(data));
  }

  private TransferSession createSession(byte[] data, String hash) {
    FileMetadata metadata = new FileMetadata(
        "download-test",
        "payload.bin",
        data.length,
        hash);

    return new TransferSession(
        metadata,
        null,
        TransferDirection.DOWNLOAD);
  }

  private static class TestConnection implements PeerConnection {

    private final InputStream input;
    private final ProtocolMessage completion;
    private final List<ProtocolMessage> sent = new ArrayList<>();
    private boolean closed;

    TestConnection(byte[] data, String transferId) {
      this.input = new ByteArrayInputStream(data);
      this.completion = ProtocolMessage.complete(transferId);
    }

    @Override
    public void send(ProtocolMessage message) {
      sent.add(message);
    }

    @Override
    public ProtocolMessage receive() {
      return completion;
    }

    @Override
    public InputStream rawInput() {
      return input;
    }

    @Override
    public OutputStream rawOutput() {
      throw new UnsupportedOperationException();
    }

    @Override
    public String remoteDescription() {
      return "test-peer";
    }

    @Override
    public void close() {
      closed = true;
    }
  }

  private static class TestFileService implements FileService {

    private Path lastPartFile;

    @Override
    public FileMetadata describe(Path file, String id) throws IOException {
      throw new UnsupportedOperationException();
    }

    @Override
    public Path partFileFor(Path targetDir, String fileName)
        throws IOException {

      lastPartFile = Files.createTempFile(
          targetDir,
          "download-",
          ".part");

      return lastPartFile;
    }

    @Override
    public Path finalizeDownload(
        Path partFile,
        Path targetDir,
        String fileName) throws IOException {

      return Files.move(
          partFile,
          targetDir.resolve(fileName));
    }

    @Override
    public void deletePartFile(Path partFile) {
      try {
        Files.deleteIfExists(partFile);
      } catch (IOException ignored) {
        // FileService contract requires cleanup not to throw.
      }
    }
  }

  private void runTask(
      TransferSession session,
      TestConnection connection,
      TestFileService files,
      InMemoryTransferStore store) {
    store.register(session);

    DownloadTask task = new DownloadTask(
        session,
        connection,
        files,
        dir,
        1024,
        store);

    task.run();
  }

  @Test
  void successfulDownloadVerifiesHashAndFinalizesFile() throws Exception {

    byte[] data = "Hello from DownloadTask".getBytes();

    TransferSession session = createSession(data, sha256(data));
    TestConnection connection = new TestConnection(data, session.transferId());
    TestFileService files = new TestFileService();

    runTask(session, connection, files, new InMemoryTransferStore());

    assertEquals(TransferStatus.COMPLETED, session.status());
    assertEquals(data.length, session.progress().transferredBytes());

    Path downloadedFile = dir.resolve("payload.bin");

    assertTrue(Files.exists(downloadedFile));
    assertArrayEquals(data, Files.readAllBytes(downloadedFile));

    assertEquals(1, connection.sent.size());
    assertEquals(MessageType.HASH_RESULT, connection.sent.get(0).type());
    assertEquals("true", connection.sent.get(0).fields().get("ok"));

    assertTrue(connection.closed);
    assertFalse(Files.exists(files.lastPartFile));
  }

  @Test
  void hashMismatchFailsAndDeletesPartFile() throws Exception {

    byte[] data = "Corrupted content".getBytes();

    TransferSession session = createSession(data, "0".repeat(64));
    TestConnection connection = new TestConnection(data, session.transferId());
    TestFileService files = new TestFileService();

    runTask(session, connection, files, new InMemoryTransferStore());

    assertEquals(TransferStatus.FAILED, session.status());

    assertFalse(Files.exists(dir.resolve("payload.bin")));
    assertFalse(Files.exists(files.lastPartFile));

    assertEquals(1, connection.sent.size());
    assertEquals(MessageType.HASH_RESULT, connection.sent.get(0).type());
    assertEquals("false", connection.sent.get(0).fields().get("ok"));

    assertTrue(connection.closed);
  }

  @Test
  void prematureEndOfStreamFailsAndDeletesPartFile() throws Exception {

    byte[] expectedData = "Expected longer content".getBytes();
    byte[] receivedData = "Short".getBytes();

    TransferSession session = createSession(
        expectedData,
        sha256(expectedData));

    TestConnection connection = new TestConnection(
        receivedData,
        session.transferId());

    TestFileService files = new TestFileService();

    runTask(session, connection, files, new InMemoryTransferStore());

    assertEquals(TransferStatus.FAILED, session.status());

    assertFalse(Files.exists(dir.resolve("payload.bin")));
    assertFalse(Files.exists(files.lastPartFile));

    assertTrue(connection.sent.isEmpty());
    assertTrue(connection.closed);
  }

  @Test
  void emptyFileDownloadsSuccessfully() throws Exception {

    byte[] data = new byte[0];

    TransferSession session = createSession(data, sha256(data));
    TestConnection connection = new TestConnection(data, session.transferId());
    TestFileService files = new TestFileService();

    runTask(session, connection, files, new InMemoryTransferStore());

    assertEquals(TransferStatus.COMPLETED, session.status());
    assertEquals(0, session.progress().transferredBytes());
    assertEquals(100.0, session.progress().percentage());

    Path downloadedFile = dir.resolve("payload.bin");

    assertTrue(Files.exists(downloadedFile));
    assertEquals(0, Files.size(downloadedFile));

    assertEquals("true", connection.sent.get(0).fields().get("ok"));
    assertTrue(connection.closed);
  }
}
