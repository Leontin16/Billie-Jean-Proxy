package dev.billiejean.proxy;

import java.io.FileOutputStream;
import java.io.IOException;

public class TunWriter {
    private final FileOutputStream out;

    public TunWriter(FileOutputStream out) {
        this.out = out;
    }

    // FIX: FileOutputStream is not thread-safe. Multiple SocketReader threads and
    // SYN-handler threads all call write() concurrently — without synchronization
    // their writes interleave, producing corrupt packets that the client TCP stack
    // drops, which causes the app to open new source ports endlessly and crash.
    public synchronized void write(byte[] packet) throws IOException {
        out.write(packet);
    }
}
