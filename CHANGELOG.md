## 1.7.33-alpha
- Vérifie les mises à jour GitHub à chaque démarrage de l’application, en arrière-plan.
- La vérification ne bloque pas l’ouverture et reste silencieuse si le téléphone est hors ligne ou si aucune nouvelle version n’est disponible.

## 1.7.32-alpha
- Corrige l’état de connexion Home Assistant dans les réglages : « Connecté » n’apparaît qu’après une réponse réelle de l’API.
- Affiche « Vérification… » pendant le contrôle, « Déconnecté / inaccessible » en cas d’échec et « Non vérifié » en mode hors ligne.
- Met à jour cet indicateur après chaque actualisation, y compris lorsque Home Assistant répond mais que les entités de l’imprimante sont indisponibles.

## 1.7.31-alpha
- Supprime le texte « maintenir pour déplacer » des en-têtes de chaque tuile du tableau de bord.
- Ajoute un bouton d’aide « ⓘ » en haut à droite de l’application ; il explique comment maintenir puis faire glisser une tuile et rappelle où personnaliser l’affichage des sections.

## 1.7.30-alpha
- Ajoute des réglages d'interface : taille des widgets du tableau de bord, mode compact, couleurs d'accentuation et onglet de démarrage.
- Ajoute une recherche de fonctions et des préréglages de préchauffage PLA, PLA+, PETG, ABS et TPU avec confirmation et authentification des commandes.
- Ajoute le zoom natif de la caméra et un filtre d'affichage nocturne.
- Ajoute des options de surveillance : alertes thermiques, stabilité thermique, capture photo aux événements, détection d'inactivité et refroidissement automatique facultatif.
- Le refroidissement automatique est désactivé par défaut et limité au profil Kobra X.

## 1.7.29-alpha
- Clarifie les choix automatiques : « Auto – température définie par le filament » pour la buse et le plateau, et « Auto – épaisseur définie par le profil de qualité » pour la hauteur de couche.
- Préserve la reconnaissance de l'ancien choix « Profil par défaut » dans les préférences déjà enregistrées.

## 1.7.28-alpha
- Remplace « Profil par défaut » par des choix explicites : « Automatique (selon le filament) » pour les températures de buse et de plateau, et « Automatique (selon la qualité) » pour l’épaisseur de couche.
- Conserve la compatibilité avec les préférences enregistrées sous l’ancien libellé et transmet toujours les valeurs automatiques au moteur de tranchage comme réglages de profil.

## 1.7.27-alpha
- Renomme les trois sélecteurs du slicer en « Qualité d’impression », « Matière utilisée (filament) » et « Épaisseur de couche (mm) » pour identifier immédiatement leur rôle.

## 1.7.26-alpha
- Déclenche immédiatement un retour visuel au clic sur « Déverrouiller » et « Enregistrer ».
- Déplace le calcul PBKDF2 du PIN hors du fil d’interface pour éviter le gel apparent pendant la vérification et l’enregistrement.
- Affiche un état de progression pendant le calcul, puis une confirmation ou une erreur ; bloque les doubles validations pendant le traitement.

## 1.7.25-alpha
- Renforce le retour visuel du déverrouillage : état « Déverrouillage… », confirmation verte, pulsation du panneau et animation visible du cadenas.
- Désactive temporairement le champ PIN et le bouton pendant la transition pour éviter les doubles validations.

## 1.7.24-alpha
- Transitions limitées aux changements d’écran et aux éléments interactifs pour conserver une navigation fluide.
- Ajout de transitions douces entre les pages.
- Apparition progressive et décalée des sections du tableau de bord et des cartes imprimantes.
- Fondu à l'apparition des photos d'imprimantes chargées à distance.
- Conservation des animations de pression des boutons et des transitions du cadenas.

## 1.7.23-alpha — 2026-12-24

### Added and improved
- Add pull-down refresh gesture to the dashboard while it is scrolled to the top.
- Add a recent printer-event / notification summary for the active printer.
- Add side-by-side technical sheet comparison for saved printer profiles.
- Make the active printer tile more explicit with a dedicated active label and accent styling.
- Improve remaining-time presentation with a finish time, relative duration and next-day indication.
- Add a dashboard counter for locally observed completed prints.
- Include tracked filament-consumption totals in print statistics and show G-code-derived filament, duration and filament-cost estimates before print launch.
- Extend 3MF project records with an explicit format label and notes for plate / variant tracking.

### Existing functionality retained
- Filament stock deduction remains based on valid Home Assistant consumption-sensor deltas and the selected filament stock; unavailable or invalid sensor values do not reduce stock.
- Existing project library, print history, technical sheets and slicer workflows remain available.

### Limitations
- Completed-print counts and recent notifications include only events observed and retained locally; missed monitoring periods cannot be reconstructed.
- Filament cost is estimated from G-code filament mass and the saved spool price per kilogram. Electricity, machine depreciation and labour are excluded.
- 3MF plate notes are user-maintained metadata; plate contents are still inspected and selected by OrcaSlicer.

## 1.6.3 — 2026-12-24

### Added
- Add a local network candidate scan for Anycubic devices by checking only whether TCP port 18910 accepts a connection. The scan sends no HTTP request, never calls `/info` or `/ctrl`, and does not retrieve the rotating LAN token.
- Show detected IP addresses as unverified candidates and let the user copy an address for manual confirmation. A listening port alone does not prove the device model.
- Enable OrcaSlicer multi-plate slicing for 3MF projects using the documented `--slice 0` all-plates mode.
- Index the generated G-code files by plate and let Any Remote select which plate's G-code to download, save or send.
- Preserve the original single-G-code API response for older app versions while adding per-plate retrieval with `?plate=N`.

### Safety and compatibility notes
- Local discovery is TCP-only; it deliberately does not read the unencrypted Anycubic LAN bootstrap token. Direct printer telemetry and control remain disabled until a secure authenticated bootstrap is verified.
- Multi-plate output must be checked with a real multi-plate 3MF and the exact printer profile before printing. Each plate remains a separate G-code file; files are never concatenated.

## 1.6.2 — 2026-12-24

### Added
- Add an advanced printer tools panel with per-profile technical sheets. Volume, nozzle, materials, firmware and accessories remain user-entered and are not fabricated from incomplete model catalogue data.
- Add a profile compatibility checklist for Home Assistant entities, printer technology, slicer configuration and recorded technical specifications.
- Add authenticated Home Assistant entity discovery for Anycubic, Kobra, Photon, ACE and filament entities. Results are suggestions only and are never assigned automatically.
- Add print cost estimates using entered filament mass, spool price, energy consumption and electricity tariff, plus a per-printer cost history.
- Add manual estimated-versus-actual print duration comparisons and a per-printer comparison history.
- Add local transformation snapshots when a transformed 3D model is prepared for slicing, including scale, rotation, position, mirroring, copies and resulting dimensions.
- Add a latest observed print report based on locally captured completion events and temperature samples.
- Add a GitHub release history view with release notes.
- Expand encrypted backups to include projects, accessories, per-printer technical sheets, costs, duration comparisons, print history, telemetry and 3D transformation history.
- Add selective category restoration so users can restore only the data they choose. Existing v1 backups remain importable.

### Safety and compatibility notes
- Printer discovery queries Home Assistant's authenticated entity API; it does not scan the printer's LAN protocol or attempt to retrieve rotating Anycubic credentials.
- Automatic rollback to an older APK is not offered because Android normally rejects version downgrades; uninstalling first can erase local app data.
- Multi-plate slicing remains disabled because the current slicer service explicitly validates and accepts only plate index 0. No unsupported multi-plate behaviour is advertised.
- Print reports and comparisons are based on data captured by the app or entered by the user; missed events and unavailable telemetry cannot be reconstructed.

## 1.6.1 — 2026-12-24

### Added
- Add monthly printer activity summaries from locally observed completion, anomaly, connection and filament events.
- Place the project and accessory registers on the dashboard so they remain available for every saved printer profile.

### Notes
- Existing project, accessory and troubleshooting tools from 1.6.0 remain available.
- Monthly counts reflect events observed locally; events missed while monitoring was disabled cannot be reconstructed.

## 1.6.0 — 2026-12-24

### Added
- Add a local 3D project register with project name, linked model filename, target printer, filament, slicer profile, estimated cost and notes. Projects can be created, edited, viewed and deleted.
- Add a per-printer accessory and replacement-parts register with type, reference/serial number, installation date, wear notes and service notes.
- Add a guided troubleshooting assistant for Home Assistant/Tailscale connectivity, printer availability, ACE spool detection, camera access, slicer failures and Android updates.
- Keep project and accessory records local in the app's encrypted preferences; these descriptive registers do not issue printer commands.

### Notes
- Printer accessory wear values are user-maintained notes; they are not inferred from unsupported printer telemetry.
- Network discovery and automatic printer compatibility claims are not enabled without a verified protocol and model-specific capability data.

## 1.5.9 — 2026-12-24

### Improved
- Make Home Assistant connection failures explicitly suggest checking that Tailscale is enabled on the phone, while retaining the underlying network error for diagnosis.

## 1.5.8 — 2026-12-24

### Improved
- Replace the unavailable printer telemetry list with a translucent illustration of the selected printer crossed out in red when Home Assistant reports it unavailable. The dashboard keeps the Home Assistant connection status visible.

## 1.5.7 — 2026-12-24

### Improved
- Show an animated progress dialog while downloading and verifying an in-app update, with clear status messages before Android opens the installer.

# Changelog

## 1.5.6 — 2026-12-24

### Fixed
- Prevent GitHub release metadata values of JSON `null` from appearing literally as "null" in the update dialog.
- Fall back to the app version as the release title and to a clear "no release notes" message when the title or notes are empty or missing.

## 1.5.5 — 2026-12-24

### Fixed
- Correct the GitHub update workflow so every main-branch build derives its release tag from the Android `versionName`, instead of incorrectly reusing the previous `v1.5.4` release.
- Increment the Android `versionCode` to 40 and `versionName` to 1.5.5, allowing the in-app updater to detect this APK as a newer version.
- Keep the existing application ID and stable debug signing key so the update remains compatible with the installed application.

## 1.5.4 — 2026-12-24

### Added
- Add an in-app stable update checker using the public GitHub Releases API.
- Check for updates automatically at most once every 24 hours, with a manual check in Settings.
- Display the release notes and let the user download the published APK.
- Verify the downloaded APK against the SHA-256 checksum published with the release before opening the Android installer.
- Add a GitHub Actions workflow to build and publish a signed APK plus its checksum when a `v*` tag is pushed.

### Security
- APK installation is delegated to Android and remains subject to the user’s unknown-app installation permission and Android package-signature verification.

## 1.5.2 — 2026-12-23

### Changed
- Rename the Android application to **Any Remote** across the launcher label, dashboard header, assistant, history and diagnostics.
- Keep the existing application ID (`fr.kobrax.remote`) and stable signing certificate so this update can be installed over the existing app.
- Add a dedicated signed Release APK workflow for Codemagic and GitHub Actions; retain the Debug workflow.

### Signing note
- The Release APK uses the repository's existing stable debug keystore for update compatibility. It is suitable for direct testing/sideloading, but is not a production Play Store signing key.

## 1.5.1 — 2026-12-23

### Changed
- Add dedicated local transparent 320×320 WebP illustrations (`drawable-nodpi`) showing both the printer and ACE module for all remaining Combo models: Kobra S1 Combo, Kobra S1 ACE 2 Pro Combo, Kobra 4 Combo, Kobra 3 Combo, Kobra 3 V2 Combo, and Kobra 3 Max Combo.
- Update `AnycubicPrinterCatalog` so every one of the 43 models references its own dedicated transparent local drawable.
- Remove the commercial Combo photo override in `MainActivity.renderPrinterTiles` so all dashboard printer tiles render their transparent local illustration directly against the tile background without external CDN dependencies.

## 1.5.0 — 2026-12-23

### Changed
- Replace generic printer-only artwork on Combo dashboard tiles with official product photos showing the complete printer + ACE filament system.
- Apply the official Combo image to Kobra S1 / S1 ACE 2 Pro, Kobra S1 Max, Kobra 4, Kobra 3, Kobra 3 V2, Kobra 3 Max and Kobra 3 Max V2.
- Keep the dedicated local transparent artwork for Kobra X Combo.
- Combo tile rendering now loads the selected model's official image URL instead of always preferring the generic local printer illustration. The existing fallback remains available if the image cannot be loaded.

## 1.4.9 — 2026-12-23

### Added
- Complete the Anycubic FDM catalogue against the manufacturer's current model list.
- Add the missing Kobra S1 Combo, Kobra S1 ACE 2 Pro Combo, Kobra 3 Combo, Kobra 3 V2 Combo, Kobra 3 Max Combo and Kobra 4 Combo entries.
- Give every Combo variant its own model ID and correct selection-name inference, so it is not silently identified as the non-Combo printer.
- Reuse the matching printer artwork for Combo bundles when the printer chassis is shared; no fabricated product image is introduced.

## 1.4.8 — 2026-12-23

### Added
- Tapping a printer tile now opens an action menu to select the printer, edit its model/photo, or remove it from the saved configuration.
- Removing a printer requires explicit confirmation. If the removed printer was active, the app automatically selects another saved profile; if none remain, it clears the active printer connection and stops background monitoring.
- Removing a profile does not erase its local print history or filament records.

## 1.4.7 — 2026-12-23

### Fixed
- Automatically migrate the previously suggested but incorrect `sensor.anycubic_kobra_x_print_time` maintenance setting to the actual Anycubic integration v1.5.1 entity `sensor.anycubic_kobra_x_elapsed_time`.
- Preserve custom elapsed-time sensor entities; only the obsolete default identifier is migrated.
- Keep the Kobra X maintenance hour counter based on elapsed-time deltas in hours (`h`).


## 1.4.6 — 2026-12-23

### Fixed
- Correct the default maintenance elapsed-time sensor to match the entity exposed by Anycubic Home Assistant integration v1.5.1: `sensor.anycubic_kobra_x_elapsed_time` (unit: hours, `h`).
- Update the maintenance settings hint and documentation; users no longer need to manually replace the incorrect `print_time` entity ID.

## 1.4.5 — 2026-12-23

## 1.4.5 — 2026-12-23

### Changed
- Replaced the maintenance counter's primary estimated wall-clock accumulation with the Anycubic integration's per-job elapsed-time sensor (`sensor.anycubic_kobra_x_elapsed_time`), available in integration v1.5.0 and later.
- The app now accumulates only elapsed-time deltas, detects the sensor reset between prints, captures the final delta on completion, and preserves the existing counter when initializing or changing sources.
- Added a configurable per-job elapsed-time entity; a cumulative lifetime-hours entity remains the highest-priority source, and wall-clock observation remains an explicit fallback when the per-job sensor is disabled.
- Paused jobs are treated as active for maintenance time tracking; the elapsed-time sensor itself determines whether the timer advances.

### Important limitation
- The Anycubic integration exposes elapsed time for the current print, not a confirmed factory lifetime-hours counter on the Kobra X. Kobra X Remote builds its cumulative total by summing those printer-reported per-print durations from the first observed sample; it does not invent or claim pre-existing lifetime hours.
- The protocol's `info/statistic-query` response fields (`print_total_minutes`, `print_count`, `material_used_gram_value`) are not confirmed as populated by Kobra X firmware 2.0.2.8, so the app does not treat them as an available lifetime counter.

## 1.4.4 — 2026-12-23

### Added
- Reworked preventive maintenance into a Kobra X-specific calendar based on the manufacturer's current guidance: monthly X/Y rail inspection, Y-rail short-term lubrication every 2–3 months, Z lead-screw cleaning/lubrication every 3 months, and long-term Y-rail maintenance every 6–12 months (default reminder at 9 months).
- Added reminders for build-plate cleaning after each completed print, nozzle/extrusion inspection, belts/idlers, fasteners, purge/cutter/silicone/PTFE consumables, fans, camera and filament sensors.
- Added per-printer maintenance counters and records, with migration of the previous Kobra X hour counter and task settings.
- Added automatic print-hour accumulation from successful consecutive Home Assistant printing-state observations. Missed monitoring gaps longer than 3 minutes are not counted, preventing large overestimates after network or service interruptions.
- Added optional cumulative Home Assistant print-hours sensor configuration. Recognized units: h, min and s. A configured sensor is authoritative; the estimated counter is not accumulated in parallel.
- Added custom maintenance operations with calendar and/or print-hour intervals.
- Added dated intervention history with the hour-meter value and optional notes.
- Added background notifications 7 days before calendar due dates and again when tasks become due. Notifications are processed by the Home Assistant foreground-monitoring service and respect quiet hours and the maintenance-alert preference.
- Maintenance operations remain advisory; the app does not execute mechanical movements or printer-control commands.

### Safety and notes
- Calendar tasks with no recorded previous service show an unknown-history/initialization state instead of falsely claiming that maintenance was recently completed.
- The 6–12 month Y-rail deep-maintenance task warns that removing the bottom cover and disconnecting cables may be required; users unfamiliar with this procedure should seek qualified assistance.
- Automatic observed print hours require the app's background monitoring to remain enabled for continuous tracking. When monitoring is disabled, hours can only be accumulated across successful foreground refresh observations.
- A configured Home Assistant hours sensor must be cumulative and expose a supported unit. A remaining-time or single-job-duration sensor must not be used.
- No build or compile was run. Build the Debug APK with Codemagic and test hour accumulation, per-printer isolation, reminders, custom tasks and history.

## 1.4.3 — 2026-12-23

### Added
- Bundled local transparent WebP artwork (`res/drawable-nodpi/printer_*.webp`, 320×320 px, ~419 KB total) for all 37 Anycubic models in the catalogue so dashboard printer tiles render instantaneously offline without external CDN calls, broken 404 URLs, or white backgrounds.
- Added 6 bespoke 3D studio renders on transparent backgrounds (empty build plate, no promo badges or figurines) for: `kobra_x`, `kobra_x_combo`, `kobra_s1`, `kobra_s1_max`, `kobra_3_max_v2`, and `photon_mono_x2`.
- Replaced dead 404 catalogue URLs for 5 models (`kobra_plus`, `photon_mono_x`, `photon_mono_2`, `photon_mono_4k`, `photon_m3_premium`) and bundled local transparent cutouts (with detached promotional badges removed) for the remaining 31 models pending future 3D studio renders once the image-generation quota resets.
- Added dedicated vector fallback drawables (`ic_printer_fallback_fdm.xml`, `ic_printer_fallback_resin.xml`) and a clean Add Printer icon (`ic_printer_add.xml`).

### Changed
- `AnycubicPrinterModel` now includes `drawableRes` mapped to bundled local resources; `AnycubicPrinterCatalog.fallbackDrawableRes(technology)` returns a technology-specific vector placeholder.
- `MainActivity.renderPrinterTiles` displays bundled transparent illustrations on a transparent `ImageView` background with subtle padding, and only falls back to async network image loading when a profile has no bundled drawable.

### Notes
- Due to the image-generation weekly quota being reached after 6 renders, only the 6 models listed above use newly generated 3D studio illustrations; the other 31 models currently use local transparent-cutout official product visuals (with detached French promo badges removed from `kobra_3_max_v2_combo`, `photon_mono_4`, `photon_mono_4_ultra`, `photon_mono_m7_max`, and `photon_p1`, and clean replacement for `kobra_s1_max_combo`). Several official reference photos still include printed sample figurines (e.g. `kobra_3`, `kobra_4`, `photon_p1`, `photon_mono_m7`) until 3D renders can replace them.
- No build or compile was run. Build the Debug APK with Codemagic and verify tile rendering in both dark and light themes.

## 1.4.2 — 2026-12-23

### Fixed
- Model selection now updates the suggested printer name for every catalogue entry, not only when the previous item happens to match.
- The suggested name continues to follow model changes until the user edits it manually.
- Existing printer tiles now use the current canonical catalogue image instead of retaining an outdated image URL saved in the profile.
- Kobra X tile now uses a clean, isolated manufacturer product photo showing the complete printer clearly.

### Notes
- No build or compile was run. Build the Debug APK with Codemagic and test model-name updates and the Kobra X tile image.

## 1.4.1 — 2026-12-23

### Added
- Dashboard printer tiles: one tile per saved printer profile, with a dedicated model photo and a visible active selection.
- Permanent “Add printer” tile opens an Anycubic model picker and creates a separate encrypted Home Assistant profile for the selected printer.
- Anycubic catalogue expanded to 37 FDM and resin models across Kobra, Vyper and Photon families, including older Kobra / Kobra 2 models, Photon Mono X / X2 / 2 / 4 / M5s / M7 and Photon M3 variants.
- Model-specific product photos are loaded asynchronously from manufacturer and product-catalogue image sources; the dashboard remains usable if an image cannot be downloaded.
- Selecting a printer tile switches the active Home Assistant host/token and slicer profile to that saved profile.
- Legacy profiles are assigned a best-effort model identity from their saved profile name.
- Existing saved profiles can be reassigned to another catalogue model, updating their tile photo and FDM/resin classification.
- Added per-printer Home Assistant telemetry entity mapping for status, progress, temperatures, remaining time and file name.
- Non-Kobra-X profiles hide Kobra X print, camera and slicer controls to prevent commands and measurements from being sent to the wrong printer. Their telemetry appears after their actual Home Assistant entities are mapped.
- Kobra X background monitoring and ACE spool scans are stopped/disabled when another model is selected.

### Notes
- Each profile has its own Home Assistant connection, model identity, photo and telemetry mapping. Model-specific command controls and complete Photon resin workflows remain future work.
- No build or compile was run. Build the Debug APK with Codemagic and test the dashboard before installing.

# Changelog

## 1.4.0 — 2026-12-23

### Added
- USB Host discovery and permission handling for standard CCID smart-card readers (USB class 0x0B).
- Read-only CCID transport: power-on, sequence-checked APDU exchange, time-extension handling, Type 4 NDEF application/Capability Container/file selection, and bounded NDEF file reads.
- Reuse the manufacturer/open-format NDEF decoders for messages read through USB CCID.
- Read-only ISO-DEP Type 4 NDEF fallback on Android NFC when the platform does not expose an Ndef technology object.
- Read-only Type 2 and Type 5 NDEF TLV fallback decoding from raw NFC-A / NFC-V memory, including partial reads when a tag stops responding.
- Read-only NFC-F / FeliCa Type 3 NDEF reads through service 000B, with Attribute Information Block version/checksum validation and batched block reads.
- Expanded NFC discovery to include NFC-A, NFC-B, NFC-F, NFC-V / ISO15693 and NFC barcode polling; archive barcode payload bytes and NFC-V system information.
- Capture MIFARE Classic data blocks that are readable with the standard default key, without attempting key recovery.
- Preserve generic EPC Gen2 identifiers from HID readers, including EPC lengths other than the ELEGOO 256-bit layout.
- Optional Android USB Host feature declaration; built-in NFC and USB host remain optional device capabilities.

### Limits
- CCID support is for readers exposing contactless ISO-DEP / Type 4 NDEF cards through APDU exchange; it is not a generic driver for UHF EPC Gen2 or proprietary reader commands.
- UHF EPC can still be imported from a HID keyboard-wedge reader; direct UHF reader control and USB CDC/vendor-specific protocols require a model-specific driver.
- NFC-B/F metadata and NFC-V memory capture are conservative; proprietary secure services and protected blocks are not bypassed.

## 1.3.9 — 2026-12-23

### Added
- Multi-technology tag discovery for Android NFC-A, NFC-B, NFC-F and NFC-V / ISO15693 readers.
- Generic NDEF record capture, OpenTag3D v2.004, OpenPrintTag CBOR, OpenSpool JSON and TigerTag NTAG21x decoding; Anycubic ACE MIFARE Ultralight decoding; conservative raw memory capture for readable NFC-V / MIFARE Ultralight tags.
- Bundled TigerTag material, brand, aspect and diameter catalogues for offline decoding.
- NDEF URI parsing for spool links with query-based material, color and temperature data.
- QIDI Box MIFARE Classic decoding using documented sector-1 keys and material/color tables.
- Bambu Lab MIFARE Classic decoding using UID-derived sector keys and the community-documented block map; the RSA authenticity signature is not verified.
- USB-HID decoding for ELEGOO EPC-256 UHF EPC values, Creality CFS text dumps, and raw NTAG memory dumps for Anycubic ACE / TigerTag.
- Creality CFS MIFARE Classic block decoding when a supported sector-A key candidate authenticates; otherwise the text-dump decoder remains available.
- Automatic encrypted local archive of the 100 most recent tag scans, including UID, detected technologies, raw payloads and read errors when available.
- Raw USB HID scanner payload retention, even when the payload is unknown or has no recognised filament fields.
- Archive browser with raw JSON inspection and copy support.

### Changed
- Unknown tags are retained instead of being discarded when no filament decoder recognises them.
- MIFARE Classic protected sectors are not accessed without authentication; UHF RFID requires a dedicated reader and is not read by a standard phone NFC interface.
- Bambu Lab and QIDI decoding requires an Android NFC controller that exposes MIFARE Classic; devices without that capability need a compatible external reader. Creality MIFARE decoding depends on sector authentication (otherwise a text dump is required), and ELEGOO requires a UHF reader that emits the 256-bit EPC as hexadecimal. This is not yet complete decoding for every brand.

# Changelog

## 1.3.6 — 2026-12-23

### Fixed
- The first ACE scan now treats every currently detected spool in its slot as the existing inventory baseline instead of prompting to add it again.
- Subsequent scans only prompt when a slot's detected material/colour identity differs from the identity previously confirmed for that slot.

## 1.3.5 — 2026-12-23

### Added
- Scan the four live ACE slots when the app opens and when the ACE stock view is opened.
- Compare each detected material/colour identity with the identity previously confirmed for that slot; unavailable/unknown sensors are deferred without changing stock.
- Prompt for every new or replaced spool: register it as a new 1,000 g spool or enter its actual remaining weight manually; allow postponing the decision.
- Save the chosen remaining weight to the matching Home Assistant `input_number.bobine_ace_emplacement_N_restant` entity through the authenticated Home Assistant service API.
- Confirm a spool identity only after Home Assistant accepts the weight update, preventing duplicate prompts for successfully registered spools.

## 1.3.4 — 2026-12-23

### Changed
- Background monitoring now refreshes all four ACE slot identities and remaining weights from Home Assistant once per polling cycle.
- Newly detected or replaced spools are automatically added to the cached ACE inventory; unavailable slot sensors preserve the last known filament identity and weight.
- The stock view therefore reflects newly loaded spools without requiring a manual inventory entry; Home Assistant remains authoritative for remaining weights.

## 1.3.3 — 2026-12-23

### Changed
- Kobra X filament inventory now reads the four ACE slot material/colour attributes and remaining-weight helpers directly from Home Assistant.
- Slots with the same material and colour are grouped into one pooled stock total, while the four individual slot balances remain visible.
- Last known ACE slot material/colour/weight values are cached locally when Home Assistant entities become unavailable.
- The Android app no longer deducts filament locally for Kobra X; Home Assistant is the stock source of truth, preventing double deductions.
- Other printer profiles retain the existing local filament inventory and consumption tracking.

## 1.3.2 — 2026-12-23

### Changed
- Automatic FIFO rollover to the next in-stock spool when the active spool reaches zero, provided it matches the same filament identity (name/brand, material, colour, diameter and OrcaSlicer profile).
- Consumption deltas are split across matching spools when a sensor update spans the end of one spool, with the remaining grams carried over to the next matching spool(s).
- The per-print sensor baseline is now independent of the physical spool ID, so switching spools no longer resets the consumption delta or loses the next interval.
- Automatic spool changes are recorded in print history, including manual refresh synchronization.
- If no matching spool remains, the app leaves the active spool at zero and reports that matching stock is exhausted; unrelated spools are never consumed.

## 1.3.1 — 2026-12-23

### Changed
- Filament inventory explicitly separates the one spool loaded in the active printer from all other physical spools kept in stock.
- Each physical spool remains a separate inventory record with its own stable ID and remaining weight. Identical brand/material/colour spools are allowed as separate entries and are never merged.
- Added an optional per-spool label/code to distinguish identical spools (for example, "PLA blanc n°2"). A generated short identifier is displayed when no label is supplied.
- Inventory overview displays the loaded spool, count and total remaining weight of unloaded stock spools. Only the selected loaded spool receives automatic consumption deductions; stock spools remain untouched until explicitly loaded.

## 1.3.0 — 2026-12-23

### Added
- Loaded-spool selection in the filament inventory. The active spool is visibly marked and stored independently for each printer profile.
- Automatic remaining-stock deduction from the configured Home Assistant filament-consumption sensor (default: `sensor.anycubic_kobra_x_filament_used`). The app reads the sensor state and unit, calculates positive gram deltas, and deducts them from the explicitly loaded spool.
- Background synchronization once per monitoring poll while a print is active. When background monitoring is disabled, the manual Home Assistant refresh also updates the stock.
- Configurable filament-consumption sensor entity, stable spool IDs for existing inventory entries, and print-history events for stock deductions.
- Counter baselining per print, spool and printer to avoid deducting an old cumulative sensor value when a new job starts. Invalid values, unavailable sensors and implausible jumps do not change the stock.

### Notes
- The loaded spool is selected by the user in the inventory; the Anycubic external-spool entity was not available to reliably identify the physical spool automatically.
- Automatic background deduction requires the app's Home Assistant background monitoring to be enabled. Otherwise, tap **Actualiser les données** during the print.
- The sensor must report cumulative filament consumption in grams (or expose a supported `g`, `mg` or `kg` unit).

## 1.2.9 — 2026-12-21

### Added
- Printer health dashboard: reads the configured Home Assistant state, progress, nozzle, bed, remaining-time and filename entities, then reports unavailable sensors without sending printer commands.
- Local preventive-maintenance tracker for nozzle inspection/replacement, axis cleaning and lubrication, belt tension, bed cleaning and fastener checks. Maintenance intervals are configurable and based on a user-maintained cumulative print-hour counter; completed tasks are recorded in local history.
- Home Assistant quick scenarios for print preparation, night monitoring and end-of-print lighting, plus optional on/off control of a user-configured `switch.*` entity. No smart-plug entity is assumed or discovered automatically.
- Existing camera timelapse, local model library, slicer comparisons and cost estimates, local AI visual monitoring, notifications, Android status widget and read-only multi-printer overview remain available. Filament spools now also store initial weight, remaining weight, diameter and an optional exact OrcaSlicer filament-profile mapping.

### Safety
- Maintenance records are advisory and local; they do not trigger mechanical operations.
- Home Assistant scenarios only call the explicitly listed light entities or the exact optional switch entity configured by the user.
- The Anycubic insecure direct-LAN command path remains disabled.

## 1.2.8 — 2026-12-21

### Added
- Optional PIN protection for printer control, speed/temperature/fan changes and G-code dispatch. The PIN is stored as a PBKDF2-derived value in encrypted Android preferences; a successful unlock authorizes commands for 60 seconds.
- Explicit offline mode: stops background monitoring and blocks Home Assistant, slicer, multi-printer and local-AI network requests while retaining local profiles, history and the model library.
- Exportable network diagnostics in plain text, without authentication tokens.
- Export the bounded local printer event and telemetry history as JSON, including all printer profiles but excluding credentials.
- Notification preferences are now stored independently for each selected printer profile, including camera-change and local-AI visual-anomaly alerts. Per-printer statistics now include both visual event types.
- Optional camera image-change monitoring during prints: a downsampled image is checked every five minutes, significant changes are rate-limited to one alert per 30 minutes, and camera errors never stop printer monitoring.
- Optional scheduled local-Ollama camera analysis every ten minutes during prints, with a separate visual-anomaly alert preference and cooldown. Analysis is informational only and never sends printer commands. The analysis runs outside the critical printer polling loop and only alerts when the model reports at least 60% confidence.
- Slicer update-center metadata: the health endpoint reports the add-on version and updater state without exposing the private Git commit identifier.

### Fixed
- Model preview now checks actual X/Y/Z coordinates against the Kobra X build volume (X/Y ±130 mm, Z 0–260 mm), not only the model's dimensions. A small model moved beyond the plate is correctly flagged.
- Apply offline mode and command PIN protection to multi-printer G-code dispatch. Show the PIN prompt on the UI thread after G-code file preparation.

### Slicer add-on 0.5.8
- Publish add-on version and automatic-updater state through the health endpoint.

## 1.2.7 — 2026-12-21

### Fixed
- Remove a stale notification-channel call from the activity; notification channels are created by the background monitoring service.
- Bound Home Assistant foreground refresh requests to one at a time and apply a 45-second per-request timeout.
- Scope printer statistics, temperature averages and telemetry sample counts to the currently selected printer.
- Validate slicer job IDs as generated lowercase hexadecimal identifiers.
- Return controlled API errors for missing or corrupt job metadata.
- Reject symlinked job metadata, output directories and G-code files, and prevent tampered metadata filenames from escaping the job output directory.
- Clear a previous G-code result before retrying a slice and mark the job as `slicing`/`error`, so a failed retry cannot expose an older G-code as the new result. Reject concurrent duplicate slicing requests for the same job.
- Clamp slicer upload limits to 1–2000 MB and validate add-on option ranges.
- Harden the private-repository updater with bounded polling intervals, validated branch names and full Git commit SHA verification. Branch names containing `/` are URL-encoded correctly.
- Add regression tests for upload limits, job metadata/path validation and updater configuration.

### Slicer add-on 0.5.7
- Harden job lookup and G-code download path handling.
- Bound upload and auto-update configuration values.
- Validate the updater's branch and Git commit response before downloading an archive.

## 1.2.6 — 2026-12-21

### Fixed
- Avoid duplicate telemetry samples and duplicate completion/anomaly/connection events when the foreground screen and background monitor poll Home Assistant at the same time.
- Serialize local event and telemetry history access so simultaneous foreground/background updates cannot overwrite one another.
- Discard late temperature and widget updates when the background monitoring service has been stopped.
- Convert malformed numeric slicer options into clear HTTP 400 responses instead of unexpected server errors; reject booleans where integer values are required.
- Add regression tests for invalid numeric slicer options.
- Repair literal escaped newline sequences in the root and slicer documentation so Markdown renders correctly.
- Disable automatic Codemagic and GitHub Actions triggers on push/pull request; build and validation workflows remain manually launchable.

### Slicer add-on 0.5.6
- Harden validation of numeric slicing options before invoking OrcaSlicer. Integer-only options now require actual integer JSON values; malformed text, booleans and fractional values are rejected with HTTP 400.
- Run old-job cleanup only when the slicing lock is immediately available, so the asynchronous model-upload endpoint never blocks the API event loop behind a long-running slice.
- Add regression coverage for nonblocking cleanup while OrcaSlicer owns the lock.

## 1.2.5 — 2026-12-21

### Fixed
- Prevent false print-completion alerts when the background monitoring service is recreated or the foreground app resumes with an old printer state.
- Use the background monitoring service as the single source of printer notifications while monitoring is enabled, preventing duplicate foreground/background alerts.
- Record filament-runout events in the persistent history from background monitoring.
- Filter temperature charts to the active printer instead of mixing telemetry from multiple printers.
- Extend printer statistics to include first-layer reminders, stalled-progress alerts and connection events.
- Ignore late polling results after the background service has been stopped.

### Slicer add-on 0.5.5
- Automatically remove inactive slicer jobs after 14 days without access; viewing, slicing or downloading a job renews its retention period.
- Retry the Supervisor rebuild request when a previous automatic update left the add-on in a pending-rebuild state.

## 1.2.4 — 2026-12-21

### Fixed
- The foreground connection-lost notification now respects the dedicated connection-alert preference, matching background monitoring.
- The quiet-hours dialog explicitly explains that identical start and end times mean silence all day.
- Background monitoring now establishes a fresh printer-state baseline after service recreation, preventing stale states from generating false completion alerts.
- Foreground polling no longer duplicates notifications already handled by the background monitoring service.
- Temperature charts show only samples belonging to the currently selected printer.
- The background service ignores late polling results after it has been stopped.
- Slicer add-on 0.5.4 automatically removes inactive job folders after 14 days without access; viewing, slicing or downloading a job renews its retention period.


## 1.2.3 — 2026-12-21

### Improved
- Quiet hours now also apply to notifications generated while the app is open; printer anomaly alerts remain exempt.
- Different foreground alert types use distinct notification identifiers, preventing one alert from replacing another.


## 1.2.2 — 2026-12-21

### Added
- Configurable notification quiet hours, with preset 22:00–07:00 or custom start and end times.
- Printer anomaly notifications remain enabled during quiet hours; other monitoring alerts are silenced without losing event history.


## 1.2.1 — 2026-12-21

### Added
- Individual notification preferences for print completion, printer anomalies, connection changes, filament runout, first-layer reminders and stalled-progress warnings.
- Distinct notification identifiers so different printer alerts no longer overwrite one another.

### Improved
- Notification preferences are applied consistently by background monitoring and foreground filament polling.

## 1.2.0 — 2026-12-21

### Added
- Local printer event history with bounded storage and observed completion, anomaly, filament, connection and G-code events.
- Printer telemetry samples and aggregate nozzle / bed temperature statistics.
- Offline temperature charts for recorded nozzle and bed samples.
- Estimated print completion clock time derived from the Home Assistant remaining-time sensor.
- Background first-layer reminder and stalled-progress warning (10 minutes without progress, only when valid progress is reported).
- Read-only multi-printer overview using each saved Home Assistant profile.
- Camera snapshot gallery with local viewing and deletion.
- Filament inventory with material, color, remaining weight and price per kilogram.
- Password-protected AES-GCM printer configuration backups using PBKDF2-HMAC-SHA256; export and restore include printer profiles, current connection settings and filament inventory.
- Guided setup for Home Assistant, slicer, printer profiles and filament inventory.
- Component status view and network diagnostics that do not expose authentication tokens.
- Duplicate printer profile action.

### Improved
- Synchronized camera/chamber night-lighting toggle.
- Local G-code queue with explicit manual send confirmation and availability-based printer assignment across saved Home Assistant profiles.
- Background monitoring now records telemetry and events even when the app is not in the foreground.
- Multi-printer status requests run concurrently with a shared timeout.
- Existing camera timelapse, local model library, G-code analysis, slicing history, slicer profile comparison, cost estimation, model transforms and existing stop confirmation remain in place.

### Safety and limitations
- The Anycubic direct-LAN control path remains disabled; no insecure printer bootstrap or direct command endpoint was added.
- Multi-printer overview is read-only.
- Visual AI analysis remains advisory and does not automatically stop or alter an impression.
- The add-on health endpoint does not publish an add-on version; the component screen reports this rather than inventing one.
- No build or compilation was run for this update.

# Journal des modifications

## 1.1.2 — intégration complète et envoi G-code

- Réunion de l'application Android avancée et de l'add-on Home Assistant OS / OrcaSlicer ARM64 dans la branche principale.
- Conservation de la configuration Home Assistant sur le port 8123 et migration des anciennes adresses enregistrées sur le port 80.
- Rétablissement de l'envoi d'un G-code déjà tranché via l'API OctoPrint de l'intégration Anycubic dans Home Assistant, avec confirmation explicite, contrôle d'extension et limite de taille.
- L'envoi n'utilise pas les endpoints LAN Anycubic non sécurisés ; le module slicer du Pi reste incapable de commander directement les mouvements ou la chauffe.
- Version Android 1.1.2 (versionCode 4).

## 1.1.0 — application Android

- Aperçu STL/3MF OpenGL, transformations XYZ, miroir, duplication, orientation, alignement, dimensions, axes et transparence.
- Découpe selon X/Y/Z ou plan personnalisé, export des deux côtés, trous d'inserts verticaux par volumes négatifs 3MF et préparation de texte en relief/gravure sur face supérieure plane.
- Analyse du maillage, réparation conservatrice, mesure de surface/distance, analyse des surplombs et estimation heuristique des risques.
- Bibliothèque locale STL/3MF/G-code, miniatures, filtres, recherche, historique, assemblage STL et aperçu/simulation G-code.
- Réglages OrcaSlicer courants, profils personnalisés, supports automatiques normaux/arborescents, peinture triangle par triangle des supports forcés/bloqués en 3MF, comparaison de remplissages et statistiques de tranchage.
- Caméra Home Assistant configurable, instantanés, timelapse GIF, analyse visuelle ponctuelle Ollama et assistant local de préparation 3D.
- Surveillance Android en arrière-plan, alertes, widget de statut, thèmes, disposition tablette et jusqu'à 12 profils de connexion chiffrés.
- Validation des destinations réseau, suppression des redirections HTTP et durcissement des jetons API.
- Les transformations sont exportées dans un STL temporaire ; la peinture de supports et les trous d'inserts utilisent un 3MF préparé. Le fichier source est conservé.

## 0.5.0 — add-on Home Assistant OS

- Dépendances Python centralisées et suivies.
- Jeton Bearer d'au moins 32 caractères requis.
- Tests API de refus du statut LAN sans aucun contact de l'imprimante.
- Validation ARM64 d'intégration OrcaSlicer et téléchargement du G-code.
- Le statut LAN Anycubic reste désactivé : le bootstrap actuel utilise HTTP non chiffré.

## Limites connues

- Les coupes restent ouvertes : aucun bouchon polygonal n'est généré automatiquement.
- La peinture manuelle marque des triangles entiers pour forcer ou bloquer les supports ; un pinceau à rayon configurable est disponible, mais pas de structures de supports dessinées librement.
- Les trous d'inserts sont verticaux depuis le dessus et exigent un maillage fermé/manifold ; les connecteurs géométriques automatiques entre deux parties ne sont pas pris en charge.
- Le texte est rasterisé sur une face supérieure plane ; il ne remplace pas un outil de CAO vectoriel.
- L'aperçu 3MF gère les maillages directs et les transformations des éléments de construction, mais pas toutes les hiérarchies de composants imbriqués.
- L'interface expose les réglages slicer courants, pas l'intégralité des paramètres OrcaSlicer.
- Les analyses IA et de risque sont indicatives ; aucun diagnostic ne garantit la réussite d'une impression.
- Aucun test mécanique ou d'impression réelle n'est couvert par la CI.
