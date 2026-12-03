package de.teladi.btmaus;

import android.Manifest;
import android.app.Activity;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.*;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import de.teladi.btmaus.HidReports.Role;

public final class Options extends Activity {
    static final String PREFERENCES = "Options";
    static final String LAST_CONNECTED_ADDRESS = "address";
    private Spinner target, role;
    private static final String STATE_TARGET = "targetAddress";
    private static final String STATE_OPTIONS = "optionsVisible";
    private static final String STATE_KEYBOARD = "showKeyboard";
    private static final String STATE_LINKED = "wasLinked";
    private static final String CAT_PAWS = "cat_paws";
    private Switch enable, catPaws;
    private MouseButton leftMouse, rightMouse;
    private Button discover, connect, stop, showOptions, changeInput, notificationSettings;
    private LinearLayout settings, mouse;
    private KeyboardView keyboard;
    private Touchpad touchpad;
    private TextView status;
    private BluetoothAdapter bluetoothAdapter;
    private boolean bluetoothEnabled;
    private boolean bluetoothAccessDenied;
    private final ArrayList<BluetoothDevice> devices = new ArrayList<>();
    private final HashMap<BluetoothDevice, String> deviceNames = new HashMap<>();
    private String targetWithoutDevices;
    private boolean rendering, optionsVisible = true, showKeyboard, wasLinked;
    private final BroadcastReceiver deviceChanges = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (!MouseService.isDeviceNameChange(intent.getAction())) {
                populate();
                return;
            }
            BluetoothDevice device = MouseService.eventDevice(intent);
            String previous = deviceNames.get(device);
            if (previous == null) return;
            if (!hasConnect()) {
                populate();
                return;
            }
            String name = MouseService.deviceLabel(device);
            if (name.equals(previous)) return;
            deviceNames.put(device, name);
            showTargets(targetAddress());
        }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        setTitle("Bluetooth-Maus und Tastatur");
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int padding = dp(16);
        box.setPadding(padding, padding, padding, padding);
        ScrollView scroll = new ScrollView(this);
        scroll.setFitsSystemWindows(true);
        scroll.addView(box);
        setContentView(scroll);
        status = new TextView(this);
        status.setTextSize(18);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        box.addView(status);
        if (Build.VERSION.SDK_INT < 28) {
            status.setText("Für die Bluetooth-Eingaberolle ist Android 9 oder neuer erforderlich.");
            return;
        }

        BluetoothManager bluetoothManager = getSystemService(BluetoothManager.class);
        bluetoothAdapter = bluetoothManager == null ? null : bluetoothManager.getAdapter();
        targetWithoutDevices = getSharedPreferences(PREFERENCES, MODE_PRIVATE).getString(LAST_CONNECTED_ADDRESS, "");
        if (state != null) {
            targetWithoutDevices = state.getString(STATE_TARGET, targetWithoutDevices);
            optionsVisible = state.getBoolean(STATE_OPTIONS, true);
            showKeyboard = state.getBoolean(STATE_KEYBOARD);
            wasLinked = state.getBoolean(STATE_LINKED);
        }

        Configuration configuration = getResources().getConfiguration();
        boolean compactKeyboard = configuration.screenWidthDp >= 600 && configuration.screenHeightDp <= 420;
        LinearLayout actions = new LinearLayout(this);
        box.addView(actions);
        showOptions = action(actions, "Optionen", v -> {
            releaseInput();
            optionsVisible = !optionsVisible;
            render();
        });
        stop = action(actions, "Trennen", v -> {
            MouseService session = MouseService.session;
            if (session != null) session.disconnect();
        });
        settings = new LinearLayout(this);
        settings.setOrientation(LinearLayout.VERTICAL);
        box.addView(settings);

        TextView roleLabel = new TextView(this);
        roleLabel.setText("Bluetooth-Rolle");
        settings.addView(roleLabel);
        role = new Spinner(this);
        role.setContentDescription("Bluetooth-Rolle");
        role.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, Role.values()));
        role.setSelection(preferredRole().ordinal());
        settings.addView(role);
        TextView roleHint = new TextView(this);
        roleHint.setText("Falls das Ziel nach einem Rollenwechsel nur die alte Eingabe erkennt, kopple es erneut.");
        settings.addView(roleHint);
        role.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int index, long id) {
                Role selected = Role.values()[index];
                getPreferences(0).edit().putString("role", selected.name()).apply();
                MouseService session = MouseService.session;
                if (session != null) session.changeRole(selected);
                render();
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });

        TextView targetLabel = new TextView(this);
        targetLabel.setText("Gekoppeltes Zielgerät");
        settings.addView(targetLabel);
        target = new Spinner(this);
        target.setContentDescription("Gekoppeltes Zielgerät");
        settings.addView(target);
        connect = action(settings, "Verbinden", v -> {
            BluetoothDevice selected = selectedDevice();
            if (selected == null) return;
            startForegroundService(service().putExtra("address", selected.getAddress()));
        });
        target.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int index, long id) {
                render();
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {
                render();
            }
        });
        discover = action(settings, "Kopplung vorbereiten", v -> {
            if (needsConnectPermission() || !hasAdvertise()) {
                openAppSettings("Öffne die App-Informationen in den Android-Einstellungen und erlaube „Geräte in der Nähe“.");
                return;
            }
            MouseService session = MouseService.session;
            if (session == null) startForegroundService(service());
            else if (session.pairingReady) {
                startActivity(new Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE)
                    .putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 120));
                session.refreshPairingTimeout();
            }
        });
        action(settings, "Bluetooth-Einstellungen", v -> startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS)));

        catPaws = new Switch(this);
        catPaws.setText("Katzenpfoten als Maustasten");
        catPaws.setChecked(getPreferences(0).getBoolean(CAT_PAWS, false));
        settings.addView(catPaws);

        enable = new Switch(this);
        enable.setText("Zufällige Mausbewegung testen");
        settings.addView(enable);
        enable.setOnCheckedChangeListener((button, checked) -> {
            MouseService session = MouseService.session;
            if (!rendering && session != null) session.setTesting(checked);
        });
        notificationSettings = action(settings, "Test-Benachrichtigung erlauben", v -> openNotificationSettings());
        changeInput = action(compactKeyboard ? actions : box, "Tastatur anzeigen", v -> {
            releaseInput();
            showKeyboard = !showKeyboard;
            render();
        });
        mouse = new LinearLayout(this);
        mouse.setOrientation(LinearLayout.VERTICAL);
        box.addView(mouse);
        touchpad = new Touchpad(this);
        int maxTouchpadHeight = dp(240);
        mouse.addView(touchpad, new LinearLayout.LayoutParams(-1, maxTouchpadHeight));
        LinearLayout buttons = new LinearLayout(this);
        mouse.addView(buttons);
        leftMouse = new MouseButton(this, "Linke Maustaste", 1);
        rightMouse = new MouseButton(this, "Rechte Maustaste", 2);
        buttons.addView(leftMouse, new LinearLayout.LayoutParams(0, -2, 1));
        buttons.addView(rightMouse, new LinearLayout.LayoutParams(0, -2, 1));
        applyMouseAppearance(catPaws.isChecked());
        catPaws.setOnCheckedChangeListener((button, checked) -> {
            getPreferences(0).edit().putBoolean(CAT_PAWS, checked).apply();
            applyMouseAppearance(checked);
        });
        View.OnLayoutChangeListener fitTouchpad = (view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            if (mouse.getVisibility() != View.VISIBLE || scroll.getHeight() == 0) return;
            int viewport = scroll.getHeight() - scroll.getPaddingTop() - scroll.getPaddingBottom();
            int controls = status.getHeight() + actions.getHeight() + buttons.getHeight()
                + box.getPaddingTop() + box.getPaddingBottom();
            if (!compactKeyboard && changeInput.getVisibility() == View.VISIBLE) controls += changeInput.getHeight();

            int textHeight = touchpad.getLineHeight() * touchpad.getLineCount();
            int minTouchpadHeight = Math.min(maxTouchpadHeight, Math.max(dp(72), textHeight));
            int height = Math.max(minTouchpadHeight, Math.min(maxTouchpadHeight, viewport - controls));
            if (touchpad.getLayoutParams().height != height) {
                touchpad.getLayoutParams().height = height;
                touchpad.requestLayout();
            }
        };
        scroll.addOnLayoutChangeListener(fitTouchpad);
        box.addOnLayoutChangeListener(fitTouchpad);

        keyboard = new KeyboardView(this, compactKeyboard);
        box.addView(keyboard);
        if (Build.VERSION.SDK_INT >= 31 && (!hasConnect() || !hasAdvertise())) requestPermissions(
            Build.VERSION.SDK_INT >= 33 ? new String[]{Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.POST_NOTIFICATIONS}
                : new String[]{Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_ADVERTISE}, 1);
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    private Button action(LinearLayout parent, String label, View.OnClickListener click) {
        Button button = new Button(this);
        button.setText(label);
        button.setAllCaps(false);
        button.setOnClickListener(click);
        if (parent.getOrientation() == LinearLayout.HORIZONTAL)
            parent.addView(button, new LinearLayout.LayoutParams(0, -2, 1));
        else parent.addView(button);
        return button;
    }

    private void openAppSettings(String fallback) {
        try {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", getPackageName(), null)));
        } catch (ActivityNotFoundException ignored) {
            status.setText(fallback);
        }
    }

    private String notificationSettingsAction() {
        NotificationManager notifications = getSystemService(NotificationManager.class);
        if (!notifications.areNotificationsEnabled()) return Settings.ACTION_APP_NOTIFICATION_SETTINGS;
        NotificationChannel channel = notifications.getNotificationChannel(MouseService.CHANNEL);
        return channel != null && channel.getImportance() == NotificationManager.IMPORTANCE_NONE
            ? Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS : null;
    }

    private void openNotificationSettings() {
        String action = notificationSettingsAction();
        if (action == null) {
            render();
            return;
        }
        Intent settings = new Intent(action).putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
        if (Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS.equals(action))
            settings.putExtra(Settings.EXTRA_CHANNEL_ID, MouseService.CHANNEL);
        try {
            startActivity(settings);
        } catch (ActivityNotFoundException ignored) {
            openAppSettings("Öffne die App-Informationen in den Android-Einstellungen und erlaube Benachrichtigungen.");
        }
    }

    private void applyMouseAppearance(boolean paw) {
        leftMouse.setPaw(paw);
        rightMouse.setPaw(paw);
    }

    private Role preferredRole() {
        return Role.valueOf(getPreferences(0).getString("role", Role.MOUSE.name()));
    }

    private Role selectedRole() {
        return (Role) role.getSelectedItem();
    }

    private Intent service() {
        String selection = selectedRole().name();
        getPreferences(0).edit().putString("role", selection).apply();
        return new Intent(this, MouseService.class).putExtra("role", selection);
    }

    private boolean hasConnect() {
        return Build.VERSION.SDK_INT < 31 || checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;
    }

    private boolean needsConnectPermission() {
        return bluetoothAccessDenied || !hasConnect();
    }

    private boolean hasAdvertise() {
        return Build.VERSION.SDK_INT < 31 || checkSelfPermission(Manifest.permission.BLUETOOTH_ADVERTISE) == PackageManager.PERMISSION_GRANTED;
    }

    private BluetoothDevice selectedDevice() {
        int index = target.getSelectedItemPosition() - 1;
        return index >= 0 && index < devices.size() ? devices.get(index) : null;
    }

    private String targetAddress() {
        if (devices.isEmpty()) return targetWithoutDevices;
        BluetoothDevice selected = selectedDevice();
        return selected == null ? "" : selected.getAddress();
    }

    private void populate() {
        if (target == null) return;
        String selectedAddress = targetAddress();
        devices.clear();
        deviceNames.clear();
        bluetoothAccessDenied = false;
        try {
            bluetoothEnabled = hasConnect() && bluetoothAdapter != null && bluetoothAdapter.isEnabled();
            if (bluetoothEnabled) devices.addAll(bluetoothAdapter.getBondedDevices());
        } catch (SecurityException denied) {
            bluetoothEnabled = false;
            bluetoothAccessDenied = true;
        }
        targetWithoutDevices = bluetoothEnabled ? "" : selectedAddress;
        for (BluetoothDevice device : devices) deviceNames.put(device, MouseService.deviceLabel(device));
        showTargets(selectedAddress);
    }

    private void showTargets(String selectedAddress) {
        Collator byName = Collator.getInstance(getResources().getConfiguration().getLocales().get(0));
        devices.sort(Comparator.comparing((BluetoothDevice device) -> deviceNames.get(device), byName)
            .thenComparing(BluetoothDevice::getAddress));
        ArrayList<String> labels = new ArrayList<>();
        labels.add("Zielgerät auswählen …");
        int selected = 0;
        for (BluetoothDevice device : devices) {
            String address = device.getAddress();
            if (address.equals(selectedAddress)) selected = labels.size();
            String label = deviceNames.get(device);
            labels.add(label.equals(address) ? address : label + " · " + address);
        }
        target.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, labels));
        target.setSelection(selected);
        render();
    }

    private void render() {
        if (keyboard == null) return;
        rendering = true;
        MouseService session = MouseService.session;
        boolean linked = bluetoothEnabled && session != null && session.acceptsInput();
        if (linked && !wasLinked) optionsVisible = false;
        if (!linked && wasLinked) clearInputViews();
        wasLinked = linked;
        Role current = linked ? session.role : selectedRole();
        settings.setVisibility(!linked || optionsVisible ? View.VISIBLE : View.GONE);
        showOptions.setVisibility(linked ? View.VISIBLE : View.GONE);
        stop.setVisibility(session != null ? View.VISIBLE : View.GONE);
        role.setEnabled(session == null || linked || session.pairingReady);
        boolean needsConnect = needsConnectPermission();
        boolean canSelect = bluetoothEnabled && (session == null || session.pairingReady);
        boolean needsAdvertisePermission = canSelect && !hasAdvertise();
        target.setEnabled(canSelect);
        connect.setEnabled(canSelect && selectedDevice() != null);
        discover.setEnabled(canSelect || needsConnect);
        if (needsConnect || needsAdvertisePermission) discover.setText("App-Berechtigungen öffnen");
        else discover.setText(session != null && session.pairingReady ? "Für Zielgeräte sichtbar machen" : "Kopplung vorbereiten");
        catPaws.setVisibility(current.mouse ? View.VISIBLE : View.GONE);
        enable.setEnabled(linked && current.mouse);
        enable.setChecked(linked && session.testing);
        notificationSettings.setVisibility(linked && current.mouse && notificationSettingsAction() != null ? View.VISIBLE : View.GONE);
        changeInput.setVisibility(linked && current == Role.COMBO ? View.VISIBLE : View.GONE);
        changeInput.setText(showKeyboard ? "Touchpad anzeigen" : "Tastatur anzeigen");
        mouse.setVisibility(linked && current.mouse && (current != Role.COMBO || !showKeyboard) ? View.VISIBLE : View.GONE);
        keyboard.setVisibility(linked && current.keyboard && (current != Role.COMBO || showKeyboard) ? View.VISIBLE : View.GONE);
        keyboard.showCapsLock(linked && current.keyboard ? session.capsLockState() : null);
        String connectionStatus = session == null ? MouseService.status : session.activityStatus();
        if (needsConnect) connectionStatus = "Erlaube „Geräte in der Nähe“ in den App-Berechtigungen.";
        else if (bluetoothAdapter == null) connectionStatus = "Dieses Gerät hat keinen Bluetooth-Adapter.";
        else if (!bluetoothEnabled) connectionStatus = "Bluetooth einschalten, um ein Zielgerät zu verbinden.";
        else if (needsAdvertisePermission) connectionStatus += " · Für Sichtbarkeit „Geräte in der Nähe“ erlauben.";
        status.setText(connectionStatus);
        rendering = false;
    }

    private void clearInputViews() {
        if (keyboard == null) return;
        touchpad.endGesture();
        keyboard.reset();
        leftMouse.clearPress();
        rightMouse.clearPress();
    }

    private void releaseInput() {
        clearInputViews();
        if (MouseService.session != null) MouseService.session.releaseInput();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        if (target == null) return;
        state.putString(STATE_TARGET, targetAddress());
        state.putBoolean(STATE_OPTIONS, optionsVisible);
        state.putBoolean(STATE_KEYBOARD, showKeyboard);
        state.putBoolean(STATE_LINKED, wasLinked);
    }

    @Override protected void onResume() {
        super.onResume();
        if (target == null) return;
        MouseService.refresh = this::render;
        IntentFilter filter = new IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED);
        filter.addAction(BluetoothAdapter.ACTION_STATE_CHANGED);
        filter.addAction(BluetoothDevice.ACTION_NAME_CHANGED);
        filter.addAction(BluetoothDevice.ACTION_ALIAS_CHANGED);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(deviceChanges, filter, Context.RECEIVER_EXPORTED);
        else registerReceiver(deviceChanges, filter);
        populate();
        MouseService session = MouseService.session;
        if (session != null && session.testing) session.publishNotification();
    }

    @Override protected void onPause() {
        if (target != null) {
            MouseService.refresh = null;
            releaseInput();
            unregisterReceiver(deviceChanges);
        }
        super.onPause();
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (!focused) releaseInput();
    }

    @Override public void onRequestPermissionsResult(int code, String[] names, int[] results) {
        super.onRequestPermissionsResult(code, names, results);
        populate();
    }
}
