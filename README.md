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
- Collection history with per-session reports, TXT export, and local deletion. New reports include participant ID, selected and activated signals, target frequency, batch interval, timer samples and transmission counts. Older reports show unavailable fields as not recorded.
- English and French interfaces.

#### Main Interfaces

- **Home Screen:** enter the participant identifier and select the profession. Pull down to refresh the watch connection and saved confirmation status without clearing the form. Clear form resets the participant identifier and profession.
- **Control Screen:** control acquisition, annotate activities, and update fatigue ratings. Pull down from the top to check connectivity, battery, write status and the watch configuration revision without modifying the collection.
- **Settings:** manage watches, server credentials, sensors, acquisition, activity labels, and diagnostics.

### Wear OS Application

- Executes confirmed acquisition commands from the associated phone.
- Collects selected sensor signals and annotates inertial samples at acquisition time.
- Buffers pending measurements in RAM and retries transient transmission failures.
- Monitors device thermal status.
- A foreground service continues acquisition and receives commands with the watch screen off, including while idle. The circular collection clock surrounds the watch screen, completes one revolution per active hour and shows elapsed time (excluding pauses) in hours, minutes and seconds. It updates at most once per changed second or state, respects the system screen timeout, and stops graphical updates when the Activity is not resumed. There is no automatic idle shutdown. Use Quit PEMESA to close the service when no collection, pending transmission or unverified Stop prevents it. The operating system may still terminate the service.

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

In **Settings > InfluxDB**, enter the HTTPS server URL, organization, activity bucket, wearable bucket, and API write token. Select **Save**. The button turns green only after the selected watch confirms the stored revision and receives HTTP 204 responses to authenticated empty-body write requests using the configured URL, organization, token and both InfluxDB buckets. No measurement points are inserted. Incorrect URLs, organizations, credentials, denied permissions, missing buckets and network failures leave InfluxDB unconfirmed. Start repeats the check before starting sensors. Older server confirmations must be renewed. Invalid or suspect fields show a short inline error below the field; ambiguous authorization errors identify the fields to check without claiming a unique cause. Use Save separately in InfluxDB, Sensors and Acquisition, even when the defaults are unchanged. Each section turns green only after its own successful Save; changing a section invalidates only its own confirmation. InfluxDB must be configured first. All three sections must be confirmed before Start. Configuration is confirmed only by an explicit Save; Start checks the confirmed revision and the watch validates its stored version and digest, without transferring settings again. After updating from an older version, press Save in each of the three sections to establish separate confirmation receipts. Restore defaults fills the server form with the compiled defaults; press Save to confirm them. To check server access before recording, open **Settings > Diagnostics**.

| Default bucket | Measurements |
| --- | --- |
| `activity` | `inertial_data`, `activity` |
| `wearable` | `heart_rate`, `steps`, `light`, `pressure`, `fatigue_level` |

Inertial samples retain their acquisition timestamp, activity label, participant identifier, session identifier, watch identifier, and sequence number.

**Experimental build:** the phone APK prefills the institutional HTTPS server, organization, API token and default buckets (`activity` and `wearable`). No extra build script or environment variables are required. Build both modules with Android Studio or run `gradlew.bat :app:assembleDebug :wear:assembleDebug` on Windows. Install both APKs from the same build and confirm InfluxDB, Sensors and Acquisition separately. Existing saved server settings are not overwritten by the defaults. The API token remains prefilled after Save and when reopening the settings; it is masked by default and can be revealed with the eye icon. Only the active encrypted token is restored; it is not copied to a different destination.

The active API token is encrypted using Android Keystore-backed encryption once saved on the phone. The compiled default token is extractable from the APK and visible in the public repository. Use only a restricted experimental write token and avoid distributing APKs with production credentials.

### Watch detection

Connect the Wear OS watch to Android normally and open PEMESA on both devices. PEMESA automatically lists connected Wear OS devices and selects the single responding watch, if there is only one. With multiple responding watches, choose the recording watch in **Settings > Smartwatch management**. No PEMESA pairing code is required. Selection stays locked until Stop is confirmed for the recording watch. Update both APKs together.

### Connection Interruptions

The watch can continue an active recording if the phone disconnects while the watch application remains running. The last confirmed activity label is retained until a new annotation is received. After reconnection, the phone automatically reads the current acquisition state, active elapsed time, activity, fatigue and write status. It resumes control only if the original session, watch and participant match. A pending Stop retains priority; unknown sessions still require a verified Stop.

Fatigue ratings are queued immediately when the slider is released and the watch receives a changed value, without waiting for the wearable batching timer. The same FIFO writer and retry policy apply; an existing pending write may still delay delivery.

During Internet outages, pending measurements are buffered in RAM. The activity queue holds up to 32 waiting batches, and the wearable queue is limited to 2,048 pending records. Each in-flight batch has a five-minute retry budget. Data may be lost if buffers fill, retries fail, or the watch process stops.

Stop confirms acquisition has ended and partial batches have been queued, not that all measurements have reached InfluxDB. No raw measurement data are permanently stored by the application on the watch. The phone saves verified session reports in Settings > History. Pending reports refresh when the watch is available. Select one or more reports (or Select all), then download the selection in a single UTF-8 TXT file or delete the selected local reports without affecting InfluxDB. Diagnostics runs automatically and offers Refresh and Copy report, with actionable recommendations instead of a technical journal. The internal bounded event buffer remains available for development.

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

