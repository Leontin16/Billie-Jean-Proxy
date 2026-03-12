package dev.billiejean.proxy;

import android.content.Intent;
import android.net.VpnService;
import android.os.Bundle;
import android.widget.Button;

import androidx.appcompat.app.AppCompatActivity;

public class MainActivity extends AppCompatActivity {

    private static final int VPN_REQUEST_CODE = 1;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        Button start = findViewById(R.id.startBtn);
        Button stop = findViewById(R.id.stopBtn);

        start.setOnClickListener(v -> {

            Intent intent = VpnService.prepare(this);

            if (intent != null) {
                startActivityForResult(intent, VPN_REQUEST_CODE);
            } else {
                startVPN();
            }

        });

        stop.setOnClickListener(v -> {

            Intent intent = new Intent(this, MyVpnService.class);
            intent.setAction(MyVpnService.ACTION_STOP);
            startService(intent);

        });
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {

        if (requestCode == VPN_REQUEST_CODE && resultCode == RESULT_OK) {
            startVPN();
        }

        super.onActivityResult(requestCode, resultCode, data);
    }

    private void startVPN() {

        Intent intent = new Intent(this, MyVpnService.class);
        startService(intent);

    }
}