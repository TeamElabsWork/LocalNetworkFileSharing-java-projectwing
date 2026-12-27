package com.fileshare.transfer;

import com.fileshare.contracts.model.TransferSession;
import com.fileshare.contracts.model.TransferStatus;
import com.fileshare.contracts.port.FileService;
import com.fileshare.contracts.port.PeerConnection;
import com.fileshare.contracts.port.TransferStore;
import com.fileshare.contracts.protocol.MessageType;
import com.fileshare.contracts.protocol.ProtocolException;
import com.fileshare.contracts.protocol.ProtocolMessage;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;

/**
 * Sender side after TRANSFER_ACCEPT: reads the file in chunks, writes them to the connection, updates
 * TransferProgress, sends TRANSFER_COMPLETE and waits for HASH_RESULT.
 */
public class UploadTask implements Runnable {

    private final TransferSession session;
    private final PeerConnection connection;
    private final Path file;
    private final int bufferSize;
    private final TransferStore store;
    private final FileService fileService;

    public UploadTask(TransferSession session, PeerConnection connection, Path file, int bufferSize,
                      TransferStore store, FileService fileService) {
        this.session = Objects.requireNonNull(session, "session");
        this.connection = Objects.requireNonNull(connection, "connection");
        this.store = Objects.requireNonNull(store, "store");
        this.fileService = Objects.requireNonNull(fileService, "fileService");
        this.file = Objects.requireNonNull(file, "file");
        if (bufferSize <= 0) {
            throw new IllegalArgumentException("bufferSize must be positive");
        }
        this.bufferSize = bufferSize;
    }

    @Override
    public void run() {
        try (connection) {
            if (session.status() == TransferStatus.PENDING) {
                moveTo(TransferStatus.CONNECTING);
            }
            sendFile();
            moveTo(TransferStatus.VERIFYING);
            connection.send(ProtocolMessage.of(MessageType.TRANSFER_COMPLETE, session.transferId()));
            checkResult(connection.receive());
            moveTo(TransferStatus.COMPLETED);
        } catch (IOException | ProtocolException | RuntimeException e) {
            if (Thread.currentThread().isInterrupted() || session.status() == TransferStatus.CANCELLED) {
                store.transition(session, TransferStatus.CANCELLED);
            } else if (!session.status().isTerminal()) {
                session.setMessage("Upload failed: " + e.getMessage());
                store.transition(session, TransferStatus.FAILED);
            }
        }
    }

    private void sendFile() throws IOException {
        long size = session.file().sizeBytes();
        if (Files.size(file) != size) {
            throw new IOException("File changed since it was offered");
        }
        MessageDigest digest = sha256();
        try (FileService.ChunkReader reader = fileService.openChunkReader(file, bufferSize)) {
            OutputStream out = connection.rawOutput();
            byte[] buffer = new byte[bufferSize];
            long remaining = size;
            moveTo(TransferStatus.RUNNING);
            session.progress().start();
            while (remaining > 0) {
                checkCancelled();
                int read = reader.read(buffer);
                if (read < 0) {
                    throw new IOException("File shrank during transfer");
                }
                if (read > remaining) {
                    throw new IOException("File grew during transfer");
                }
                out.write(buffer, 0, read);
                digest.update(buffer, 0, read);
                session.progress().add(read);
                store.publish(session);
                remaining -= read;
            }
            if (reader.read(buffer) != -1) {
                throw new IOException("File grew during transfer");
            }
            out.flush();
        }
        if (!HexFormat.of().formatHex(digest.digest()).equals(session.file().sha256())) {
            throw new IOException("File content changed since it was offered");
        }
        checkCancelled();
    }

    private void checkResult(ProtocolMessage reply) throws IOException {
        if (reply.type() != MessageType.HASH_RESULT || !reply.transferId().equals(session.transferId())) {
            throw new IOException("Expected HASH_RESULT for this transfer");
        }
        if (!"true".equals(reply.fields().get("ok"))
                || !session.file().sha256().equals(reply.fields().get("calculatedSha256"))) {
            throw new IOException("Receiver could not verify or save the file");
        }
    }

    private void moveTo(TransferStatus next) throws IOException {
        if (!store.transition(session, next)) {
            throw new IOException("Cannot move transfer from " + session.status() + " to " + next);
        }
    }

    private void checkCancelled() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted() || session.status() == TransferStatus.CANCELLED) {
            throw new InterruptedIOException("Upload cancelled");
        }
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }
}
