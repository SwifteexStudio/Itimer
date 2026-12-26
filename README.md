# iTime Bluetooth Inspector

An Android BLE GATT inspection tool for investigating the iTime Elite smartwatch.

## Features

- Scan nearby Bluetooth Low Energy devices.
- Connect to a selected device and discover its GATT services.
- Inspect service, characteristic, and descriptor UUIDs.
- View characteristic properties such as READ, WRITE, NOTIFY, and INDICATE.
- Explicitly read characteristics that advertise the READ property.
- Export the inspection report as JSON using Android's document picker.

## Safety and scope

This app is intentionally read-only. It does not write characteristic values, send undocumented commands, flash firmware, or attempt to install applications on the watch. Discovering GATT services cannot by itself prove that a watch supports third-party apps. App installation requires a compatible runtime and an authorized installation mechanism provided by the watch firmware.

## Build

Every push to \`main\` triggers the Android APK workflow. You can also run it manually from the **Actions** tab using **Android APK**.

Download the generated \`iTime-Bluetooth-Inspector-debug\` artifact from a successful workflow run, then extract the APK and install it on your Android device.

## Requirements

- Android 8.0 (API 26) or newer
- Bluetooth Low Energy support
- Android 12+ requires Bluetooth Scan and Connect permissions at runtime
