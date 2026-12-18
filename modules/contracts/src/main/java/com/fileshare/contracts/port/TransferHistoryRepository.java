package com.fileshare.contracts.port;

import com.fileshare.contracts.model.TransferHistoryEntry;

import java.io.IOException;
import java.util.List;

/** Storage for local transfer history. Callers must keep these operations off UI threads. */
public interface TransferHistoryRepository {
    List<TransferHistoryEntry> list() throws IOException;
    void record(TransferHistoryEntry entry) throws IOException;
    void clear() throws IOException;
}
