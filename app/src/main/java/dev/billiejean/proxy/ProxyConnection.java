package dev.billiejean.proxy;

import android.net.VpnService;
import android.util.Log;

import java.net.InetSocketAddress;
import java.net.Socket;

public class ProxyConnection {
    private static final String TAG = "ProxyConnection";
    private static final int CONNECT_TIMEOUT = 10000; // 10 секунд

    public static Socket connect(String host, int port, VpnService vpnService) {
        Socket socket = new Socket();
        try {
            if (vpnService != null) {
                vpnService.protect(socket);
                Log.d(TAG, "Socket protected from VPN");
            }

            socket.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT);
            Log.d(TAG, "Connected to " + host + ":" + port +
                    " from " + socket.getLocalAddress() + ":" + socket.getLocalPort());
            return socket;
        } catch (Exception e) {
            Log.e(TAG, "Connection failed to " + host + ":" + port, e);
            try { socket.close(); } catch (Exception ignored) {}
            return null;
        }
    }
}