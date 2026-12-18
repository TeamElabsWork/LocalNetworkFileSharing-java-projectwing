package com.fileshare.transfer;

import com.fileshare.contracts.model.TransferDirection;
import com.fileshare.contracts.model.TransferHistoryEntry;
import com.fileshare.contracts.model.TransferStatus;
import com.fileshare.contracts.port.TransferHistoryRepository;

import java.io.IOException;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Bounded CSV history, written by replacement so a failed write leaves the previous file intact. */
public final class FileTransferHistoryRepository implements TransferHistoryRepository {
    private static final System.Logger LOG = System.getLogger(FileTransferHistoryRepository.class.getName());
    private static final int MAX_ENTRIES = 1000;
    private static final long MAX_FILE_BYTES = 32L * 1024 * 1024;
    private static final List<String> HEADER = List.of("transferId", "fileName", "peerName", "sizeBytes",
            "direction", "status", "completedAt");

    private final Path path;
    private List<TransferHistoryEntry> entries;
    private boolean writesBlocked;

    public FileTransferHistoryRepository(Path path) {
        this.path = Objects.requireNonNull(path, "path").toAbsolutePath();
    }

    @Override
    public synchronized List<TransferHistoryEntry> list() throws IOException {
        load();
        return List.copyOf(entries);
    }

    @Override
    public synchronized void record(TransferHistoryEntry entry) throws IOException {
        Objects.requireNonNull(entry, "entry");
        load();
        List<TransferHistoryEntry> next = new ArrayList<>(entries);
        next.removeIf(existing -> existing.transferId().equals(entry.transferId()));
        next.add(0, entry);
        if (next.size() > MAX_ENTRIES) next.subList(MAX_ENTRIES, next.size()).clear();
        save(next);
        entries = next;
    }

    @Override
    public synchronized void clear() throws IOException {
        load();
        save(List.of());
        entries = new ArrayList<>();
    }

    private void load() throws IOException {
        if (entries != null) return;
        if (!Files.exists(path)) {
            entries = new ArrayList<>();
            return;
        }
        try {
            if (Files.size(path) > MAX_FILE_BYTES) throw new IllegalArgumentException("History file is too large");
            List<List<String>> rows = parseCsv(Files.readString(path, StandardCharsets.UTF_8));
            if (rows.isEmpty() || !rows.getFirst().equals(HEADER)) {
                throw new IllegalArgumentException("Invalid history header");
            }
            List<TransferHistoryEntry> loaded = new ArrayList<>();
            for (int i = 1; i < rows.size(); i++) {
                List<String> row = rows.get(i);
                if (row.size() != HEADER.size()) throw new IllegalArgumentException("Invalid history row");
                loaded.add(new TransferHistoryEntry(row.get(0), row.get(1), row.get(2), Long.parseLong(row.get(3)),
                        TransferDirection.valueOf(row.get(4)), TransferStatus.valueOf(row.get(5)), Instant.parse(row.get(6))));
                if (loaded.size() > MAX_ENTRIES) throw new IllegalArgumentException("Too many history entries");
            }
            entries = loaded;
        } catch (IllegalArgumentException | java.time.DateTimeException | CharacterCodingException corrupt) {
            // Keep the damaged file for inspection. Never overwrite it if moving it fails.
            Path backup = path.resolveSibling(path.getFileName() + ".corrupt-" + UUID.randomUUID());
            try {
                Files.move(path, backup);
                LOG.log(System.Logger.Level.WARNING, "Moved corrupt transfer history to " + backup, corrupt);
            } catch (IOException moveFailure) {
                writesBlocked = true;
                LOG.log(System.Logger.Level.WARNING, "Could not preserve corrupt transfer history at " + path, moveFailure);
            }
            entries = new ArrayList<>();
        }
    }

    private void save(List<TransferHistoryEntry> next) throws IOException {
        if (writesBlocked) throw new IOException("Corrupt history could not be moved; history writes are disabled");
        StringBuilder csv = new StringBuilder();
        appendRow(csv, HEADER);
        for (TransferHistoryEntry entry : next) {
            appendRow(csv, List.of(entry.transferId(), entry.fileName(), entry.peerName(), Long.toString(entry.sizeBytes()),
                    entry.direction().name(), entry.status().name(), entry.completedAt().toString()));
        }
        byte[] bytes = csv.toString().getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_FILE_BYTES) throw new IOException("Transfer history exceeds the size limit");
        Files.createDirectories(path.getParent());
        Path temporary = Files.createTempFile(path.getParent(), ".transfer-history-", ".tmp");
        try {
            Files.write(temporary, bytes);
            try {
                Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static void appendRow(StringBuilder out, List<String> fields) {
        for (int i = 0; i < fields.size(); i++) {
            if (i > 0) out.append(',');
            out.append('"').append(fields.get(i).replace("\"", "\"\"")).append('"');
        }
        out.append('\n');
    }

    /** Reads the quoted CSV format written above, including embedded quotes and line breaks. */
    private static List<List<String>> parseCsv(String csv) {
        List<List<String>> rows = new ArrayList<>();
        int pos = 0;
        while (pos < csv.length()) {
            List<String> row = new ArrayList<>();
            while (true) {
                if (pos >= csv.length() || csv.charAt(pos++) != '"') throw new IllegalArgumentException("Invalid CSV field");
                StringBuilder field = new StringBuilder();
                boolean closed = false;
                while (pos < csv.length()) {
                    char ch = csv.charAt(pos++);
                    if (ch != '"') { field.append(ch); continue; }
                    if (pos < csv.length() && csv.charAt(pos) == '"') { field.append('"'); pos++; }
                    else { closed = true; break; }
                }
                if (!closed) throw new IllegalArgumentException("Unterminated CSV field");
                row.add(field.toString());
                if (pos == csv.length()) { rows.add(row); break; }
                char separator = csv.charAt(pos++);
                if (separator == ',') continue;
                if (separator == '\r' && pos < csv.length() && csv.charAt(pos) == '\n') pos++;
                else if (separator != '\n') throw new IllegalArgumentException("Invalid CSV separator");
                rows.add(row);
                break;
            }
        }
        return rows;
    }
}
