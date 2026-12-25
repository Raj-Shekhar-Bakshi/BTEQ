package com.example.bteq.bluetooth;

/**
 * Snapshot of a Bluetooth audio device (paired or currently connected).
 */
public class BtAudioDevice {

    public final String mac;
    public final String name;
    public final boolean connected;
    public final String transport; // "A2DP", "BLE Audio", "SCO", "Hearing Aid", or "Paired"

    public BtAudioDevice(String mac, String name, boolean connected, String transport) {
        this.mac = mac;
        this.name = (name != null && !name.trim().isEmpty()) ? name.trim() : mac;
        this.connected = connected;
        this.transport = transport != null ? transport : "Paired";
    }
}