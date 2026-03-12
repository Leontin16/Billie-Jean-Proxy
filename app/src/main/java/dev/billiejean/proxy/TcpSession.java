package dev.billiejean.proxy;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;

public class TcpSession {
    public final String key;
    public final String srcIp;
    public final int srcPort;
    public final String dstIp;
    public final int dstPort;
    public final Socket socket;
    public final InputStream socketIn;
    public final OutputStream socketOut;
    public volatile boolean closed = false;

    public volatile int clientSeq;  // FIX: written by PacketProcessor thread,
    public volatile int clientAck;  //      read by SocketReader thread — must be volatile
    public volatile int serverSeq;  // FIX: written by SYN-handler thread,
    public volatile int serverAck;  //      read by SocketReader thread — must be volatile

    public TcpSession(String key, String srcIp, int srcPort, String dstIp, int dstPort,
                      Socket socket) throws Exception {
        this.key = key;
        this.srcIp = srcIp;
        this.srcPort = srcPort;
        this.dstIp = dstIp;
        this.dstPort = dstPort;
        this.socket = socket;
        this.socketIn  = socket.getInputStream();
        this.socketOut = socket.getOutputStream();
    }
}
