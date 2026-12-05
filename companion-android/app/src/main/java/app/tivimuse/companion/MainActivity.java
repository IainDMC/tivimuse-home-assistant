package app.tivimuse.companion;

import android.app.Activity;
import android.content.*;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.*;
import java.net.*;
import java.util.Collections;

public final class MainActivity extends Activity {
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(64, 32, 64, 32);
        TextView title = new TextView(this);
        title.setText("TiviMuse Companion"); title.setTextSize(28); layout.addView(title);
        TextView detail = new TextView(this);
        detail.setText("Sends Android media-session changes (including Nuvio, SmartTube and iview) to Home Assistant.\nNo guide download, Cast dependency or repeated media polling.\n\nEnable notification access below. Android grants media-session access through this permission; this app does not read notification contents.");
        detail.setTextSize(18); layout.addView(detail);
        Button permission = new Button(this);
        permission.setText("Open notification access settings");
        permission.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));
        layout.addView(permission);
        TextView address = new TextView(this);
        address.setText("\nHome Assistant companion port: 42992\n" + addresses());
        address.setTextSize(18); layout.addView(address);
        TextView label = new TextView(this); label.setText("Pairing key — enter in TiviMuse integration options:"); layout.addView(label);
        EditText token = new EditText(this);
        token.setText(SessionService.key(this)); token.setSingleLine(true); token.setTextSize(16);
        token.setKeyListener(null); token.setSelectAllOnFocus(true); layout.addView(token);
        TextView status = new TextView(this);
        status.setText("\n" + (SessionService.connected ? "Media access connected" : "Waiting for notification access"));
        status.setTextSize(18); layout.addView(status);
        ScrollView scroll = new ScrollView(this); scroll.addView(layout); setContentView(scroll);
    }
    private String addresses() {
        try {
            StringBuilder result = new StringBuilder();
            for (NetworkInterface iface : Collections.list(NetworkInterface.getNetworkInterfaces()))
                for (InetAddress ip : Collections.list(iface.getInetAddresses()))
                    if (!ip.isLoopbackAddress() && ip instanceof Inet4Address)
                        result.append(ip.getHostAddress()).append("\n");
            return result.toString();
        } catch (Exception ignored) { return "Use the Shield's local IP address"; }
    }
}
