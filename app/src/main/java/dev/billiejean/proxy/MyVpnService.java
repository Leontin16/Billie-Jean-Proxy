package dev.billiejean.proxy;

import android.content.Intent;
import android.net.VpnService;
import android.os.ParcelFileDescriptor;
import android.util.Log;

import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;

public class MyVpnService extends VpnService implements Runnable {

    public static final String ACTION_STOP = "STOP";

    private Thread thread;
    private ParcelFileDescriptor vpnInterface;
    private volatile boolean running = false;
    private TunWriter tunWriter;

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            Log.d("BJP", "Stopping VPN service");
            stopVPN();
            return START_NOT_STICKY;
        }

        // FIX #1: START_STICKY makes Android restart the service with intent=null after a crash,
        // creating an infinite restart loop (what caused the 3x process churn in logs).
        // If Android restarts us with null intent, bail out cleanly.
        if (intent == null) {
            Log.w("BJP", "Service restarted by system after kill — ignoring");
            stopSelf();
            return START_NOT_STICKY;
        }

        Log.d("BJP", "VPN service started");

        if (thread == null || !thread.isAlive()) {
            running = true;
            thread = new Thread(this, "VPNThread");
            thread.start();
        }

        return START_NOT_STICKY; // FIX #1: was START_STICKY
    }

    private void stopVPN() {
        running = false;
        ConnectionManager.closeAllSessions();

        try {
            if (vpnInterface != null) {
                vpnInterface.close();
                vpnInterface = null;
            }
        } catch (Exception ignored) {}
        stopSelf();
    }

    @Override
    public void run() {
        FileInputStream input = null;
        FileOutputStream output = null;
        try {
            Builder builder = new Builder();
            builder.addAddress("10.0.0.2", 32);
            builder.addRoute("0.0.0.0", 0);
            vpnInterface = builder.setSession("BillieJeanProxy").establish();

            // FIX #2: establish() can return null if VPN permission was revoked or another
            // VPN is already active — without this check the next line throws NPE and the
            // crash loop starts
            if (vpnInterface == null) {
                Log.e("BJP", "establish() returned null — VPN permission lost or already in use");
                return;
            }

            Log.d("BJP", "VPN interface established");

            input  = new FileInputStream(vpnInterface.getFileDescriptor());
            output = new FileOutputStream(vpnInterface.getFileDescriptor());
            tunWriter = new TunWriter(output);

            // FIX #3: always call init() so PacketProcessor gets fresh references;
            // stale vpnService/tunWriter from a previous lifecycle cause NPE on restart
            PacketProcessor.init(this, tunWriter);

            ByteBuffer packet = ByteBuffer.allocate(32767);

            while (running) {
                int length = input.read(packet.array());
                if (length > 0) {
                    Log.d("BJP", "Packet received: " + length);
                    PacketProcessor.process(packet.array(), length);
                }
            }
        } catch (Exception e) {
            Log.e("BJP", "VPN error", e);
        } finally {
            try { if (input  != null) input.close();  } catch (Exception ignored) {}
            try { if (output != null) output.close(); } catch (Exception ignored) {}
        }
        Log.d("BJP", "VPN thread stopped");
    }

    @Override
    public void onDestroy() {
        stopVPN();
        super.onDestroy();
    }
}
