# Filament tag compatibility

This document describes what Kobra X Remote 1.3.9 can currently read. A detected technology is not automatically a decoded manufacturer format.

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

## Raw archive

Remaining-weight fields are only populated when the tag format contains a current/consumed quantity (TigerTag and OpenPrintTag). Formats that store only the factory spool weight populate nominal_weight_g instead; that value must not be mistaken for current stock.\n\nThe app keeps the 20 most recent reads in encrypted local preferences. Each entry contains the timestamp, UID or USB transport, detected technologies, raw NDEF payloads and any memory pages/blocks that the reader could access. Raw data is retained even when decoding fails.

## Reader limitations

- The Redmi A2 does not provide built-in NFC, so direct phone scanning is unavailable on that handset. A compatible USB reader must expose keyboard-wedge text or a supported hexadecimal memory dump; generic CCID/PC-SC USB control is not implemented.
- USB keyboard-wedge input accepts text or hexadecimal dumps. It is not a generic CCID/PC-SC USB smart-card implementation.
- UHF EPC tags, NFC-A/Type 2 tags and NFC-V/ISO15693 tags are different radio technologies and require a compatible reader.
- MIFARE Classic sectors are read only after one of the format-specific documented authentication methods succeeds. The app does not brute-force keys or write to tags.
- Signature presence is not proof of authenticity. Bambu RSA and TigerTag ECDSA verification are not implemented in this release.
