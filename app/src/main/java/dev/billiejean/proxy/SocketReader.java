package dev.billiejean.proxy;

import android.util.Log;

import java.net.InetAddress;
import java.nio.ByteBuffer;

public class SocketReader implements Runnable {
    private static final String TAG = "SocketReader";
    private final TcpSession session;
    private final TunWriter tunWriter;

    public SocketReader(TcpSession session, TunWriter tunWriter) {
        this.session = session;
        this.tunWriter = tunWriter;
    }

    @Override
    public void run() {
        byte[] buffer = new byte[65535];
        try {
            while (!session.closed) {
                int read = session.socketIn.read(buffer);
                if (read < 0) break;

                Log.d(TAG, "Received " + read + " bytes from server for " + session.key);
                sendToTun(buffer, 0, read);
            }
        } catch (Exception e) {
            Log.e(TAG, "Error in socket reader", e);
        } finally {
            ConnectionManager.remove(session.key);
        }
    }

    private void sendToTun(byte[] data, int offset, int len) throws Exception {
        int ipTotalLen = 20 + 20 + len;
        ByteBuffer packet = ByteBuffer.allocate(ipTotalLen);

        // IP header
        packet.put((byte) 0x45);
        packet.put((byte) 0x00);
        packet.putShort((short) ipTotalLen);
        packet.putShort((short) 0x0000);
        packet.putShort((short) 0x4000);
        packet.put((byte) 64);
        packet.put((byte) 6);
        packet.putShort((short) 0);                                     // IP checksum placeholder [10-11]
        packet.put(InetAddress.getByName(session.dstIp).getAddress()); // source IP               [12-15]
        packet.put(InetAddress.getByName(session.srcIp).getAddress()); // dest IP                 [16-19]

        // TCP header
        packet.putShort((short) session.dstPort); // source port [20-21]
        packet.putShort((short) session.srcPort); // dest port   [22-23]
        packet.putInt(session.serverSeq);          // seq         [24-27]
        // FIX #5: clientSeq already holds the next expected byte from the client,
        // so the ACK value is clientSeq directly — not clientSeq + 1
        packet.putInt(session.clientSeq);          // ack         [28-31]
        packet.putShort((short) ((5 << 12) | 0x10)); // ACK flag  [32-33]
        packet.putShort((short) 8192);             // window      [34-35]
        packet.putShort((short) 0);                // TCP checksum placeholder [36-37]
        packet.putShort((short) 0);                // urgent ptr  [38-39]

        packet.put(data, offset, len);

        byte[] ipPacket = packet.array();

        int ipChecksum = calculateChecksum(ipPacket, 0, 20);
        ipPacket[10] = (byte) (ipChecksum >> 8);
        ipPacket[11] = (byte) ipChecksum;

        // FIX #1: was writing to ipPacket[16/17] which overwrites destination IP bytes.
        // TCP checksum field is at TCP offset 16-17 = IP packet offset 36-37.
        int tcpChecksum = calculateTcpChecksum(ipPacket, 20, len + 20,
                session.dstIp, session.srcIp);
        ipPacket[36] = (byte) (tcpChecksum >> 8);
        ipPacket[37] = (byte) tcpChecksum;

        tunWriter.write(ipPacket);

        // FIX #6: advance serverSeq after each data segment so subsequent segments
        // use the correct sequence number
        session.serverSeq += len;
    }

    private int calculateChecksum(byte[] buf, int offset, int len) {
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

    private int calculateTcpChecksum(byte[] tcpSegment, int tcpOffset, int tcpLen,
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
