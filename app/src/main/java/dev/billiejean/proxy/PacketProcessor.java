package dev.billiejean.proxy;

import android.net.VpnService;
import android.util.Log;

import java.net.InetAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.util.Collections;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class PacketProcessor {
    private static final String TAG = "PacketProcessor";
    private static VpnService vpnService;
    private static TunWriter tunWriter;
    private static final Random random = new Random();

    // Thread pool for handling SYN packets – limits concurrent connection attempts
    private static final ExecutorService executor = Executors.newFixedThreadPool(10);

    // Tracks keys for which a connect thread is already running;
    // prevents duplicate threads on SYN retransmits
    private static final Set<String> pendingKeys =
            Collections.newSetFromMap(new ConcurrentHashMap<>());

    public static void init(VpnService service, TunWriter writer) {
        vpnService = service;
        tunWriter  = writer;
        // Clear any stale keys from previous service lifecycles
        pendingKeys.clear();
        Log.d(TAG, "PacketProcessor initialised, pending keys cleared");
    }

    public static void process(byte[] packet, int length) {
        if (length < 40) return;

        int protocol = packet[9] & 0xFF;
        if (protocol != 6) return; // only TCP

        try {
            byte[] srcIpBytes = {packet[12], packet[13], packet[14], packet[15]};
            byte[] dstIpBytes = {packet[16], packet[17], packet[18], packet[19]};
            String srcIp = InetAddress.getByAddress(srcIpBytes).getHostAddress();
            String dstIp = InetAddress.getByAddress(dstIpBytes).getHostAddress();

            int ipHeaderLen  = (packet[0] & 0x0F) * 4;
            int tcpHeaderLen = ((packet[ipHeaderLen + 12] >> 4) & 0x0F) * 4;

            int srcPort = ((packet[ipHeaderLen]     & 0xFF) << 8) | (packet[ipHeaderLen + 1] & 0xFF);
            int dstPort = ((packet[ipHeaderLen + 2] & 0xFF) << 8) | (packet[ipHeaderLen + 3] & 0xFF);

            int seq = ((packet[ipHeaderLen + 4] & 0xFF) << 24) |
                    ((packet[ipHeaderLen + 5] & 0xFF) << 16) |
                    ((packet[ipHeaderLen + 6] & 0xFF) <<  8) |
                    (packet[ipHeaderLen + 7] & 0xFF);
            int ack = ((packet[ipHeaderLen + 8]  & 0xFF) << 24) |
                    ((packet[ipHeaderLen + 9]  & 0xFF) << 16) |
                    ((packet[ipHeaderLen + 10] & 0xFF) <<  8) |
                    (packet[ipHeaderLen + 11] & 0xFF);

            int flags       = packet[ipHeaderLen + 13] & 0xFF;
            boolean syn     = (flags & 0x02) != 0;
            boolean fin     = (flags & 0x01) != 0;
            boolean rst     = (flags & 0x04) != 0;
            boolean ackFlag = (flags & 0x10) != 0;

            String key = ConnectionManager.makeKey(srcIp, srcPort, dstIp, dstPort);

            if (syn) {
                // Drop retransmit if connect is already in progress or session exists
                if (pendingKeys.contains(key) || ConnectionManager.get(key) != null) {
                    Log.d(TAG, "SYN retransmit ignored for " + key);
                    return;
                }

                Log.d(TAG, "NEW TCP " + key);
                pendingKeys.add(key);

                final String fKey     = key;
                final String fSrcIp   = srcIp;
                final int    fSrcPort = srcPort;
                final String fDstIp   = dstIp;
                final int    fDstPort = dstPort;
                final int    fSeq     = seq;
                final int    fAck     = ack;

                // Use thread pool instead of creating a new thread
                executor.submit(() -> {
                    try {
                        Socket socket = ProxyConnection.connect(fDstIp, fDstPort, vpnService);
                        if (socket != null) {
                            try {
                                TcpSession session = new TcpSession(
                                        fKey, fSrcIp, fSrcPort, fDstIp, fDstPort, socket);
                                session.clientSeq = fSeq + 1;
                                session.clientAck = fAck;
                                session.serverSeq = random.nextInt(1000000);
                                session.serverAck = fSeq + 1;
                                ConnectionManager.add(session);
                                sendSynAck(session);
                                session.serverSeq += 1;
                                new Thread(new SocketReader(session, tunWriter)).start();
                            } catch (Exception e) {
                                Log.e(TAG, "Failed to create session for " + fDstIp + ":" + fDstPort, e);
                                try { socket.close(); } catch (Exception ignored) {}
                            }
                        } else {
                            Log.e(TAG, "Failed to connect to " + fDstIp + ":" + fDstPort);
                        }
                    } finally {
                        // Always remove so a future genuine reconnect is allowed
                        pendingKeys.remove(fKey);
                    }
                });
                return;
            }

            if (fin || rst) {
                Log.d(TAG, "CLOSE TCP " + key);
                pendingKeys.remove(key);
                ConnectionManager.remove(key);
                return;
            }

            // Data transfer
            TcpSession session = ConnectionManager.get(key);
            if (session == null || session.closed) return;

            int dataOffset = ipHeaderLen + tcpHeaderLen;
            int dataLen    = length - dataOffset;
            if (dataLen > 0) {
                Log.d(TAG, "Data from client: " + dataLen + " bytes");
                session.socketOut.write(packet, dataOffset, dataLen);
                session.socketOut.flush();

                session.clientSeq = seq + dataLen;
                if (ackFlag) {
                    session.clientAck = ack;
                }
            }

        } catch (Exception e) {
            Log.e(TAG, "Error processing packet", e);
        }
    }

    private static void sendSynAck(TcpSession session) {
        try {
            int tcpLen     = 20;
            int ipTotalLen = 20 + tcpLen;
            ByteBuffer packet = ByteBuffer.allocate(ipTotalLen);

            packet.put((byte) 0x45);
            packet.put((byte) 0x00);
            packet.putShort((short) ipTotalLen);
            packet.putShort((short) 0x1234);
            packet.putShort((short) 0x4000);
            packet.put((byte) 64);
            packet.put((byte) 6);
            packet.putShort((short) 0);                                     // IP checksum [10-11]
            packet.put(InetAddress.getByName(session.dstIp).getAddress()); // src IP      [12-15]
            packet.put(InetAddress.getByName(session.srcIp).getAddress()); // dst IP      [16-19]

            packet.putShort((short) session.dstPort);
            packet.putShort((short) session.srcPort);
            packet.putInt(session.serverSeq);
            packet.putInt(session.serverAck);
            packet.putShort((short) ((5 << 12) | 0x12)); // SYN+ACK
            packet.putShort((short) 8192);
            packet.putShort((short) 0);                                     // TCP checksum [36-37]
            packet.putShort((short) 0);

            byte[] ipPacket = packet.array();

            int ipChecksum = calculateChecksum(ipPacket, 0, 20);
            ipPacket[10] = (byte) (ipChecksum >> 8);
            ipPacket[11] = (byte) ipChecksum;

            int tcpChecksum = calculateTcpChecksum(ipPacket, 20, tcpLen,
                    session.dstIp, session.srcIp);
            ipPacket[36] = (byte) (tcpChecksum >> 8);
            ipPacket[37] = (byte) tcpChecksum;

            tunWriter.write(ipPacket);
            Log.d(TAG, "SYN-ACK sent for " + session.key);
        } catch (Exception e) {
            Log.e(TAG, "Failed to send SYN-ACK", e);
        }
    }

    private static int calculateChecksum(byte[] buf, int offset, int len) {
        int sum = 0;
        for (int i = offset; i < offset + len; i += 2) {
            int val = ((buf[i] & 0xFF) << 8) | ((i + 1 < offset + len) ? (buf[i + 1] & 0xFF) : 0);
            sum += val;
        }
        while ((sum >> 16) != 0) {
            sum = (sum & 0xFFFF) + (sum >> 16);
        }
        return ~sum & 0xFFFF;
    }

    private static int calculateTcpChecksum(byte[] tcpSegment, int tcpOffset, int tcpLen,
                                            String srcIp, String dstIp) throws Exception {
        ByteBuffer pseudo = ByteBuffer.allocate(12 + tcpLen);
        pseudo.put(InetAddress.getByName(srcIp).getAddress());
        pseudo.put(InetAddress.getByName(dstIp).getAddress());
        pseudo.put((byte) 0);
        pseudo.put((byte) 6);
        pseudo.putShort((short) tcpLen);
        pseudo.put(tcpSegment, tcpOffset, tcpLen);
        return calculateChecksum(pseudo.array(), 0, pseudo.capacity());
    }
}