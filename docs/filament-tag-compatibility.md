# Filament tag compatibility

This document describes the reader transports and tag formats implemented in Kobra X Remote 1.4.0. Detecting a radio technology does not imply that every proprietary data format on it can be decoded.

| Format / manufacturer | Current handling | Requirements and limits |
|---|---|---|
| Anycubic ACE | Decodes NTAG/MIFARE Ultralight memory fields: SKU, brand, material, color, nominal spool weight, diameter, filament length and temperature ranges. | Compatible tag must expose readable Type 2 pages. |
| TigerTag / TigerTag+ | Offline decoder for the documented NTAG21x payload and bundled ID catalogues. Reads material, brand, aspects, color, remaining quantity, diameter and print/drying settings. | Current decoder recognizes the published BC0FCB97 tag identifier. ECDSA signature is not verified. |
| OpenTag3D | Decodes the binary MIME record and JSON form. | OpenTag3D binary decoder is pinned to the published v2.004 field layout. |
| OpenPrintTag / Prusa | Decodes NDEF MIME CBOR regions, including main metadata and the auxiliary consumed-weight field. | Requires an NFC-V / ISO15693-capable reader and an NDEF-formatted tag. |
| OpenSpool | Decodes NDEF application/json, including material, color, brand and temperature range. | OpenSpool does not store remaining weight. |
| Bambu Lab | Attempts UID-derived MIFARE Classic sector authentication and reads documented metadata blocks. | Requires Android hardware exposing MIFARE Classic. RSA authenticity signature is not verified. |
| QIDI Box | Decodes the documented MIFARE Classic sector-1 material/color/manufacturer bytes. | Uses only the documented candidate keys; no key brute force. Requires MIFARE Classic support. |
| Creality CFS | Decodes documented ASCII payloads from MIFARE Classic when accessible, and compatible USB-HID text dumps. | Protected sectors or non-matching keys remain raw/metadata only. |
| ELEGOO EPC-256 | Decodes a 256-bit EPC supplied as 64 hexadecimal characters by a USB-HID reader; its weight field is treated as nominal. | Requires a UHF RFID reader; ordinary phone NFC cannot read UHF tags. |
| Other NDEF / unknown tags | Retains the complete NDEF record payloads, UID and detected technologies. USB-HID text is retained verbatim; raw NTAG memory hex dumps can also be decoded for Anycubic ACE and TigerTag. | No automatic manufacturer interpretation until a decoder is added. |

## Radio and transport protocols

| Protocol / transport | Current app path | Limits |
|---|---|---|
| NFC-A / ISO 14443-3A | Android ReaderMode; NDEF, MIFARE Ultralight and optional MIFARE Classic APIs; raw UID and ATQA/SAK metadata; Type 2 TLV fallback reads when the Ultralight wrapper is not exposed. | MIFARE Classic is optional in Android and may not be exposed by the phone controller. |
| NFC-B / ISO 14443-3B | Android ReaderMode; protocol metadata, NDEF and ISO-DEP when the tag exposes them. | Proprietary non-NDEF commands are not guessed or sent. |
| NFC-F / JIS X 6319-4 / FeliCa | Android ReaderMode; Type 3 NDEF fallback for system 12FC using read-only FeliCa service 000B, plus system code/manufacturer metadata. | Other proprietary FeliCa services still need a format-specific implementation. |
| NFC-V / ISO 15693 / NFC Forum Type 5 | Android ReaderMode; system-information probe, bounded read-only block capture and Type 5 NDEF TLV fallback. | Some tags use addressed/security modes or nonstandard block layouts; protected blocks remain unreadable. |
| ISO-DEP / ISO 14443-4 | Android IsoDep; read-only Type 4 NDEF application selection and file reading fallback. | Does not implement arbitrary payment, access-control or vendor APDUs. |
| NFC Forum NDEF Types 1–5 | Android Ndef API and MIME / Text / URI record capture. | Raw record payloads are archived if no decoder recognizes them. |
| MIFARE Classic | Android MifareClassic API, documented candidate keys only for the current Bambu/QIDI/Creality decoders; additionally archives data blocks readable with the standard FF:FF:FF:FF:FF:FF key. | Controller support is optional; no key brute-force or sector writes. |
| MIFARE Ultralight / NTAG Type 2 | Android MifareUltralight page reads and format-specific decoders. | Password-protected pages are not bypassed. |
| NFC barcode / Kovio | Android NfcBarcode API; raw barcode bytes retained. | GS1/EPC payload interpretation is not yet a full barcode/GS1 decoder. |
| USB HID keyboard wedge | Text/hex input from readers that emulate a keyboard; EPC-256 and supported memory dumps can be decoded. | Requires the reader to emit a supported text representation. |
| USB CCID / PC-SC | USB Host discovers class 0x0B readers, requests permission, powers the card and exchanges APDUs; reads NFC Forum Type 4 NDEF files. | Only CCID readers that expose contactless ISO-DEP cards as APDU smart cards. CCID is not a universal UHF or raw NFC radio API. |
| UHF RFID / EPC Gen2 (ISO/IEC 18000-63) | EPC-256 ELEGOO values are decoded; other EPC Gen2 identifiers prefixed with EPC: are retained with their bit length through a USB HID reader output. | Direct UHF inventory/control needs a specific reader SDK or vendor command protocol; generic CCID does not provide it. |
| USB CDC/serial and proprietary USB | Not yet a universal reader driver. | Baud rate, framing, command set and RF protocol are manufacturer-specific; model/SDK required. |

## Raw archive

Remaining-weight fields are only populated when the tag format contains a current/consumed quantity (TigerTag and OpenPrintTag). Formats that store only the factory spool weight populate nominal_weight_g instead; that value must not be mistaken for current stock.

The app keeps the 100 most recent reads in encrypted local preferences. Each entry contains the timestamp, UID or USB transport, detected technologies, raw NDEF payloads and any memory pages/blocks that the reader could access. Raw data is retained even when decoding fails.

## Reader limitations

- The Redmi A2 does not provide built-in NFC, so direct phone scanning is unavailable on that handset. It can use a USB-C/OTG HID reader, or a compatible CCID reader for Type 4 NDEF tags.
- UHF EPC Gen2, NFC-A/Type 2, NFC-B, NFC-F and NFC-V/ISO15693 are distinct radio technologies. A USB CCID reader only transports APDUs and does not automatically support UHF or raw Type 2/Classic operations.
- MIFARE Classic sectors are read only after one of the format-specific documented authentication methods succeeds. The app does not brute-force keys or write to tags.
- Signature presence is not proof of authenticity. Bambu RSA and TigerTag ECDSA verification are not implemented in this release.
