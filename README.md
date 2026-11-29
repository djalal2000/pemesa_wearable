# PEMESA

**PEMESA** (*Pénibilité Métier Santé*) is a research application for collecting and annotating wearable sensor data to study work-related strain among healthcare professionals.

## Project Structure

```text
PEMESA/
├── app/          # Android mobile application
├── wear/         # Wear OS application
├── shared/       # Common protocol, tests and launcher resources
└── README.md
```

## Table of Contents

- [Overview](#overview)
- [Installation](#installation)
  - [Preparing the Device](#preparing-the-device)
  - [Wireless Debugging](#wireless-debugging)
- [Features](#features)
  - [Mobile Application](#mobile-application)
  - [Wear OS Application](#wear-os-application)
    - [Motion Sensors](#motion-sensors)
    - [Environmental Sensors](#environmental-sensors)
    - [Physiological Sensors](#physiological-sensors)
- [Sampling Frequency](#sampling-frequency)
- [Data Transmission](#data-transmission)
- [Best Practices](#best-practices)
- [Support](#support)
- [License](#license)

## Overview

PEMESA supports the collection of inertial, physiological, and environmental data, real-time activity annotation, and subjective fatigue assessment.

- **Android Mobile App:** participant identification, smartwatch association, acquisition control, activity annotation, and configuration.
- **Wear OS App:** sensor acquisition, timestamping, buffering, and direct transmission to InfluxDB over HTTPS.

## Installation

### Preparing the Device

Requirements: an Android smartphone, a Wear OS smartwatch, and an InfluxDB server accessible over HTTPS.

To build from source, open the project in Android Studio with JDK 17 and Android SDK 36, or run:

```sh
./gradlew :app:assembleDebug :wear:assembleDebug
```

On Windows, use `gradlew.bat` instead of `./gradlew`.

Install the mobile APK on the phone. To install the watch APK through ADB, enable developer options on the watch by tapping its build number seven times.

### Wireless Debugging

Connect the computer and smartwatch to the same trusted Wi-Fi network.

1. Enable **Wireless debugging** in the watch developer options.
2. Select **Pair device with pairing code** and note the IP address and pairing port.
3. Open a terminal with Android SDK platform-tools available and run:

```sh
adb pair <IP>:<PAIRING_PORT>
adb connect <IP>:<DEBUG_PORT>
adb devices
adb install -r <WATCH_APK_PATH>
```

The pairing port and debugging port may differ. Enter the temporary pairing code when prompted. Disable wireless debugging after installation.

Open PEMESA on both devices, grant the required sensor permissions on the watch, and associate it through **Settings > Smartwatch management**.

## Features

### Mobile Application

- Remote control of acquisition: Start, Pause, Resume, and Stop.
- Real-time activity annotation and fatigue assessment (0–5).
- Smartwatch association, sensor selection, and acquisition settings. All signals are disabled by default on a fresh installation; Enable all selects available signals, and Disable all clears the selection. Save confirms the settings on the watch. Start requires at least one selected signal. Existing saved selections are retained.
- InfluxDB configuration, connection monitoring, and technical diagnostics.
- Collection history with per-session reports, CSV export, and local deletion.
- English and French interfaces.

#### Main Interfaces

- **Home Screen:** enter the participant identifier and select the profession.
- **Control Screen:** control acquisition, annotate activities, and update fatigue ratings.
- **Settings:** manage watches, server credentials, sensors, acquisition, activity labels, and diagnostics.

### Wear OS Application

- Executes confirmed acquisition commands from the associated phone.
- Collects selected sensor signals and annotates inertial samples at acquisition time.
- Buffers pending measurements in RAM and retries transient transmission failures.
- Monitors device thermal status.
- A foreground service continues acquisition and receives commands with the watch screen off, including while idle. The watch display stays awake while PEMESA is visible; in the background the screen can sleep normally. There is no automatic idle shutdown. Use Quit PEMESA to close the service when no collection, pending transmission or unverified Stop prevents it. The operating system may still terminate the service.

#### Motion Sensors

| Android sensor | InfluxDB fields |
| --- | --- |
| `TYPE_ACCELEROMETER` | `acceX`, `acceY`, `acceZ` |
| `TYPE_GYROSCOPE` | `gyroX`, `gyroY`, `gyroZ` |
| `TYPE_GRAVITY` | `gravityX`, `gravityY`, `gravityZ` |
| `TYPE_LINEAR_ACCELERATION` | `linAccX`, `linAccY`, `linAccZ` |
| `TYPE_ROTATION_VECTOR` | `rotX`, `rotY`, `rotZ`, `rotW` |
| `TYPE_MAGNETIC_FIELD` (optional) | `magX`, `magY`, `magZ` |
| `TYPE_STEP_COUNTER` | `steps` |

#### Environmental Sensors

| Android sensor | InfluxDB fields |
| --- | --- |
| `TYPE_LIGHT` | `lux` |
| `TYPE_PRESSURE` | `hPa` |

#### Physiological Sensors

| Android sensor | InfluxDB fields |
| --- | --- |
| `TYPE_HEART_RATE` | `bpm` |

Subjective fatigue is entered manually on the phone and recorded separately as `fatigue_level`.

## Sampling Frequency

- Inertial sampling targets: 25, 50, or 100 Hz (default: 50 Hz).
- Activity transmission intervals: 5, 10, or 20 seconds (default: 10 seconds).
- Heart rate, steps, light, and pressure are event-driven; heart rate and light are recorded on changes.
- Fatigue is recorded at session start and on changes when enabled.

Effective sampling rates depend on sensor availability, device capabilities, and operating conditions.

## Data Transmission

The watch sends measurements directly to InfluxDB over HTTPS.

### InfluxDB Configuration

In **Settings > InfluxDB**, enter the HTTPS server URL, organization, activity bucket, wearable bucket, and API write token. Select **Save**. The button turns green once the selected watch confirms the configuration. Use Save separately in InfluxDB, Sensors and Acquisition, even when the defaults are unchanged. Each section turns green only after its own successful Save; changing a section invalidates only its own confirmation. InfluxDB must be configured first. All three sections must be confirmed before Start. Configuration is confirmed only by an explicit Save; Start checks the confirmed revision and the watch validates its stored version and digest, without transferring settings again. After updating from an older version, press Save in each of the three sections to establish separate confirmation receipts. To check server access before recording, open **Settings > Diagnostics > Analyze application**.

| Default bucket | Measurements |
| --- | --- |
| `activity` | `inertial_data`, `activity` |
| `wearable` | `heart_rate`, `steps`, `light`, `pressure`, `fatigue_level` |

Inertial samples retain their acquisition timestamp, activity label, participant identifier, session identifier, watch identifier, and sequence number.

**Private Windows test build:** from the project root, run `powershell -NoProfile -ExecutionPolicy Bypass -File .\build-private-apks.ps1`. Enter the server URL, organization and a dedicated write-only token (masked input). The script builds both debug APKs locally and copies them into the ignored `build/private-apks/` directory. The activity and wearable buckets default to `activity` and `wearable`. The script does not upload artifacts or commit credentials. Existing saved server settings are not overwritten by the prefilled defaults. Use Edit configuration if necessary. Install both APKs from the same build, open PEMESA on the watch and press Save in InfluxDB. Do not publish the private APKs or build outputs.

The active API token is encrypted using Android Keystore-backed encryption. To prefill the InfluxDB form for a controlled internal build, add these values to the ignored root `local.properties` (or set the same environment variables before compiling):

```properties
PEMESA_INFLUX_URL=https://your-server
PEMESA_INFLUX_ORG=your-organization
PEMESA_INFLUX_TOKEN=your-write-only-token
```

The default is restricted to the configured HTTPS URL and organization. Save the form once to confirm the settings. The default build prefills the institutional URL and organization, with buckets `activity` and `wearable`. The API token is never included in the public build; enter it manually or supply it locally for a private build. Existing saved server settings remain unchanged. Never commit real tokens. A token included in an APK is extractable even if masked in the UI; use this option only for controlled internal APK distribution with a dedicated, restricted write token. Public APKs should omit it and use separate credentials or a backend.

### Watch detection

Connect the Wear OS watch to Android normally and open PEMESA on both devices. PEMESA automatically lists connected Wear OS devices and selects the single responding watch, if there is only one. With multiple responding watches, choose the recording watch in **Settings > Smartwatch management**. No PEMESA pairing code is required. Selection stays locked until Stop is confirmed for the recording watch. Update both APKs together.

### Connection Interruptions

The watch can continue an active recording if the phone disconnects while the watch application remains running. The last confirmed activity label is retained until a new annotation is received.

During Internet outages, pending measurements are buffered in RAM. The activity queue holds up to 32 waiting batches, and the wearable queue is limited to 2,048 pending records. Each in-flight batch has a five-minute retry budget. Data may be lost if buffers fill, retries fail, or the watch process stops.

Stop confirms acquisition has ended and partial batches have been queued, not that all measurements have reached InfluxDB. No raw measurement data are permanently stored by the application on the watch. The phone saves verified session reports in Settings > History & cache. Refresh pending reports when the watch is available, export individual or all reports as CSV, or delete reports locally without affecting InfluxDB.

## Best Practices

- Open PEMESA on the watch once before use. The foreground service is intended to stay available in the background, both before and during a collection. Do not force-stop the app. If the operating system terminates the service, reopen PEMESA; an interrupted recording is not automatically restarted.
- Check sensor permissions, battery level, connectivity, and watch configuration before each session.
- Position the watch correctly on the participant's wrist.
- Validate sampling rates, annotation timing, transmission integrity, battery endurance, and thermal behavior on the target devices.
- Record the software revision and acquisition configuration for reproducibility.
- Keep API tokens and participant identifiers out of public materials.

Run the available JVM unit tests for both modules:

```sh
./gradlew :app:testDebugUnitTest :wear:testDebugUnitTest
```

## Support

Development team: djalal.bouchekif@irit.fr

## License

Apache License, Version 2.0. See [LICENSE](LICENSE).
