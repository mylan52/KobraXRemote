# Kobra X Slicer — Raspberry Pi 5 / Home Assistant OS

Add-on Home Assistant ARM64. Il embarque OrcaSlicer 2.5.4 et récupère le bundle de profils officiel Anycubic depuis le dépôt OrcaSlicer. Le profil machine ciblé est **Anycubic Kobra X 0.4 nozzle**.

## Installation

Le dépôt contient le manifeste `repository.yaml` à sa racine et le dossier d'add-on `kobra_slicer/`. Ajouter le dépôt GitHub à la boutique des add-ons Home Assistant, actualiser, puis installer **Kobra X Slicer**.

Dans la configuration de l'add-on, définir un jeton API long et aléatoire (obligatoire), puis démarrer l'add-on. Ne pas publier le port 8098 sur Internet. Accès depuis le téléphone uniquement par Tailscale.

Données persistantes dans `/share/kobra_slicer`.

## API

Toutes les routes sauf `GET /health` exigent `Authorization: Bearer <api_token>`.

- `GET /health` : disponibilité du moteur et état du profil.
- `GET /api/profiles` : profils de couche et filaments disponibles.
- `POST /api/models` : import multipart STL/3MF.
- `POST /api/jobs/{id}/slice` : tranchage.
- `GET /api/jobs/{id}` : état et statistiques.
- `GET /api/jobs/{id}/gcode` : téléchargement G-code.

## Validation obligatoire

Le profil officiel OrcaSlicer est fourni, mais l'image ARM64 doit encore être construite et le CLI testé sur le Raspberry Pi 5. Effectuer un premier tranchage de test, vérifier le G-code et contrôler les dimensions, le démarrage, les températures et les macros avant de lancer une impression réelle. Le logiciel ne peut pas valider à distance la mécanique ni le firmware de l'imprimante.
