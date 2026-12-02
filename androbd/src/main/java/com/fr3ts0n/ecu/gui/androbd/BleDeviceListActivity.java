package com.fr3ts0n.ecu.gui.androbd;

import android.annotation.SuppressLint;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanResult;
import android.os.Build;
import android.os.Bundle;

import androidx.annotation.RequiresApi;

import java.util.List;

@RequiresApi (api = Build.VERSION_CODES.LOLLIPOP)
public class BleDeviceListActivity
    extends BtDeviceListActivity
{
    private BluetoothLeScanner leScanner;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mEmptyStateView.setText(R.string.no_ble_devices_found);
    }

    @SuppressLint("InlinedApi")
    @Override
    protected void startDeviceScan() {
        // the permissions are requested when the list opens; the scan starts once they are granted
        if (!hasScanPermissions() || mBtAdapter == null || !mBtAdapter.isEnabled()) {
            return;
        }
        leScanner = mBtAdapter.getBluetoothLeScanner();
        if (leScanner != null) {
            leScanner.startScan(scanCallback);
        }
    }

    @SuppressLint("MissingPermission") // permission is checked before
    protected void stopDeviceScan() {
        if (leScanner != null && hasScanPermissions()) {
            try {
                leScanner.stopScan(scanCallback);
            } catch (SecurityException | IllegalStateException e) {
                log.warning("stopScan: " + e);
            }
        }
    }

    final ScanCallback scanCallback = new ScanCallback() {
        @Override
        public void onScanResult(int callbackType, ScanResult result) {
            log.fine("BLE: " + result.toString());
            addDevice(result.getDevice());
        }
        @Override
        public void onScanFailed(int errorCode) {
            log.severe("BLE scan failed with error code: " + errorCode);
        }

        public void onBatchScanResults(List<ScanResult> results) {
            log.fine("BLE: " + results.toString());
            for (ScanResult result : results) {
                addDevice(result.getDevice());
            }
        }
    };
}
