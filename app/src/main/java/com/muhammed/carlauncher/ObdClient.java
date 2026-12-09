package com.muhammed.carlauncher;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.UUID;

/**
 * Minimal ELM327 (OBD-II) client over classic Bluetooth.
 * Reads RPM, speed, coolant temperature, fuel level, battery voltage and the check-engine light.
 * The adapter must already be paired in the head unit's Bluetooth settings.
 * All callbacks come from a background thread.
 */
class ObdClient {

    interface Callback {
        void onStatus(String text);

        /** -1 means "not available" for the int values, -1f for volts. */
        void onData(int rpm, int speed, int coolant, int fuel, float volts, boolean mil, int dtcCount);

        void onCodes(String codes);
    }

    /** Latest value of every PID the car answered, plus the PIDs it says it supports. */
    final java.util.Map<Integer, String> readings = new java.util.concurrent.ConcurrentHashMap<Integer, String>();
    final java.util.Set<Integer> supported =
            java.util.Collections.newSetFromMap(new java.util.concurrent.ConcurrentHashMap<Integer, Boolean>());
    volatile float volts = -1f;
    private int next = 0;

    private static final UUID SPP = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");

    private final Callback cb;
    private volatile boolean running = false;
    private Thread thread;
    private BluetoothSocket socket;
    private java.net.Socket wifi;
    private InputStream in;
    private OutputStream out;
    private String lastCodes = "";
    private final String preferred;
    private boolean can = false;

    ObdClient(Callback cb, String preferredAddress) {
        this.cb = cb;
        this.preferred = preferredAddress;
    }

    Callback callback() {
        return cb;
    }

    boolean isRunning() {
        return running;
    }

    void start() {
        if (running) return;
        running = true;
        thread = new Thread(new Runnable() {
            public void run() {
                loop();
            }
        }, "obd");
        thread.setDaemon(true);
        thread.start();
    }

    void stop() {
        running = false;
        closeQuiet();
    }

    private void loop() {
        while (running) {
            try {
                connectAndPoll();
            } catch (Exception e) {
                String m = e.getMessage();
                cb.onStatus("OBD: " + (m == null ? "connection lost" : m));
            }
            closeQuiet();
            sleep(5000);
        }
        cb.onStatus("OBD: off");
    }

    private void connectAndPoll() throws Exception {
        if (preferred != null && preferred.startsWith("wifi:")) { // WiFi ELM327: plain TCP, no Bluetooth needed
            connectWifi(preferred.substring(5));
            runSession();
            return;
        }
        BluetoothAdapter ad = BluetoothAdapter.getDefaultAdapter();
        if (ad != null && !ad.isEnabled()) { // switch it on by ourselves and wait for it
            cb.onStatus("OBD: turning Bluetooth on...");
            try { ad.enable(); } catch (Exception ignored) { }
            for (int i = 0; i < 20 && !ad.isEnabled(); i++) sleep(500);
            if (ad.isEnabled()) sleep(1000);
        }
        if (ad == null || !ad.isEnabled()) {
            cb.onStatus("OBD: Bluetooth is off");
            return;
        }
        BluetoothDevice dev = null;
        for (BluetoothDevice d : ad.getBondedDevices()) {
            if (d.getAddress().equals(preferred)) {
                dev = d;
                break;
            }
        }
        if (dev == null && preferred != null && preferred.length() > 0) {
            try { // chosen from the scan list but not paired: try to reach it directly
                dev = ad.getRemoteDevice(preferred);
            } catch (Exception ignored) {
            }
        }
        for (BluetoothDevice d : ad.getBondedDevices()) {
            if (dev != null) break;
            String n = d.getName() == null ? "" : d.getName().toUpperCase();
            if (n.contains("OBD") || n.contains("ELM") || n.contains("VLINK") || n.contains("V-LINK")
                    || n.contains("VGATE") || n.contains("KONNWEI") || n.contains("ICAR") || n.contains("SCAN")) {
                dev = d;
                break;
            }
        }
        if (dev == null) { // unknown name: take a paired device that is not a phone or audio device
            for (BluetoothDevice d : ad.getBondedDevices()) {
                int major = d.getBluetoothClass() == null ? 0x1F00 : d.getBluetoothClass().getMajorDeviceClass();
                if (major == 0x0200 || major == 0x0400 || major == 0x0100 || major == 0x0500) continue;
                dev = d;
                break;
            }
        }
        if (dev == null) {
            cb.onStatus("OBD: pair the adapter in Bluetooth settings");
            return;
        }
        cb.onStatus("OBD: connecting...");
        ad.cancelDiscovery();
        socket = openSocket(dev);
        in = socket.getInputStream();
        out = socket.getOutputStream();
        runSession();
    }

    /** ELM327 WiFi adapters are a TCP server (usually 192.168.0.10 port 35000) on their own WiFi network. */
    private void connectWifi(String hostPort) throws Exception {
        String host = hostPort;
        int port = 35000;
        int c = hostPort.lastIndexOf(':');
        if (c > 0) {
            host = hostPort.substring(0, c);
            port = Integer.parseInt(hostPort.substring(c + 1));
        }
        cb.onStatus("OBD: WiFi " + host + ":" + port + " ...");
        java.net.Socket s = new java.net.Socket();
        try {
            s.connect(new java.net.InetSocketAddress(host, port), 6000);
        } catch (Exception e) {
            try { s.close(); } catch (Exception ignored) { }
            throw new IOException("WiFi: cannot reach " + host + ":" + port
                    + " - is the unit connected to the adapter's WiFi network?");
        }
        s.setTcpNoDelay(true);
        wifi = s;
        in = s.getInputStream();
        out = s.getOutputStream();
    }

    private void runSession() throws Exception {
        cmd("ATZ");
        cmd("ATE0");
        cmd("ATL0");
        cmd("ATS0");
        cmd("ATH0");
        cmd("ATSP0");
        supported.clear();
        readings.clear();
        Obd.supported(cmd("0100"), 0x00, supported); // first request makes the adapter find the car's protocol
        if (supported.contains(0x20)) Obd.supported(cmd("0120"), 0x20, supported);
        if (supported.contains(0x40)) Obd.supported(cmd("0140"), 0x40, supported);
        can = cmd("ATDPN").replace("A", "").matches("[6-9]");
        cb.onStatus("OBD: connected");

        int fails = 0;
        int round = 0;
        boolean prevMil = false;
        while (running) {
            int[] rpm = pid("01", "0C");
            int[] spd = pid("01", "0D");
            int[] cool = pid("01", "05");
            int[] fuel = pid("01", "2F");
            int[] mil = pid("01", "01");

            if (rpm == null && spd == null && cool == null) {
                fails++;
                if (fails >= 5) throw new IOException("no data (is the engine on?)");
            } else {
                fails = 0;
            }

            int rpmV = (rpm != null && rpm.length >= 2) ? (rpm[0] * 256 + rpm[1]) / 4 : -1;
            int spdV = (spd != null && spd.length >= 1) ? spd[0] : -1;
            int coolV = (cool != null && cool.length >= 1) ? cool[0] - 40 : -1000;
            if (coolV == -1000) coolV = -1;
            int fuelV = (fuel != null && fuel.length >= 1) ? fuel[0] * 100 / 255 : -1;
            float voltV = -1f; // read from the adapter itself: older cars have no voltage value
            try {
                voltV = Float.parseFloat(cmd("ATRV").replace("V", ""));
            } catch (NumberFormatException ignored) {
            }
            boolean milOn = false;
            int dtc = 0;
            if (mil != null && mil.length >= 1) {
                milOn = (mil[0] & 0x80) != 0;
                dtc = mil[0] & 0x7F;
            }
            volts = voltV;
            // two more values per round, so the main ones stay fresh
            for (int tries = 0, got = 0; tries < Obd.EXTRA.length && got < 2; tries++) {
                int p = Obd.EXTRA[next++ % Obd.EXTRA.length];
                if (!supported.contains(p)) continue;
                String v = Obd.value(p, pid("01", String.format("%02X", p)));
                if (v != null) readings.put(p, v);
                got++;
            }
            cb.onData(rpmV, spdV, coolV, fuelV, voltV, milOn, dtc);

            if (milOn && (!prevMil || round % 30 == 0)) {
                readCodes();
            }
            if (!milOn) lastCodes = "";
            prevMil = milOn;
            round++;
            sleep(1500);
        }
    }

    /** Tries four ways of opening the Bluetooth link; cheap ELM327 clones often only accept the last two. */
    private BluetoothSocket openSocket(BluetoothDevice dev) throws Exception {
        String last = "";
        boolean paired = dev.getBondState() == BluetoothDevice.BOND_BONDED;
        for (int step = 0; step < 4 && running; step++) {
            int mode = paired ? step : new int[]{1, 3, 2, 0}[step];
            BluetoothSocket s = null;
            try {
                if (mode == 0) {
                    s = dev.createRfcommSocketToServiceRecord(SPP);
                } else if (mode == 1) {
                    s = dev.createInsecureRfcommSocketToServiceRecord(SPP);
                } else if (mode == 2) {
                    s = (BluetoothSocket) dev.getClass().getMethod("createRfcommSocket", int.class).invoke(dev, 1);
                } else {
                    s = (BluetoothSocket) dev.getClass().getMethod("createInsecureRfcommSocket", int.class).invoke(dev, 1);
                }
                cb.onStatus("OBD: connecting " + (step + 1) + "/4...");
                s.connect();
                return s;
            } catch (Exception e) {
                last = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                try {
                    if (s != null) s.close();
                } catch (Exception ignored) {
                }
                sleep(800);
            }
        }
        throw new IOException("cannot connect (" + last + "). Adapter plugged in? Ignition on? Not connected to a phone?");
    }

    private void readCodes() {
        try {
            String codes = android.text.TextUtils.join(", ", Obd.codes(cmd("03"), can));
            if (codes.length() > 0 && !codes.equals(lastCodes)) {
                lastCodes = codes;
                cb.onCodes(codes);
            }
        } catch (Exception ignored) {
        }
    }

    /** Sends a request like ("01","0C") and returns the data bytes after "41 0C", or null. */
    private int[] pid(String mode, String pid) throws IOException {
        String r = cmd(mode + pid);
        String key = "4" + mode.substring(1) + pid;
        int i = r.indexOf(key);
        if (i < 0) return null;
        String d = r.substring(i + key.length()).replaceAll("[^0-9A-F]", "");
        int n = d.length() / 2;
        if (n == 0) return null;
        int[] vals = new int[Math.min(n, 4)];
        for (int k = 0; k < vals.length; k++) {
            vals[k] = Integer.parseInt(d.substring(k * 2, k * 2 + 2), 16);
        }
        return vals;
    }

    private String cmd(String c) throws IOException {
        while (in.available() > 0) in.read(); // drop leftovers of a late reply
        out.write((c + "\r").getBytes());
        out.flush();
        StringBuilder sb = new StringBuilder();
        long end = System.currentTimeMillis() + (c.equals("0100") || c.equals("ATZ") ? 12000 : 3000);
        while (System.currentTimeMillis() < end && running) {
            if (in.available() > 0) {
                int b = in.read();
                if (b < 0) throw new IOException("adapter closed");
                if (b == '>') break;
                sb.append((char) b);
            } else {
                sleep(15);
            }
        }
        // keep line breaks only where they matter (fault codes)
        String reply = sb.toString().replace(" ", "").toUpperCase();
        return c.equals("03") ? reply : reply.replace("\r", "").replace("\n", "");
    }

    private void closeQuiet() {
        try {
            if (socket != null) socket.close();
        } catch (Exception ignored) {
        }
        socket = null;
        try {
            if (wifi != null) wifi.close();
        } catch (Exception ignored) {
        }
        wifi = null;
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
        }
    }
}
