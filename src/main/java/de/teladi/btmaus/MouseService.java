package de.teladi.btmaus;

import android.app.*;
import android.bluetooth.*;
import android.content.*;
import android.os.*;
import java.util.Random;

public final class MouseService extends Service {
    static final String STOP = "stop", CHANNEL = "maustest";
    static boolean active, pairingReady, preparing;
    static String status = "Test ausgeschaltet.";
    static Runnable refresh;
    private final Handler timer = new Handler(Looper.getMainLooper());
    private final Motion motion = new Motion(new Random());
    private BluetoothAdapter adapter;
    private BluetoothHidDevice hid;
    private BluetoothDevice peer;
    private PowerManager.WakeLock wake;
    private boolean registered, linked, ending, boot;
    private int cycles;
    private final Runnable timeout = () -> finishTest("Bluetooth-Verbindung oder Registrierung hat nicht geantwortet.");
    private final Runnable begin = this::beginCycle;

    private void display(String text) {
        status = text;
        if (refresh != null) refresh.run();
        if (active) getSystemService(NotificationManager.class).notify(1, notification());
    }

    private Notification notification() {
        int flags = PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT;
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, Options.class), flags);
        Intent stop = new Intent(this, MouseService.class).setAction(STOP);
        return new Notification.Builder(this, CHANNEL).setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentTitle("Bluetooth-Maustest").setContentText(status).setContentIntent(open)
            .setOnlyAlertOnce(true).setOngoing(true)
            .addAction(new Notification.Action.Builder(null, "Stoppen", PendingIntent.getService(this, 1, stop, flags)).build()).build();
    }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        if (intent == null || STOP.equals(intent.getAction())) {
            finishTest("Test ausgeschaltet.");
            return START_NOT_STICKY;
        }
        if (active) {
            if (pairingReady && intent.hasExtra("address")) {
                preparing = false;
                pairingReady = false;
                connectSelected(intent.getStringExtra("address"));
            }
            return START_NOT_STICKY;
        }
        getSystemService(NotificationManager.class).createNotificationChannel(
            new NotificationChannel(CHANNEL, "Laufender Test", NotificationManager.IMPORTANCE_LOW));
        startForeground(1, notification());
        active = true;
        try {
            adapter = getSystemService(BluetoothManager.class).getAdapter();
            if (adapter == null || !adapter.isEnabled()) {
                finishTest("Bluetooth einschalten und erneut starten.");
                return START_NOT_STICKY;
            }
            preparing = !intent.hasExtra("address");
            if (!preparing) peer = adapter.getRemoteDevice(intent.getStringExtra("address"));
            display("Registriere Bluetooth-Maus …");
            timer.postDelayed(timeout, 45_000);
            if (!adapter.getProfileProxy(this, listener, BluetoothProfile.HID_DEVICE))
                finishTest("HID-Geräteprofil auf diesem Sender nicht verfügbar.");
        } catch (SecurityException | IllegalArgumentException e) {
            finishTest("Bluetooth-Berechtigung oder Zielgerät fehlt.");
        }
        return START_NOT_STICKY;
    }

    private void connectSelected(String address) {
        peer = adapter.getRemoteDevice(address);
        if (peer.getBondState() != BluetoothDevice.BOND_BONDED) {
            finishTest("Bitte das Zielgerät zuerst koppeln.");
            return;
        }
        display("Verbinde mit " + peer.getName() + " …");
        timer.removeCallbacks(timeout);
        timer.postDelayed(timeout, 45_000);
        if (hid.getConnectionState(peer) == BluetoothProfile.STATE_CONNECTED) connected();
        else hid.connect(peer);
    }

    private final BluetoothProfile.ServiceListener listener = new BluetoothProfile.ServiceListener() {
        public void onServiceConnected(int profile, BluetoothProfile proxy) {
            if (ending) { adapter.closeProfileProxy(profile, proxy); return; }
            hid = (BluetoothHidDevice) proxy;
            BluetoothHidDeviceAppSdpSettings sdp = new BluetoothHidDeviceAppSdpSettings(
                "Bluetooth-Maustest", "Relative Maus", "Teladi",
                BluetoothHidDevice.SUBCLASS1_MOUSE, MouseDescriptor.DESCRIPTOR);
            // Actual registration is reported asynchronously, even on stacks returning false here.
            hid.registerApp(sdp, null, null, getMainExecutor(), callback);
        }
        public void onServiceDisconnected(int profile) {
            hid = null;
            if (!ending) finishTest("Bluetooth-Dienst getrennt.");
        }
    };
    private final BluetoothHidDevice.Callback callback = new BluetoothHidDevice.Callback() {
        public void onAppStatusChanged(BluetoothDevice plugged, boolean available) {
            if (ending || hid == null) return;
            registered = available;
            if (!available) { finishTest("HID-Registrierung beendet."); return; }
            if (preparing) {
                pairingReady = true;
                timer.removeCallbacks(timeout);
                timer.postDelayed(timeout, 240_000);
                display("Maus bereit. Jetzt am Ziel koppeln und hier das Ziel auswählen.");
            } else connectSelected(peer.getAddress());
        }
        public void onConnectionStateChanged(BluetoothDevice device, int state) {
            if (ending || hid == null) return;
            if (preparing) return;
            if (!device.equals(peer)) {
                if (state == BluetoothProfile.STATE_CONNECTED) hid.disconnect(device);
                return;
            }
            if (state == BluetoothProfile.STATE_CONNECTED && registered) connected();
            else if (state == BluetoothProfile.STATE_DISCONNECTED) {
                if (linked) finishTest("Zielgerät getrennt. Test beendet.");
                else display("Warte auf HID-Verbindung. Am Ziel Bluetooth-Maus verbinden.");
            }
        }
        public void onSetProtocol(BluetoothDevice device, byte protocol) {
            if (device.equals(peer)) boot = protocol == BluetoothHidDevice.PROTOCOL_BOOT_MODE;
        }
    };

    private void connected() {
        if (linked) return;
        linked = true;
        timer.removeCallbacks(timeout);
        wake = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "btmaus:lauf");
        wake.acquire();
        schedule();
    }

    private void schedule() {
        int delay = motion.intervalMs();
        display(peer.getName() + " · " + cycles + " Zyklen · nächster in " + (delay/1000) + " s");
        timer.postDelayed(begin, delay);
    }

    private boolean send(int[] delta) {
        byte x = (byte)delta[0], y = (byte)delta[1];
        return hid.sendReport(peer, boot ? 0 : 1, boot ? new byte[]{0,x,y} : new byte[]{0,x,y,0});
    }

    private int[][] pending;
    private int outstanding;
    private void beginCycle() {
        pending = motion.path();
        if (!send(pending[0])) { finishTest("Erster Schritt fehlgeschlagen."); return; }
        outstanding = 1;
        if (!send(pending[1])) { finishTest("Zweiter Schritt fehlgeschlagen."); return; }
        outstanding = 2;
        timer.postDelayed(() -> {
            if (!returnSteps()) { finishTest("Rückweg unterbrochen."); return; }
            cycles++;
            android.util.Log.i("BluetoothMaustest", "Zyklus " + cycles + " gesendet");
            schedule();
        }, motion.pauseMs());
    }

    private boolean returnSteps() {
        while (outstanding > 0) {
            if (hid == null || !linked || !send(pending[4-outstanding])) return false;
            outstanding--;
        }
        return true;
    }

    private void finishTest(String message) {
        if (ending) return;
        ending = true;
        timer.removeCallbacksAndMessages(null);
        active = false;
        preparing = pairingReady = false;
        display(message);
        stopSelf();
    }
    @Override public void onDestroy() {
        ending = true;
        timer.removeCallbacksAndMessages(null);
        try {
            returnSteps();
            if (hid != null && registered) hid.unregisterApp();
            if (hid != null) adapter.closeProfileProxy(BluetoothProfile.HID_DEVICE, hid);
        } finally {
            if (wake != null && wake.isHeld()) wake.release();
            active = false;
            stopForeground(STOP_FOREGROUND_REMOVE);
            if (refresh != null) refresh.run();
            super.onDestroy();
        }
    }
    @Override public IBinder onBind(Intent intent) { return null; }
}
