package dev.billiejean.proxy;

import java.util.concurrent.ConcurrentHashMap;

public class ConnectionManager {
    private static final ConcurrentHashMap<String, TcpSession> sessions = new ConcurrentHashMap<>();

    public static String makeKey(String srcIp, int srcPort, String dstIp, int dstPort) {
        return srcIp + ":" + srcPort + "-" + dstIp + ":" + dstPort;
    }

    public static void add(TcpSession session) {
        sessions.put(session.key, session);
    }

    public static TcpSession get(String key) {
        return sessions.get(key);
    }

    public static void remove(String key) {
        TcpSession session = sessions.remove(key);
        if (session != null) {
            session.closed = true;
            try { session.socket.close(); } catch (Exception ignored) {}
        }
    }

    public static void closeAllSessions() {
        for (String key : sessions.keySet()) {
            remove(key);
        }
    }
}