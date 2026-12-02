package de.teladi.btmaus;

import android.Manifest;
import android.app.*;
import android.bluetooth.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.os.*;
import android.provider.Settings;
import android.view.View;
import android.widget.*;
import java.util.*;

public final class Options extends Activity {
    private Spinner target;
    private Switch enable;
    private Button pair, discover;
    private TextView status;
    private final ArrayList<BluetoothDevice> devices = new ArrayList<>();
    private boolean rendering;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        setTitle("Optionen · Bluetooth-Maustest");
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(20 * getResources().getDisplayMetrics().density);
        box.setPadding(pad,pad,pad,pad);
        ScrollView scroll = new ScrollView(this);
        scroll.setFitsSystemWindows(true);
        scroll.addView(box);
        setContentView(scroll);
        TextView help = new TextView(this);
        box.addView(help);
        if (Build.VERSION.SDK_INT < 28) {
            help.setText("Dieses Android kann die Bluetooth-Mausrolle erst ab Android 9 bereitstellen. Dieses Gerät kann als Empfänger getestet werden.");
            return;
        }
        help.setText("Kopple das Zielgerät in den Bluetooth-Einstellungen. Wähle es hier aus und schalte den Test ein. Nach zwei bis fünf Minuten bewegt sich der Zeiger kurz und kehrt zurück.");
        pair = new Button(this);
        pair.setText("Bluetooth-Einstellungen");
        pair.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS)));
        box.addView(pair);
        discover = new Button(this);
        discover.setText("Als Bluetooth-Maus koppeln");
        discover.setOnClickListener(v -> {
            if (!MouseService.active) startForegroundService(new Intent(this, MouseService.class));
            else if (MouseService.pairingReady) startActivity(new Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE)
                .putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 120));
        });
        box.addView(discover);
        target = new Spinner(this);
        target.setContentDescription("Gekoppeltes Zielgerät");
        box.addView(target);
        enable = new Switch(this);
        enable.setText("Zufällige Mausbewegung testen");
        box.addView(enable);
        status = new TextView(this);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        box.addView(status);
        enable.setOnCheckedChangeListener((button, checked) -> {
            if (rendering) return;
            Intent service = new Intent(this, MouseService.class);
            if (checked && target.getSelectedItemPosition() >= 0) {
                BluetoothDevice peer = devices.get(target.getSelectedItemPosition());
                getPreferences(0).edit().putString("address", peer.getAddress()).apply();
                enable.setEnabled(false);
                startForegroundService(service.putExtra("address", peer.getAddress()));
            } else if (!checked) startService(service.setAction(MouseService.STOP));
        });
        if (Build.VERSION.SDK_INT >= 31 && (!permitted() || checkSelfPermission(Manifest.permission.BLUETOOTH_ADVERTISE) != PackageManager.PERMISSION_GRANTED)) requestPermissions(
            Build.VERSION.SDK_INT >= 33 ? new String[]{Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.POST_NOTIFICATIONS}
                : new String[]{Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_ADVERTISE}, 1);
    }
    private boolean permitted() {
        return Build.VERSION.SDK_INT < 31 || checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;
    }
    private void populate() {
        if (target == null) return;
        devices.clear();
        BluetoothAdapter adapter = getSystemService(BluetoothManager.class).getAdapter();
        if (permitted() && adapter != null && adapter.isEnabled()) devices.addAll(adapter.getBondedDevices());
        ArrayList<String> labels = new ArrayList<>();
        int selected = 0;
        for (BluetoothDevice d : devices) {
            if (d.getAddress().equals(getPreferences(0).getString("address",""))) selected = labels.size();
            labels.add(d.getName() + " · " + d.getAddress());
        }
        target.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, labels));
        if (!labels.isEmpty()) target.setSelection(selected);
        render();
    }
    private void render() {
        rendering = true;
        boolean active = MouseService.active && !MouseService.preparing;
        discover.setEnabled(!active && permitted() && (Build.VERSION.SDK_INT < 31 ||
            checkSelfPermission(Manifest.permission.BLUETOOTH_ADVERTISE) == PackageManager.PERMISSION_GRANTED));
        discover.setText(MouseService.pairingReady ? "Für Zielgeräte sichtbar machen" : "Als Bluetooth-Maus koppeln");
        enable.setChecked(active);
        enable.setEnabled(active || (!devices.isEmpty() && (!MouseService.preparing || MouseService.pairingReady)));
        target.setEnabled(!active);
        pair.setEnabled(!active);
        status.setText(!permitted() ? "Bitte in den App-Berechtigungen Geräte in der Nähe erlauben."
            : !MouseService.preparing && devices.isEmpty() ? "Bluetooth einschalten und ein Zielgerät koppeln." : MouseService.status);
        rendering = false;
    }
    @Override protected void onResume() {
        super.onResume();
        if (target != null) { MouseService.refresh = this::render; populate(); }
    }
    @Override protected void onPause() {
        if (target != null) MouseService.refresh = null;
        super.onPause();
    }
    @Override public void onRequestPermissionsResult(int code, String[] names, int[] results) {
        super.onRequestPermissionsResult(code,names,results);
        populate();
    }
}
