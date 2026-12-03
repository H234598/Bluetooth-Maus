package de.teladi.btmaus;

import android.app.*;
import android.bluetooth.*;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.text.format.DateFormat;
import android.util.Log;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import static de.teladi.btmaus.HidReports.*;

public final class MouseService extends Service {
    private static final String STOP = "stop";
    private static final String STOP_TEST = "stop-test";
    static final String CHANNEL = "maustest";
    private static final String BLUETOOTH_PERMISSION_REQUIRED = "Bluetooth-Berechtigung fehlt. Erlaube „Geräte in der Nähe“.";
    private static final int CONNECTION_CHECK_MS = 3_000;
    private static final int REJECTED_HID_CALLBACK_TIMEOUT_MS = 5_000;
    private static final int HID_FLUSH_MS = 400;
    private static final int[] CONNECT_RETRY_DELAYS_MS = {3_000, 6_000, 12_000};
    static MouseService session;
    static String status = "Getrennt";
    static Runnable refresh;

    Role role;
    boolean preparing, pairingReady, testing;
    private boolean linked;
    private final Handler timer = new Handler(Looper.getMainLooper());
    private final Motion motion = new Motion(new Random());
    private BluetoothAdapter adapter;
    private BluetoothHidDevice hid;
    private Executor hidCallbackExecutor;
    private BluetoothDevice peer;
    private PowerManager.WakeLock wake;
    private final Uri sessionActionId = newActionId();
    private Uri testActionId;
    private PendingIntent disconnectAction, stopTestAction;
    private boolean registered, registrationRequested, ending;
    // Both protocol modes can wait for an identified host. Null means no pending request.
    private Boolean pendingBoot;
    private Role nextRole;
    private int buttons, modifiers, key, cycles;
    private final Set<BluetoothDevice> bootHosts = new HashSet<>();
    private final Map<BluetoothDevice, Byte> keyboardLeds = new HashMap<>();
    private int connectAttempts;
    private boolean waitingForTarget;
    private String timeoutMessage;
    private final Runnable timeout = () -> stop(timeoutMessage);
    private final Runnable checkConnection = this::checkConnection;
    private final Runnable switchProfile = this::unregisterForRoleChange;
    private final Runnable begin = this::beginCycle;
    private final Runnable returnMotion = this::finishScheduledCycle;
    private final Runnable updateCycleStatus = () -> display(connectedStatus());
    private int[][] pending;
    private int outstanding;
    private long nextCycleUptime;
    private long returnAtNanos;
    private long hidFlushUntil;
    private boolean cycleWaitingForButtons;

    private final BroadcastReceiver sessionEvents = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (ending) return;
            String action = intent.getAction();
            if (BluetoothDevice.ACTION_BOND_STATE_CHANGED.equals(action)) {
                if (peer == null || intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, -1) != BluetoothDevice.BOND_NONE) return;
                if (peer.equals(eventDevice(intent))) connectionLost("Die Kopplung mit dem Zielgerät wurde aufgehoben.");
            } else if (BluetoothAdapter.ACTION_STATE_CHANGED.equals(action)) {
                if (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR) == BluetoothAdapter.STATE_OFF)
                    connectionLost("Bluetooth wurde ausgeschaltet.");
            } else if (isDeviceNameChange(action)) {
                if (peer == null || !peer.equals(eventDevice(intent))) return;
                if (linked) display(connectedStatus());
                else if (registered && !preparing && nextRole == null) display(connectingStatus());
            } else if (nextCycleUptime != 0) {
                display(status);
            }
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        IntentFilter events = new IntentFilter(Intent.ACTION_TIME_CHANGED);
        events.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        events.addAction(BluetoothAdapter.ACTION_STATE_CHANGED);
        events.addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED);
        events.addAction(BluetoothDevice.ACTION_NAME_CHANGED);
        events.addAction(BluetoothDevice.ACTION_ALIAS_CHANGED);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(sessionEvents, events, Context.RECEIVER_EXPORTED);
        else registerReceiver(sessionEvents, events);
    }

    static boolean isDeviceNameChange(String action) {
        return BluetoothDevice.ACTION_NAME_CHANGED.equals(action) || BluetoothDevice.ACTION_ALIAS_CHANGED.equals(action);
    }

    static BluetoothDevice eventDevice(Intent intent) {
        return Build.VERSION.SDK_INT >= 33
            ? intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice.class)
            : intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
    }

    private void display(String text) {
        status = text;
        if (refresh != null) refresh.run();
        publishNotification();
    }

    void publishNotification() {
        if (!ending) getSystemService(NotificationManager.class).notify(1, notification());
    }

    private static Uri newActionId() {
        return Uri.fromParts("btmaus-action", UUID.randomUUID().toString(), null);
    }

    private PendingIntent notificationAction(String action, Uri id) {
        Intent intent = new Intent(this, MouseService.class).setAction(action).setData(id);
        return PendingIntent.getService(this, 0, intent, PendingIntent.FLAG_IMMUTABLE);
    }

    private Notification notification() {
        int flags = PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT;
        Intent showApp = Intent.makeMainActivity(new ComponentName(this, Options.class))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent open = PendingIntent.getActivity(this, 0, showApp, flags);
        if (disconnectAction == null) disconnectAction = notificationAction(STOP, sessionActionId);
        Notification.Builder builder = new Notification.Builder(this, CHANNEL).setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentTitle("Bluetooth-Maus und Tastatur").setContentText(status).setContentIntent(open)
            .setOnlyAlertOnce(true).setOngoing(true)
            .addAction(new Notification.Action.Builder(null, "Trennen", disconnectAction).build());
        if (stopTestAction != null)
            builder.addAction(new Notification.Action.Builder(null, "Test beenden", stopTestAction).build());
        long due = nextCycleWallTime();
        if (due != 0) builder.setWhen(due).setShowWhen(true).setUsesChronometer(true).setChronometerCountDown(true);
        return builder.build();
    }

    String activityStatus() {
        long due = nextCycleWallTime();
        return due == 0 ? status : status + " · geplant um " + DateFormat.format("HH:mm:ss", due);
    }

    boolean acceptsInput() {
        return linked && !ending;
    }

    private long nextCycleWallTime() {
        if (nextCycleUptime == 0 || ending) return 0;
        return System.currentTimeMillis() + Math.max(0, nextCycleUptime - SystemClock.uptimeMillis());
    }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        if (intent == null) {
            stop("Getrennt");
            return START_NOT_STICKY;
        }
        String action = intent.getAction();
        Uri actionId = intent.getData();
        if (STOP.equals(action)) {
            if (sessionActionId.equals(actionId)) disconnect();
            else if (session != this) stopSelfResult(id);
            return START_NOT_STICKY;
        }
        if (STOP_TEST.equals(action)) {
            if (session != this) stopSelfResult(id);
            else if (!ending && testing && testActionId.equals(actionId)) setTesting(false);
            return START_NOT_STICKY;
        }
        try {
            String address = intent.getStringExtra("address");
            if (session == this) {
                if (pairingReady && address != null) selectPeer(address);
                return START_NOT_STICKY;
            }
            getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel(CHANNEL, "Bluetooth-Verbindung", NotificationManager.IMPORTANCE_LOW));
            startForeground(1, notification());
            session = this;
            role = Role.valueOf(intent.getStringExtra("role"));
            adapter = getSystemService(BluetoothManager.class).getAdapter();
            if (adapter == null || !adapter.isEnabled()) {
                stop("Bluetooth einschalten und erneut verbinden.");
                return START_NOT_STICKY;
            }
            preparing = address == null;
            if (!preparing) {
                peer = requireBondedTarget(address);
                if (peer == null) return START_NOT_STICKY;
            }
            display("Öffne Bluetooth-HID-Profil …");
            armTimeout(45_000, "Android hat das Bluetooth-HID-Profil auf diesem Sender nicht bereitgestellt.");
            if (!adapter.getProfileProxy(this, listener, BluetoothProfile.HID_DEVICE))
                stop("HID-Geräteprofil auf diesem Sender nicht verfügbar.");
        } catch (SecurityException denied) {
            stop(BLUETOOTH_PERMISSION_REQUIRED);
        } catch (IllegalArgumentException invalid) {
            stop("Bluetooth-Rolle oder Zielgerät ungültig. Bitte neu auswählen.");
        }
        return START_NOT_STICKY;
    }

    private void armTimeout(long duration, String message) {
        timer.removeCallbacks(timeout);
        timeoutMessage = message;
        timer.postDelayed(timeout, duration);
    }

    private void armHidCallbackTimeout(boolean sent, String message) {
        // Some Android builds still confirm a request after returning false.
        armTimeout(sent ? 45_000 : REJECTED_HID_CALLBACK_TIMEOUT_MS, message);
    }

    void refreshPairingTimeout() {
        if (pairingReady) armTimeout(240_000, "Die Kopplungsvorbereitung ist abgelaufen. Starte sie bei Bedarf erneut.");
    }

    private BluetoothDevice requireBondedTarget(String address) {
        BluetoothDevice target = adapter.getRemoteDevice(address);
        if (target.getBondState() == BluetoothDevice.BOND_BONDED) return target;
        stop("Bitte das Zielgerät zuerst koppeln.");
        return null;
    }

    private void selectPeer(String address) {
        BluetoothDevice target = requireBondedTarget(address);
        if (target == null) return;
        peer = target;
        preparing = pairingReady = false;
        waitingForTarget = false;
        for (BluetoothDevice device : hid.getConnectedDevices()) {
            if (!peer.equals(device)) hid.disconnect(device);
        }
        display(connectingStatus());
        armTimeout(45_000, "Keine Bluetooth-Eingabeverbindung zum Ziel. Prüfe dort die Kopplung und versuche es erneut.");
        timer.removeCallbacks(checkConnection);
        connectAttempts = 0;
        checkConnection();
    }

    private String peerLabel() {
        return deviceLabel(peer);
    }

    private String connectingStatus() {
        String label = peerLabel();
        if (waitingForTarget)
            return "Warte auf " + label + " · " + role + ". Am Ziel HID verbinden oder bei veraltetem Profil neu koppeln.";
        return "Verbinde mit " + label + " …";
    }

    private void waitForTarget() {
        if (waitingForTarget) return;
        waitingForTarget = true;
        display(connectingStatus());
    }

    static String deviceLabel(BluetoothDevice device) {
        try {
            String alias = Build.VERSION.SDK_INT >= 30 ? device.getAlias() : null;
            if (alias != null && !alias.trim().isEmpty()) return alias;
            String name = device.getName();
            if (name != null && !name.trim().isEmpty()) return name;
        } catch (SecurityException ignored) {
            // Permission can change after the app obtains a device object.
        }
        return device.getAddress();
    }

    private void checkConnection() {
        if (ending || linked || nextRole != null || hid == null || peer == null || !registered) return;
        try {
            int state = hid.getConnectionState(peer);
            if (state == BluetoothProfile.STATE_CONNECTED) {
                connected();
                return;
            }
            int nextCheck = CONNECTION_CHECK_MS;
            if (state == BluetoothProfile.STATE_DISCONNECTED) {
                if (connectAttempts <= CONNECT_RETRY_DELAYS_MS.length) {
                    hid.connect(peer);
                    if (connectAttempts < CONNECT_RETRY_DELAYS_MS.length)
                        nextCheck = CONNECT_RETRY_DELAYS_MS[connectAttempts];
                    connectAttempts++;
                } else waitForTarget();
            }
            timer.postDelayed(checkConnection, nextCheck);
        } catch (SecurityException e) {
            stop(BLUETOOTH_PERMISSION_REQUIRED);
        }
    }

    private final BluetoothProfile.ServiceListener listener = new BluetoothProfile.ServiceListener() {
        public void onServiceConnected(int profile, BluetoothProfile proxy) {
            if (ending) { closeProfile(profile, proxy); return; }
            hid = (BluetoothHidDevice) proxy;
            register();
        }
        public void onServiceDisconnected(int profile) {
            BluetoothHidDevice proxy = hid;
            hid = null;
            connectionLost("Bluetooth-Dienst getrennt.");
            closeProfile(profile, proxy);
        }
    };

    private void closeProfile(int profile, BluetoothProfile proxy) {
        if (proxy == null) return;
        try {
            adapter.closeProfileProxy(profile, proxy);
        } catch (SecurityException denied) {
            Log.w("BluetoothMaus", "Bluetooth-Profil konnte nicht freigegeben werden.", denied);
        }
    }

    private void register() {
        display("Registriere " + role + " …");
        bootHosts.clear();
        pendingBoot = null;
        keyboardLeds.clear();
        registrationRequested = true;
        BluetoothHidDeviceAppSdpSettings sdp = new BluetoothHidDeviceAppSdpSettings(
            "Bluetooth-Eingabe · " + role, role.label, "Bluetooth-Maus",
            role.subclass, role.descriptor());
        Executor main = getMainExecutor();
        hidCallbackExecutor = new Executor() {
            @Override public void execute(Runnable event) {
                main.execute(() -> {
                    // A previous registration may still have callbacks queued on the main thread.
                    if (hidCallbackExecutor != this || ending) return;
                    try {
                        event.run();
                    } catch (SecurityException denied) {
                        stop(BLUETOOTH_PERMISSION_REQUIRED);
                    }
                });
            }
        };
        try {
            boolean sent = hid.registerApp(sdp, null, null, hidCallbackExecutor, callback);
            armHidCallbackTimeout(sent, "Die Bestätigung für die Anmeldung des HID-Profils fehlt. "
                + "Schließe bei Bedarf andere Bluetooth-Eingabe-Apps und versuche es erneut.");
        } catch (SecurityException e) {
            stop(BLUETOOTH_PERMISSION_REQUIRED);
        }
    }

    void changeRole(Role requested) {
        if (ending || !registered || nextRole != null || role == requested) return;
        flushPendingInput();
        if (ending) return;
        timer.removeCallbacks(checkConnection);
        nextRole = requested;
        linked = pairingReady = false;
        display("Wechsle zu „" + requested + "“ …");
        if (hidFlushUntil > SystemClock.uptimeMillis()) timer.postAtTime(switchProfile, hidFlushUntil);
        else unregisterForRoleChange();
    }

    private void unregisterForRoleChange() {
        hidFlushUntil = 0;
        try {
            boolean sent = hid.unregisterApp();
            armHidCallbackTimeout(sent, "Die Bestätigung für die Abmeldung des HID-Profils fehlt. Bitte erneut verbinden.");
        } catch (SecurityException ignored) {
            stop(BLUETOOTH_PERMISSION_REQUIRED);
        }
    }

    private final BluetoothHidDevice.Callback callback = new BluetoothHidDevice.Callback() {
        public void onAppStatusChanged(BluetoothDevice plugged, boolean available) {
            if (ending || hid == null || (available && (registered || nextRole != null))) return;
            boolean wasRegistered = registered;
            registered = available;
            if (!available) {
                timer.removeCallbacks(switchProfile);
                hidFlushUntil = 0;
                registrationRequested = false;
                if (nextRole == null) {
                    connectionLost(wasRegistered ? "Android hat das HID-Profil abgemeldet."
                        : "Android hat das HID-Profil nicht angemeldet. "
                            + "Schließe bei Bedarf andere Bluetooth-Eingabe-Apps und versuche es erneut.");
                    return;
                }
                role = nextRole;
                nextRole = null;
                register();
            } else if (preparing) {
                pairingReady = true;
                refreshPairingTimeout();
                display(role + " bereit. Jetzt am Ziel koppeln und hier das Ziel auswählen.");
            } else selectPeer(peer.getAddress());
        }
        public void onConnectionStateChanged(BluetoothDevice device, int state) {
            if (ending || hid == null || nextRole != null || !registered) return;
            if (state == BluetoothProfile.STATE_DISCONNECTED) {
                bootHosts.remove(device);
                keyboardLeds.remove(device);
                if (peer == null || device.equals(peer)) pendingBoot = null;
            } else if (state == BluetoothProfile.STATE_CONNECTED && (peer == null || device.equals(peer))) {
                applyPendingProtocol(device);
            }
            if (preparing) return;
            if (!device.equals(peer)) {
                if (state == BluetoothProfile.STATE_CONNECTED) hid.disconnect(device);
                return;
            }
            if (state == BluetoothProfile.STATE_CONNECTED) connected();
            else if (state == BluetoothProfile.STATE_DISCONNECTED) {
                if (linked) connectionLost("Zielgerät getrennt.");
                else waitForTarget();
            }
        }
        @Override public void onVirtualCableUnplug(BluetoothDevice device) {
            if (ending || hid == null || !registered || peer == null) return;
            if (peer.equals(device)) connectionLost("Das Zielgerät hat die Bluetooth-Eingabeverbindung aufgehoben.");
        }
        public void onSetProtocol(BluetoothDevice device, byte protocol) {
            boolean boot = protocol == BluetoothHidDevice.PROTOCOL_BOOT_MODE;
            if (device == null) {
                // A host can negotiate on the control channel before Android binds a peer.
                pendingBoot = boot;
            } else {
                if (peer == null || device.equals(peer)) pendingBoot = null;
                boolean changed = boot ? bootHosts.add(device) : bootHosts.remove(device);
                if (changed && acceptsInput() && device.equals(peer)) sendInputState();
            }
        }
        public void onGetReport(BluetoothDevice device, byte type, byte id, int limit) {
            handleReport(device, () -> {
                if (acceptReportFrom(device)) {
                    if (type != BluetoothHidDevice.REPORT_TYPE_INPUT
                            && !(role.keyboard && type == BluetoothHidDevice.REPORT_TYPE_OUTPUT)) {
                        hid.reportError(device, BluetoothHidDevice.ERROR_RSP_INVALID_PARAM);
                        return;
                    }
                    // Host initialization may run before the user selects the target.
                    boolean liveInput = linked && device.equals(peer);
                    boolean bootMode = bootHosts.contains(device);
                    int mouseReportId = bootMode ? BOOT_MOUSE_ID : MOUSE_ID;
                    if (type == BluetoothHidDevice.REPORT_TYPE_INPUT) {
                        if (role.mouse && id == mouseReportId) {
                            byte[] report = mouse(bootMode, liveInput ? buttons : 0, 0, 0, 0);
                            replyReport(device, type, id, limit, report);
                            return;
                        }
                        if (role.keyboard && id == keyboardReportId(device)) {
                            byte[] report = liveInput ? keyboard(modifiers, key) : keyboard(0, 0);
                            replyReport(device, type, id, limit, report);
                            return;
                        }
                    }
                    if (role.keyboard && type == BluetoothHidDevice.REPORT_TYPE_OUTPUT && id == keyboardReportId(device)) {
                        Byte leds = keyboardLeds.get(device);
                        replyReport(device, type, id, limit, new byte[]{leds == null ? (byte) 0 : leds});
                        return;
                    }
                }
                hid.reportError(device, BluetoothHidDevice.ERROR_RSP_INVALID_RPT_ID);
            });
        }
        public void onSetReport(BluetoothDevice device, byte type, byte id, byte[] data) {
            handleReport(device, () -> {
                if (!acceptReportFrom(device)) {
                    hid.reportError(device, BluetoothHidDevice.ERROR_RSP_NOT_READY);
                } else if (!role.keyboard || type != BluetoothHidDevice.REPORT_TYPE_OUTPUT) {
                    hid.reportError(device, BluetoothHidDevice.ERROR_RSP_INVALID_PARAM);
                } else if (id != keyboardReportId(device)) {
                    hid.reportError(device, BluetoothHidDevice.ERROR_RSP_INVALID_RPT_ID);
                } else if (data.length != 1) {
                    hid.reportError(device, BluetoothHidDevice.ERROR_RSP_INVALID_PARAM);
                } else {
                    rememberKeyboardLeds(device, data[0]);
                    hid.reportError(device, BluetoothHidDevice.ERROR_RSP_SUCCESS);
                }
            });
        }
        public void onInterruptData(BluetoothDevice device, byte id, byte[] data) {
            handleReport(device, () -> {
                if (role.keyboard && data.length == 1 && acceptReportFrom(device) && id == keyboardReportId(device))
                    rememberKeyboardLeds(device, data[0]);
            });
        }
    };

    private void replyReport(BluetoothDevice device, byte type, byte id, int limit, byte[] payload) {
        hid.replyReport(device, type, id, limitReportData(payload, limit));
    }

    private void handleReport(BluetoothDevice device, Runnable handle) {
        if (hid == null || ending || device == null || !registered) return;
        handle.run();
    }

    private boolean acceptReportFrom(BluetoothDevice device) {
        if (!device.equals(peer) && (!pairingReady || device.getBondState() != BluetoothDevice.BOND_BONDED)) return false;
        // A report can identify the host of an earlier anonymous protocol change.
        applyPendingProtocol(device);
        return true;
    }

    private void rememberKeyboardLeds(BluetoothDevice device, byte report) {
        byte leds = (byte) (report & 0x1f);
        Byte previous = keyboardLeds.put(device, leds);
        if (acceptsInput() && device.equals(peer) && refresh != null
                && (previous == null || ((previous ^ leds) & CAPS_LOCK_LED) != 0)) refresh.run();
    }

    Boolean capsLockState() {
        Byte leds = keyboardLeds.get(peer);
        return leds == null ? null : (leds & CAPS_LOCK_LED) != 0;
    }

    private void applyPendingProtocol(BluetoothDevice device) {
        if (pendingBoot == null) return;
        if (pendingBoot) bootHosts.add(device);
        else bootHosts.remove(device);
        pendingBoot = null;
    }

    private boolean boot() { return bootHosts.contains(peer); }
    private int mouseId() { return boot() ? BOOT_MOUSE_ID : MOUSE_ID; }
    private int keyboardReportId(BluetoothDevice device) {
        return bootHosts.contains(device) ? BOOT_KEYBOARD_ID : KEYBOARD_ID;
    }
    private int keyboardId() { return keyboardReportId(peer); }
    private byte[] mouseReport() { return mouse(boot(), buttons, 0, 0, 0); }

    private void connected() {
        if (linked) return;
        applyPendingProtocol(peer);
        linked = true;
        buttons = modifiers = key = 0;
        timer.removeCallbacks(timeout);
        timer.removeCallbacks(checkConnection);
        sendInputState();
        if (ending) return;
        getSharedPreferences(Options.PREFERENCES, MODE_PRIVATE).edit()
            .putString(Options.LAST_CONNECTED_ADDRESS, peer.getAddress()).apply();
        display(connectedStatus());
    }

    void move(int x, int y, int wheel) {
        if (!acceptsInput() || !role.mouse) return;
        boolean bootMode = boot();
        if (bootMode) wheel = 0;
        if (x == 0 && y == 0 && wheel == 0) return;
        if (!finishTestMotionBeforeInput()) return;
        int reportId = bootMode ? BOOT_MOUSE_ID : MOUSE_ID;
        while (x != 0 || y != 0 || wheel != 0) {
            int dx = clamp(x), dy = clamp(y), scroll = clamp(wheel);
            if (!send(reportId, mouse(bootMode, buttons, dx, dy, scroll))) return;
            x -= dx;
            y -= dy;
            wheel -= scroll;
        }
    }

    private static int clamp(int delta) { return Math.max(-127, Math.min(127, delta)); }

    void button(int mask, boolean down) {
        if (!acceptsInput() || !role.mouse) return;
        int nextButtons = down ? buttons | mask : buttons & ~mask;
        if (nextButtons == buttons) return;
        if (down && !finishTestMotionBeforeInput()) return;
        buttons = nextButtons;
        if (send(mouseId(), mouseReport())) resumeWaitingCycle();
    }

    private boolean finishTestMotionBeforeInput() {
        if (outstanding == 0) return true;
        timer.removeCallbacks(returnMotion);
        return finishCycle();
    }

    void key(int modifiers, int usage) {
        if (acceptsInput() && role.keyboard) {
            this.modifiers = modifiers;
            key = usage;
            send(keyboardId(), keyboard(modifiers, key));
        }
    }

    private boolean send(int id, byte[] report) {
        try {
            if (hid != null && hid.sendReport(peer, id, report)) return true;
        } catch (SecurityException denied) {
            stop(BLUETOOTH_PERMISSION_REQUIRED);
            return false;
        }
        stop("Bluetooth-Eingabe fehlgeschlagen. Bitte erneut verbinden.");
        return false;
    }

    void releaseInput() {
        boolean releaseMouse = buttons != 0;
        boolean releaseKeyboard = modifiers != 0 || key != 0;
        buttons = modifiers = key = 0;
        if (!acceptsInput()) return;
        if (releaseMouse) send(mouseId(), mouseReport());
        if (!ending && releaseKeyboard) send(keyboardId(), keyboard(0, 0));
        resumeWaitingCycle();
    }

    private void sendInputState() {
        if (role.mouse) send(mouseId(), mouseReport());
        if (!ending && role.keyboard) send(keyboardId(), keyboard(modifiers, key));
    }

    void setTesting(boolean enabled) {
        if (!enabled) {
            clearTest();
            if (acceptsInput()) display(connectedStatus());
        } else if (acceptsInput() && role.mouse && !testing) {
            testActionId = newActionId();
            stopTestAction = notificationAction(STOP_TEST, testActionId);
            testing = true;
            cycles = 0;
            wake = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "btmaus:lauf");
            wake.acquire();
            schedule();
        }
    }

    private void clearTest() {
        testing = false;
        testActionId = null;
        if (stopTestAction != null) {
            stopTestAction.cancel();
            stopTestAction = null;
        }
        nextCycleUptime = 0;
        cycleWaitingForButtons = false;
        timer.removeCallbacks(begin);
        timer.removeCallbacks(returnMotion);
        timer.removeCallbacks(updateCycleStatus);
        if (wake != null && wake.isHeld()) wake.release();
        returnSteps();
    }

    private void schedule() {
        nextCycleUptime = SystemClock.uptimeMillis() + motion.intervalMs();
        timer.postAtTime(begin, nextCycleUptime);
        // A manual mouse event may still need to send its own report after the return path.
        timer.post(updateCycleStatus);
    }

    private String connectedStatus() {
        String text = peerLabel() + " · " + role;
        if (!testing) return text;
        text += " · Testzyklen " + cycles;
        return cycleWaitingForButtons ? text + " · wartet auf Freigabe der Maustasten" : text;
    }

    private boolean sendStep(int[] delta) {
        return send(mouseId(), mouse(boot(), buttons, delta[0], delta[1], 0));
    }

    private void beginCycle() {
        nextCycleUptime = 0;
        cycleWaitingForButtons = buttons != 0;
        if (cycleWaitingForButtons) {
            display(connectedStatus());
            return;
        }
        pending = motion.path();
        if (!sendStep(pending[0])) return;
        outstanding = 1;
        if (!sendStep(pending[1])) return;
        outstanding = 2;
        int pause = motion.pauseMs();
        returnAtNanos = SystemClock.elapsedRealtimeNanos() + TimeUnit.MILLISECONDS.toNanos(pause);
        timer.postDelayed(returnMotion, pause);
    }

    private void resumeWaitingCycle() {
        if (cycleWaitingForButtons && buttons == 0 && !ending) beginCycle();
    }

    private void finishScheduledCycle() {
        long remaining = returnAtNanos - SystemClock.elapsedRealtimeNanos();
        if (remaining > 0) {
            // Handler deadlines have millisecond resolution.
            timer.postDelayed(returnMotion, TimeUnit.NANOSECONDS.toMillis(remaining) + 1);
            return;
        }
        finishCycle();
    }

    private boolean finishCycle() {
        if (!returnSteps()) return false;
        cycles++;
        Log.i("BluetoothMaustest", "Zyklus " + cycles + " gesendet");
        schedule();
        return true;
    }

    private boolean returnSteps() {
        while (outstanding > 0) {
            if (!linked || !sendStep(pending[4 - outstanding])) return false;
            outstanding--;
        }
        return true;
    }

    private void flushPendingInput() {
        boolean pendingInput = linked && (buttons != 0 || modifiers != 0 || key != 0 || outstanding != 0);
        clearTest();
        releaseInput();
        // Android can otherwise tear down the link before the queued reports arrive.
        if (pendingInput && !ending) hidFlushUntil = SystemClock.uptimeMillis() + HID_FLUSH_MS;
    }

    private void stop(String message) {
        stop(message, false);
    }

    private void connectionLost(String message) {
        linked = pairingReady = false;
        stop(message);
    }

    void disconnect() {
        stop("Getrennt", true);
    }

    private void stop(String message, boolean userRequested) {
        if (ending) return;
        if (userRequested && linked) flushPendingInput();
        if (ending) return;
        ending = true;
        pairingReady = false;
        if (userRequested) linked = false;
        timer.removeCallbacksAndMessages(null);
        if (userRequested && hidFlushUntil > SystemClock.uptimeMillis()) {
            display("Trenne …");
            timer.postAtTime(() -> finishStop(message), hidFlushUntil);
        } else {
            finishStop(message);
        }
    }

    private void finishStop(String message) {
        display(message);
        stopSelf();
    }

    @Override public void onDestroy() {
        ending = true;
        timer.removeCallbacksAndMessages(null);
        try {
            unregisterReceiver(sessionEvents);
            clearTest();
            if (hid != null) {
                try {
                    if (linked) {
                        if (role.mouse) hid.sendReport(peer, mouseId(), mouse(boot(), 0, 0, 0, 0));
                        if (role.keyboard) hid.sendReport(peer, keyboardId(), keyboard(0, 0));
                    }
                } finally {
                    if (registrationRequested) hid.unregisterApp();
                }
            }
        } catch (SecurityException ignored) {
            // The profile proxy is released even after a permission change.
        } finally {
            if (disconnectAction != null) disconnectAction.cancel();
            closeProfile(BluetoothProfile.HID_DEVICE, hid);
            if (session == this) session = null;
            stopForeground(STOP_FOREGROUND_REMOVE);
            if (refresh != null) refresh.run();
            super.onDestroy();
        }
    }
    @Override public IBinder onBind(Intent intent) { return null; }
}
