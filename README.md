# Any Control

<p align="center">
  <strong>Android app and Home Assistant slicer service for the Anycubic Kobra X</strong><br>
  Prepare 3D models, slice them locally with OrcaSlicer and manage supported printer workflows through Home Assistant.
</p>

<p align="center">
  <a href="README.fr.md">Français</a> · <strong>English</strong>
</p>

<p align="center">
  <img src="https://img.shields.io/badge/platform-Android-3DDC84?logo=android&logoColor=white" alt="Android">
  <img src="https://img.shields.io/badge/Home%20Assistant-OS-41BDF5?logo=homeassistant&logoColor=white" alt="Home Assistant OS">
  <img src="https://img.shields.io/badge/slicer-OrcaSlicer-orange" alt="OrcaSlicer">
  <img src="https://img.shields.io/badge/license-PolyForm%20Noncommercial-blue" alt="PolyForm Noncommercial">
</p>

[![Add the repository to Home Assistant](https://my.home-assistant.io/badges/supervisor_add_addon_repository.svg)](https://my.home-assistant.io/redirect/supervisor_add_addon_repository/?repository_url=https%3A%2F%2Fgithub.com%2Fmylan52%2FKobraXRemote)

> **Current scope:** the slicer service can import STL/3MF models, slice them with OrcaSlicer and provide the resulting G-code for download. The Android app can send an already-sliced G-code file through the OctoPrint API exposed by the Anycubic Home Assistant integration, after explicit confirmation. The slicer add-on does **not** control the printer through Anycubic's direct LAN protocol.

## Contents

1. [Overview](#overview)
2. [Architecture](#architecture)
3. [Features](#features)
4. [Requirements](#requirements)
5. [Installation](#installation)
6. [Configuration and security](#configuration-and-security)
7. [Model preparation](#model-preparation)
8. [Printer workflow and safety](#printer-workflow-and-safety)
9. [Android builds and signing](#android-builds-and-signing)
10. [Tests and limitations](#tests-and-limitations)
11. [Interface preview](#interface-preview)
12. [Repository layout](#repository-layout)
13. [License](#license)

---

## Overview

**Any Control** combines an Android application with a Home Assistant OS add-on. The add-on runs OrcaSlicer locally (including official Anycubic profiles) so that model preparation and slicing can be performed on a Raspberry Pi or another supported Home Assistant OS host.

The repository contains the Android application and the `kobra_slicer/` add-on. The add-on's installation guide, configuration options and API reference are documented in [kobra_slicer/README.md](kobra_slicer/README.md).

## Architecture

| Component | Role |
|---|---|
| Android application | Home Assistant connection, printer profiles, model preparation, slicer interface, local library, G-code preview and supported printer workflows. |
| Home Assistant OS add-on (`kobra_slicer/`) | Private HTTP API on TCP port `8098`, OrcaSlicer 2.5.4 and Anycubic profiles, including the Kobra X 0.4 mm nozzle profile. |
| Home Assistant integration | Provides the supported OctoPrint-compatible upload route used by the app when the user confirms a G-code transfer. |
| Private network | The slicer API is intended for a trusted local network or Tailscale. Do not expose port `8098 directly to the Internet. |

## Features

### Android application

- Connects to Home Assistant and the configured slicer service.
- Supports up to 12 encrypted connection profiles for multiple printers and slicer instances.
- Imports STL and 3MF models into a private local library with search, filters, thumbnails and history.
- Provides model inspection, measurements, mesh statistics and preparation tools.
- Offers uniform or per-axis scaling, millimetre dimensions, rotations, XYZ offsets, mirroring, duplication, face placement and flattening.
- Provides planar cutting, support painting, insert holes and text embossing/engraving, subject to the limitations below.
- Offers slicer settings for quality, filament, temperatures, layer height, infill, walls, top/bottom layers and supports.
- Displays slicing jobs, statistics and multi-plate G-code outputs.
- Provides a passive G-code viewer with layer navigation, simulation and separate support display.
- Can upload an already-sliced `.gcode` or `.gco` file through the Home Assistant Anycubic integration after explicit user confirmation.
- Provides printer status widgets, dark/light themes, tablet layout and optional background notifications.
- Supports configurable Home Assistant camera previews, snapshots, local GIF timelapses and a local gallery.
- Can optionally use a locally hosted Ollama vision model for informational camera analysis; AI output never controls the printer.
- Keeps local print-event history, temperature samples, estimates and JSON export.
- Includes filament inventory, a local G-code queue, notification preferences, quiet hours and optional PIN protection for sensitive controls.
- Supports encrypted export and restoration of connection profiles and settings.

### Home Assistant slicer add-on

- Runs OrcaSlicer 2.5.4 locally.
- Imports STL and 3MF files and exposes available process and filament profiles.
- Slices projects and reports job status, statistics and G-code files.
- Supports multi-plate 3MF slicing; each plate remains a separate G-code file.
- Protects API routes by validating a Home Assistant bearer token against the Home Assistant Core API.
- Stores persistent jobs and files under `/share/kobra_slicer`.
- Includes an optional updater for the public GitHub repository.

## Interface preview

The following visuals are **illustrative reconstructions** based on the Android application's current source code. They show the main areas and navigation; they are not live screenshots, and displayed sample values do not represent a real printer session.

| Dashboard | Slicer and 3D library |
|---|---|
| ![Any Control dashboard — illustrative preview](docs/screenshots/dashboard.svg) | ![Any Control slicer — illustrative preview](docs/screenshots/slicer.svg) |

| Camera and monitoring | Settings and connection |
|---|---|
| ![Any Control camera — illustrative preview](docs/screenshots/camera.svg) | ![Any Control settings — illustrative preview](docs/screenshots/settings.svg) |

---

## Requirements

### Android application

- Android device compatible with the app.
- A reachable Home Assistant instance.
- For slicing, a running instance of the `kobra_slicer` add-on and a valid Home Assistant long-lived access token.
- A trusted private network connection. Tailscale is suitable for remote access without exposing the slicer port publicly.

### Slicer add-on

- Home Assistant OS with support for local add-ons.
- ARM64 host recommended; Raspberry Pi 5 is the documented target.
- Sufficient free storage for model uploads, temporary slicing data and G-code.
- Network access between the Android device and Home Assistant.

## Installation

### Install the add-on from this repository

1. Open the Home Assistant add-on store.
2. Open the top-right menu and choose **Repositories**.
3. Add:
   `https://github.com/mylan52/KobraXRemote`
4. Reload the store, find **Kobra X Remote - Slicer**, then install it.
5. Start the add-on and configure the Android app with a valid Home Assistant long-lived access token.

[Add this repository to Home Assistant](https://my.home-assistant.io/redirect/supervisor_add_addon_repository/?repository_url=https%3A%2F%2Fgithub.com%2Fmylan52%2FKobraXRemote)

### Install as a local add-on

If you use a local copy, copy the complete `kobra_slicer/` directory into Home Assistant's `/addons/` directory. The resulting path must include `/addons/kobra_slicer/config.yaml`, `Dockerfile`, `build.yaml`, `run.sh` and `server/main.py`.

Then:

1. Open **Settings → Add-ons → Add-on Store** and reload the store.
2. Find the local **Kobra X Remote - Slicer** add-on.
3. Configure the add-on options.
4. Install and start it.
5. Configure the Android app with the slicer URL and the Home Assistant long-lived access token.

See the [complete add-on guide](kobra_slicer/README.md) for the exact options, API endpoints, update behavior and certificate notes.

## Configuration and security

- The slicer API listens on TCP port `8098` by default.
- `GET /health` is the unauthenticated health endpoint.
- All `/api/*` routes require `Authorization: Bearer <home_assistant_token>`. The add-on validates this token against Home Assistant without following redirects.
- Set the add-on’s `ha_api_url` option to your trusted Home Assistant Core URL (base URL or `/api/`); existing installations keep their previous default. Do not include credentials in that URL.
- Use a long-lived Home Assistant access token (at least 32 characters), not a randomly generated add-on password. Do not commit it or share it in screenshots, logs or issue reports.
- Keep the HTTP slicer endpoint on a trusted LAN or Tailscale network. **Do not create an Internet port-forward or expose port 8098 publicly.**
- The add-on stores persistent data in `/share/kobra_slicer`.
- The optional Windows certificate-import script is not required for slicing and does not enable direct LAN telemetry.
- Anycubic LAN status and identification endpoints are intentionally disabled (HTTP 503). The current credential bootstrap uses an unencrypted HTTP exchange, so the add-on does not retrieve the rotating LAN token or establish MQTT.

The app also blocks unsafe public HTTP Home Assistant URLs and disables automatic HTTP redirects for authenticated HA, slicer and Ollama requests to reduce the risk of sending credentials to another destination.

## Model preparation

The Android model preview checks the Kobra X build volume (X/Y ±130 mm, Z 0–260 mm), including object offsets. Available preparation operations include:

- Uniform or per-axis scaling and exact dimensions in millimetres.
- Rotation, XYZ translation, mirroring and duplication.
- Placing a selected face on the build plate and flattening.
- Planar cutting along X/Y/Z or a custom plane.
- Support painting using OrcaSlicer 3MF attributes.
- Vertical insert holes exported as negative 3MF volumes.
- Text embossing or engraving on a flat top face.
- Mesh inspection, measurements and heuristic overhang/risk indicators.

The source model is preserved unless the user exports a prepared version. Some operations create simplified or temporary meshes; read the limitations before relying on the result.

## Printer workflow and safety

The slicer add-on only prepares G-code. It does not start, pause, resume, stop, heat or move the printer through the Anycubic LAN protocol.

The Android app's supported upload workflow uses the OctoPrint-compatible API exposed by the Anycubic integration in Home Assistant. To enable it, turn on **Allow slicer uploads** in that integration. Only `.gcode` and `.gco` files are accepted. The file must have been sliced for the target Kobra X.

Before confirming a transfer or print:

1. Check the target printer and build plate.
2. Verify the tool, filament, temperatures, start/end G-code and firmware macros.
3. Confirm that the G-code matches the printer and its installed firmware.
4. Supervise the first layer and remain near the emergency stop.
5. Never leave the first real print unattended.

A successful CI test or completed slicing job does not validate the printer's mechanics, firmware, thermal behavior or physical connection.

## Android builds and signing

GitHub Actions provides manually triggered Android build workflows. The release workflow can produce a signed Release APK; the Debug workflow uses a separate signing identity.

To configure production signing, create a dedicated JKS keystore on a trusted computer and add these secrets to the build provider:

- `ANYREMOTE_KEYSTORE_BASE64`: Base64-encoded JKS file.
- `ANYREMOTE_STORE_PASSWORD`: keystore password.
- `ANYREMOTE_KEY_ALIAS`: signing key alias.
- `ANYREMOTE_KEY_PASSWORD`: signing key password.

Never commit the keystore, its Base64 contents or its passwords. Keep an encrypted offline backup: losing the key prevents future updates signed with the same identity.

**Migration note:** the production key differs from the historical Debug key. Android may refuse to install the first Release APK over a Debug installation. Back up any data you need, uninstall the Debug build, then install the Release APK. Later Release updates can be installed normally when signed with the same key.

A production signature provides a stable cryptographic identity; it does not disable Play Protect or guarantee that sideloading warnings will disappear.

## Tests and limitations

The ARM64 workflow builds the add-on image and tests API startup, authentication, STL import, OrcaSlicer slicing and G-code download. Additional checks cover security behavior and certificate import.

CI tests validate software behavior in the test environment. They do not replace testing on the actual Home Assistant host and printer.

Known limitations include:

- The Android slicer interface exposes common settings, not every OrcaSlicer parameter.
- Support painting marks whole triangles; it is not a free-form support-structure editor.
- Planar cuts are not automatically capped and do not generate assembly connectors.
- Insert holes are vertical bores from the top face and require a closed, manifold base mesh.
- Text embossing and engraving are limited to flat top faces.
- Some 3MF projects built only from nested component references may be only partially represented in the Android preview. The original 3MF is retained for slicing when no transformation is requested.
- Mesh cleanup removes degenerate and duplicate triangles; it does not fill holes or repair self-intersections.
- AI and visual risk analysis are informational, experimental and can produce false positives or miss defects.
- Direct Anycubic LAN telemetry remains disabled until its credential bootstrap can be made authenticated and encrypted.

## Repository layout

- `app/`: Android application.
- `kobra_slicer/`: Home Assistant OS add-on, API server and OrcaSlicer runtime.
- `tools/windows/`: optional Windows utilities, including certificate preparation.
- `.github/workflows/`: Android build and ARM64 add-on test workflows.

## License

This repository is licensed under the **PolyForm Noncommercial License 1.0.0**. You may use, modify and redistribute the software for permitted noncommercial purposes, subject to the license terms and preservation of notices.

Commercial use is not granted by this license. For the full terms, see [LICENSE](LICENSE) or https://polyformproject.org/licenses/noncommercial/1.0.0.

Copyright (c) 2026 mylan52.

### 3MF projects and G-code history (development candidate)

- Local preview resolves nested assemblies and referenced internal model files, including file units and transforms. It is a geometry-only view of the full build, not a simulation of supports, colors or negative volumes.
- **Slice original 3MF project** sends the original file without an intermediate export. Choose original placement (no forced rearrangement) or automatic arrangement, then all plates or a specific plate number; Orca plates detected in project metadata are listed with their names and instance counts. The Any Control slicing settings still apply. Placement preservation and targeted plate selection require an add-on exposing the new capabilities in `/health`.
- Open a G-code toolpath preview directly after slicing or save its plate. History can recover a plate from cache or the same slicer without re-slicing. If the phone disconnects or closes during slicing, the persisted job reference allows recovering the result without automatically restarting OrcaSlicer. Jobs may expire after 14 days of inactivity. Old entries without verifiable server identity remain visible but are not downloaded automatically.
