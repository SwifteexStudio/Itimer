package com.bloxywave.itimeinspector

import android.Manifest
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.ParcelUuid
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {
    private lateinit var root: LinearLayout
    private lateinit var statusView: TextView
    private lateinit var devicesContainer: LinearLayout
    private lateinit var detailsContainer: LinearLayout
    private var bluetoothAdapter: BluetoothAdapter? = null
    private var scanner: BluetoothLeScanner? = null
    private var gatt: BluetoothGatt? = null
    private var selectedDevice: BluetoothDevice? = null
    private val discoveredDevices = linkedMapOf<String, BluetoothDevice>()
    private val readValues = linkedMapOf<String, String>()
    private var isScanning = false

    companion object {
        private const val REQUEST_PERMISSIONS = 410
        private const val REQUEST_EXPORT = 411
        private const val SCAN_DURATION_MS = 12000L
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildInterface()
        val manager = getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        bluetoothAdapter = manager.adapter
        if (bluetoothAdapter == null) {
            setStatus("This device does not have a Bluetooth adapter.")
        } else {
            setStatus("Ready. Grant Bluetooth permissions, then scan.")
        }
    }

    private fun buildInterface() {
        val scroll = ScrollView(this)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(28))
            setBackgroundColor(0xFFF5F7FA.toInt())
        }
        scroll.addView(root)
        setContentView(scroll)

        val title = TextView(this).apply {
            text = "iTime Bluetooth Inspector"
            textSize = 23f
            setTextColor(0xFF142033.toInt())
            setPadding(0, 0, 0, dp(6))
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
        root.addView(title)
        root.addView(textView("Read-only BLE inspection for iTime Elite and other BLE devices.", 14f))

        statusView = textView("Initializing Bluetooth…", 14f).apply {
            setTextColor(0xFF1556A0.toInt())
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setBackgroundColor(0xFFE5EEF9.toInt())
        }
        root.addView(statusView, marginParams(top = 14, bottom = 10))

        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(actionButton("Scan") { beginScan() }, LinearLayout.LayoutParams(0, dp(48), 1f))
        actions.addView(actionButton("Disconnect") { disconnect() }, LinearLayout.LayoutParams(0, dp(48), 1f).apply {
            marginStart = dp(8)
        })
        root.addView(actions)

        root.addView(sectionTitle("Nearby BLE devices"))
        devicesContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(devicesContainer)

        root.addView(sectionTitle("GATT inspection"))
        val exportButton = actionButton("Export JSON report") { exportReport() }
        root.addView(exportButton, marginParams(bottom = 10))
        detailsContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(detailsContainer)
        addDetailsText("Connect to a device to discover its GATT services and characteristics.")
    }

    private fun sectionTitle(value: String): TextView = TextView(this).apply {
        text = value
        textSize = 18f
        setTextColor(0xFF142033.toInt())
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        setPadding(0, dp(22), 0, dp(8))
    }

    private fun textView(value: String, size: Float): TextView = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(0xFF344054.toInt())
    }

    private fun actionButton(label: String, action: () -> Unit): Button = Button(this).apply {
        text = label
        isAllCaps = false
        setOnClickListener { action() }
    }

    private fun addDetailsText(value: String) {
        detailsContainer.addView(textView(value, 13f).apply {
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setBackgroundColor(0xFFFFFFFF.toInt())
        }, marginParams(bottom = 8))
    }

    private fun marginParams(top: Int = 0, bottom: Int = 0): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            topMargin = dp(top)
            bottomMargin = dp(bottom)
        }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun setStatus(message: String) {
        statusView.text = message
    }

    private fun hasBluetoothPermissions(): Boolean {
        val required = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        return required.all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
    }

    private fun requestBluetoothPermissions() {
        val required = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        requestPermissions(required, REQUEST_PERMISSIONS)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_PERMISSIONS) {
            if (grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }) {
                beginScan()
            } else {
                setStatus("Bluetooth permissions were not granted. Scanning is unavailable.")
            }
        }
    }

    private fun beginScan() {
        if (!hasBluetoothPermissions()) {
            requestBluetoothPermissions()
            return
        }
        val adapter = bluetoothAdapter
        if (adapter == null || !adapter.isEnabled) {
            setStatus("Turn on Bluetooth, then tap Scan.")
            return
        }
        stopScan()
        discoveredDevices.clear()
        devicesContainer.removeAllViews()
        devicesContainer.addView(textView("Scanning for 12 seconds…", 13f))
        scanner = adapter.bluetoothLeScanner
        if (scanner == null) {
            setStatus("BLE scanning is unavailable on this device.")
            return
        }
        try {
            scanner?.startScan(scanCallback)
            isScanning = true
            setStatus("Scanning nearby BLE devices…")
            root.postDelayed({
                if (isScanning) {
                    stopScan()
                    setStatus("Scan complete. Found " + discoveredDevices.size + " device(s).")
                    renderDevices()
                }
            }, SCAN_DURATION_MS)
        } catch (error: SecurityException) {
            setStatus("Bluetooth scan permission is missing: " + error.message)
        } catch (error: Exception) {
            setStatus("Could not start scan: " + error.message)
        }
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val device = result.device ?: return
            val address = device.address ?: return
            discoveredDevices[address] = device
            runOnUiThread {
                setStatus("Scanning… " + discoveredDevices.size + " device(s) found.")
                renderDevices()
            }
        }

        override fun onScanFailed(errorCode: Int) {
            runOnUiThread {
                isScanning = false
                setStatus("BLE scan failed. Error code: " + errorCode)
            }
        }
    }

    private fun stopScan() {
        if (!isScanning) return
        try {
            scanner?.stopScan(scanCallback)
        } catch (_: SecurityException) {
        } catch (_: Exception) {
        }
        isScanning = false
    }

    private fun renderDevices() {
        devicesContainer.removeAllViews()
        if (discoveredDevices.isEmpty()) {
            devicesContainer.addView(textView("No devices found yet. Keep scanning or move closer to the watch.", 13f))
            return
        }
        discoveredDevices.values.forEach { device ->
            val name = try {
                device.name ?: "Unnamed BLE device"
            } catch (_: SecurityException) {
                "BLE device"
            }
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(8), dp(12), dp(8))
                setBackgroundColor(0xFFFFFFFF.toInt())
            }
            row.addView(textView(name, 15f).apply { typeface = android.graphics.Typeface.DEFAULT_BOLD })
            row.addView(textView(device.address ?: "Address unavailable", 12f))
            row.addView(actionButton("Connect") { connect(device) })
            devicesContainer.addView(row, marginParams(bottom = 8))
        }
    }

    private fun connect(device: BluetoothDevice) {
        if (!hasBluetoothPermissions()) {
            requestBluetoothPermissions()
            return
        }
        stopScan()
        closeGatt()
        selectedDevice = device
        readValues.clear()
        setStatus("Connecting to " + safeDeviceName(device) + "…")
        try {
            gatt = device.connectGatt(this, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
        } catch (error: SecurityException) {
            setStatus("Bluetooth connect permission is missing: " + error.message)
        } catch (error: Exception) {
            setStatus("Connection failed: " + error.message)
        }
    }

    private fun safeDeviceName(device: BluetoothDevice): String = try {
        device.name ?: device.address
    } catch (_: Exception) {
        "selected device"
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            runOnUiThread {
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    setStatus("GATT connection error: " + status)
                    return@runOnUiThread
                }
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    setStatus("Connected. Discovering GATT services…")
                    try {
                        g.discoverServices()
                    } catch (error: SecurityException) {
                        setStatus("Permission error while discovering services.")
                    }
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    setStatus("Disconnected.")
                    detailsContainer.removeAllViews()
                    addDetailsText("Device disconnected.")
                }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            runOnUiThread {
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    setStatus("Connected. Discovered " + g.services.size + " service(s).")
                    renderGattServices()
                } else {
                    setStatus("Service discovery failed. GATT status: " + status)
                }
            }
        }

        @Deprecated("Deprecated by Android in API 33")
        override fun onCharacteristicRead(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int
        ) {
            handleCharacteristicRead(characteristic, characteristic.value, status)
        }

        override fun onCharacteristicRead(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
            status: Int
        ) {
            handleCharacteristicRead(characteristic, value, status)
        }
    }

    private fun handleCharacteristicRead(
        characteristic: BluetoothGattCharacteristic,
        value: ByteArray?,
        status: Int
    ) {
        runOnUiThread {
            val key = characteristic.uuid.toString()
            if (status == BluetoothGatt.GATT_SUCCESS && value != null) {
                readValues[key] = bytesToHex(value) + " | " + String(value, Charsets.UTF_8)
                setStatus("Read complete: " + key)
            } else {
                readValues[key] = "Read failed. GATT status: " + status
                setStatus("Characteristic read failed: " + status)
            }
            renderGattServices()
        }
    }

    private fun renderGattServices() {
        detailsContainer.removeAllViews()
        val services = gatt?.services ?: emptyList()
        if (services.isEmpty()) {
            addDetailsText("No GATT services were reported by this device.")
            return
        }
        services.forEach { service ->
            val serviceBox = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(10), dp(12), dp(10))
                setBackgroundColor(0xFFFFFFFF.toInt())
            }
            serviceBox.addView(textView("SERVICE", 11f).apply {
                setTextColor(0xFF667085.toInt())
                typeface = android.graphics.Typeface.DEFAULT_BOLD
            })
            serviceBox.addView(textView(service.uuid.toString(), 14f).apply {
                typeface = android.graphics.Typeface.DEFAULT_BOLD
            })
            serviceBox.addView(textView("Type: " + if (service.type == android.bluetooth.BluetoothGattService.SERVICE_TYPE_PRIMARY) "Primary" else "Secondary", 12f))
            service.characteristics.forEach { characteristic ->
                val charBox = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(10), dp(8), dp(4), dp(8))
                    setBackgroundColor(0xFFF2F4F7.toInt())
                }
                charBox.addView(textView("CHARACTERISTIC", 10f).apply {
                    setTextColor(0xFF667085.toInt())
                    typeface = android.graphics.Typeface.DEFAULT_BOLD
                })
                charBox.addView(textView(characteristic.uuid.toString(), 13f).apply {
                    typeface = android.graphics.Typeface.DEFAULT_BOLD
                })
                charBox.addView(textView("Properties: " + propertyNames(characteristic.properties), 12f))
                characteristic.descriptors.forEach { descriptor ->
                    charBox.addView(textView("Descriptor: " + descriptor.uuid.toString(), 11f))
                }
                val value = readValues[characteristic.uuid.toString()]
                if (value != null) {
                    charBox.addView(textView("Value: " + value, 11f))
                }
                if ((characteristic.properties and BluetoothGattCharacteristic.PROPERTY_READ) != 0) {
                    charBox.addView(actionButton("Read characteristic") { readCharacteristic(characteristic) })
                }
                serviceBox.addView(charBox, marginParams(top = 6))
            }
            detailsContainer.addView(serviceBox, marginParams(bottom = 10))
        }
    }

    private fun propertyNames(properties: Int): String {
        val names = mutableListOf<String>()
        if (properties and BluetoothGattCharacteristic.PROPERTY_READ != 0) names.add("READ")
        if (properties and BluetoothGattCharacteristic.PROPERTY_WRITE != 0) names.add("WRITE")
        if (properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0) names.add("WRITE_NO_RESPONSE")
        if (properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0) names.add("NOTIFY")
        if (properties and BluetoothGattCharacteristic.PROPERTY_INDICATE != 0) names.add("INDICATE")
        if (properties and BluetoothGattCharacteristic.PROPERTY_SIGNED_WRITE != 0) names.add("SIGNED_WRITE")
        return if (names.isEmpty()) "None reported" else names.joinToString(", ")
    }

    private fun readCharacteristic(characteristic: BluetoothGattCharacteristic) {
        val activeGatt = gatt ?: return
        if (!hasBluetoothPermissions()) {
            requestBluetoothPermissions()
            return
        }
        try {
            val started = activeGatt.readCharacteristic(characteristic)
            setStatus(if (started) "Reading " + characteristic.uuid + "…" else "Could not start characteristic read.")
        } catch (error: SecurityException) {
            setStatus("Bluetooth permission error while reading.")
        }
    }

    private fun bytesToHex(bytes: ByteArray): String =
        bytes.joinToString(" ") { String.format(Locale.US, "%02X", it.toInt() and 0xFF) }

    private fun buildReport(): JSONObject {
        val report = JSONObject()
        report.put("app", "iTime Bluetooth Inspector")
        report.put("generatedAt", SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US).format(Date()))
        val device = selectedDevice
        report.put("deviceName", if (device == null) JSONObject.NULL else safeDeviceName(device))
        report.put("deviceAddress", device?.address ?: JSONObject.NULL)
        val serviceArray = JSONArray()
        (gatt?.services ?: emptyList()).forEach { service ->
            val serviceJson = JSONObject()
            serviceJson.put("uuid", service.uuid.toString())
            serviceJson.put("type", if (service.type == android.bluetooth.BluetoothGattService.SERVICE_TYPE_PRIMARY) "primary" else "secondary")
            val characteristics = JSONArray()
            service.characteristics.forEach { characteristic ->
                val charJson = JSONObject()
                charJson.put("uuid", characteristic.uuid.toString())
                charJson.put("properties", propertyNames(characteristic.properties))
                val descriptors = JSONArray()
                characteristic.descriptors.forEach { descriptor ->
                    descriptors.put(descriptor.uuid.toString())
                }
                charJson.put("descriptors", descriptors)
                val value = readValues[characteristic.uuid.toString()]
                if (value != null) charJson.put("readValue", value)
                characteristics.put(charJson)
            }
            serviceJson.put("characteristics", characteristics)
            serviceArray.put(serviceJson)
        }
        report.put("services", serviceArray)
        report.put("readOnly", true)
        report.put("note", "The app does not write characteristics or install firmware/apps.")
        return report
    }

    private fun exportReport() {
        if (selectedDevice == null || gatt == null) {
            Toast.makeText(this, "Connect to a device before exporting.", Toast.LENGTH_SHORT).show()
            return
        }
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/json"
            putExtra(Intent.EXTRA_TITLE, "itime-gatt-report.json")
        }
        startActivityForResult(intent, REQUEST_EXPORT)
    }

    @Deprecated("Deprecated by Android")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_EXPORT && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            try {
                contentResolver.openOutputStream(uri)?.bufferedWriter()?.use {
                    it.write(buildReport().toString(2))
                }
                Toast.makeText(this, "JSON report exported.", Toast.LENGTH_LONG).show()
            } catch (error: Exception) {
                Toast.makeText(this, "Export failed: " + error.message, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun disconnect() {
        stopScan()
        closeGatt()
        selectedDevice = null
        readValues.clear()
        detailsContainer.removeAllViews()
        addDetailsText("Disconnected. Select a device and connect to inspect it.")
        setStatus("Disconnected.")
    }

    private fun closeGatt() {
        try {
            gatt?.disconnect()
            gatt?.close()
        } catch (_: Exception) {
        }
        gatt = null
    }

    override fun onDestroy() {
        stopScan()
        closeGatt()
        super.onDestroy()
    }
}
