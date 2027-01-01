package com.jfz66.mathapp.web;

import android.Manifest;
import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothServerSocket;
import android.bluetooth.BluetoothSocket;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.PermissionState;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import com.getcapacitor.annotation.Permission;
import com.getcapacitor.annotation.PermissionCallback;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Duel en Bluetooth (essai du 31 décembre) : une liaison série (RFCOMM) entre deux téléphones déjà associés, sans Internet,
 * sans Wi-Fi et sans les services Google. Un message = une ligne de texte. Côté jeu : src/duel/Link.ts.
 */
@SuppressLint("MissingPermission")
@CapacitorPlugin(name = "DuelBluetooth", permissions = { @Permission(alias = "bluetooth", strings = { Manifest.permission.BLUETOOTH_CONNECT }) })
public class DuelBluetoothPlugin extends Plugin {

    private static final UUID SERVICE = UUID.fromString("6d617468-6170-7044-8565-6c2e6a667a36");

    private final ExecutorService writer = Executors.newSingleThreadExecutor();
    private BluetoothServerSocket server;
    private BluetoothSocket socket;

    @PluginMethod
    public void host(PluginCall call) {
        if (ready(call)) startHost(call);
    }

    @PluginMethod
    public void devices(PluginCall call) {
        if (ready(call)) listDevices(call);
    }

    @PluginMethod
    public void join(PluginCall call) {
        if (ready(call)) startJoin(call);
    }

    @PluginMethod
    public void send(PluginCall call) {
        final String text = call.getString("text", "");
        final BluetoothSocket s;
        synchronized (this) {
            s = socket;
        }
        if (s == null) {
            call.reject("Pas de liaison");
            return;
        }
        writer.execute(() -> {
            try {
                s.getOutputStream().write((text + "\n").getBytes(StandardCharsets.UTF_8));
                s.getOutputStream().flush();
                call.resolve();
            } catch (IOException e) {
                call.reject("Envoi impossible");
            }
        });
    }

    @PluginMethod
    public void close(PluginCall call) {
        closeAll();
        call.resolve();
    }

    @Override
    protected void handleOnDestroy() {
        closeAll();
        writer.shutdown();
    }

    // ---------- Autorisation et Bluetooth allumé ----------

    private BluetoothAdapter adapter() {
        BluetoothManager manager = (BluetoothManager) getContext().getSystemService(Context.BLUETOOTH_SERVICE);
        return manager == null ? null : manager.getAdapter();
    }

    /** Vrai si l'on peut continuer tout de suite ; sinon l'autorisation est demandée, ou l'appel refusé avec la raison. */
    private boolean ready(PluginCall call) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && getPermissionState("bluetooth") != PermissionState.GRANTED) {
            requestPermissionForAlias("bluetooth", call, "afterPermission");
            return false;
        }
        BluetoothAdapter a = adapter();
        if (a == null) {
            call.reject("Ce téléphone n'a pas de Bluetooth.");
            return false;
        }
        if (!a.isEnabled()) {
            getActivity().startActivity(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE));
            call.reject("Le Bluetooth était éteint. Allumez-le, puis réessayez.");
            return false;
        }
        return true;
    }

    @PermissionCallback
    private void afterPermission(PluginCall call) {
        if (getPermissionState("bluetooth") != PermissionState.GRANTED) {
            call.reject("Sans l'autorisation « Appareils à proximité », le duel ne peut pas marcher.");
            return;
        }
        if (!ready(call)) return;
        switch (call.getMethodName()) {
            case "host":
                startHost(call);
                break;
            case "join":
                startJoin(call);
                break;
            default:
                listDevices(call);
        }
    }

    // ---------- Liaison ----------

    private void listDevices(PluginCall call) {
        JSArray list = new JSArray();
        for (BluetoothDevice d : adapter().getBondedDevices()) {
            JSObject o = new JSObject();
            o.put("id", d.getAddress());
            o.put("name", d.getName() == null ? d.getAddress() : d.getName());
            list.put(o);
        }
        JSObject result = new JSObject();
        result.put("devices", list);
        call.resolve(result);
    }

    private void startHost(PluginCall call) {
        closeAll();
        new Thread(() -> {
            BluetoothSocket s;
            BluetoothServerSocket mine = null;
            try {
                mine = adapter().listenUsingRfcommWithServiceRecord("MathApp", SERVICE);
                synchronized (this) {
                    server = mine;
                }
                s = mine.accept();
            } catch (IOException e) {
                call.reject("Attente arrêtée");
                return;
            } finally {
                closeQuietly(mine);
            }
            connected(s, call);
        }).start();
    }

    private void startJoin(PluginCall call) {
        final String id = call.getString("id", "");
        closeAll();
        new Thread(() -> {
            BluetoothSocket s = null;
            try {
                s = adapter().getRemoteDevice(id).createRfcommSocketToServiceRecord(SERVICE);
                synchronized (this) {
                    // Gardée dès maintenant : « Annuler » la ferme et arrête la connexion.
                    socket = s;
                }
                s.connect();
            } catch (IOException | IllegalArgumentException e) {
                closeQuietly(s);
                call.reject("Connexion impossible. L'autre téléphone a-t-il choisi « Créer la partie » ?");
                return;
            }
            connected(s, call);
        }).start();
    }

    /** Liaison établie : on prévient le jeu, puis on lit ligne par ligne jusqu'à la coupure. */
    private void connected(BluetoothSocket s, PluginCall call) {
        synchronized (this) {
            socket = s;
            server = null;
        }
        call.resolve();
        try (BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = in.readLine()) != null) {
                JSObject e = new JSObject();
                e.put("text", line);
                notifyListeners("message", e);
            }
        } catch (IOException e) {
            // Coupure : traitée juste après.
        }
        boolean wasOpen;
        synchronized (this) {
            wasOpen = socket == s;
            if (wasOpen) socket = null;
        }
        closeQuietly(s);
        if (wasOpen) notifyListeners("lost", new JSObject());
    }

    private synchronized void closeAll() {
        BluetoothSocket s = socket;
        BluetoothServerSocket w = server;
        socket = null;
        server = null;
        closeQuietly(s);
        closeQuietly(w);
    }

    private static void closeQuietly(java.io.Closeable c) {
        if (c == null) return;
        try {
            c.close();
        } catch (IOException e) {
            // Déjà fermée.
        }
    }
}
