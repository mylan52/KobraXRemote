# Kobra X Slicer — Raspberry Pi 5

Service API initial pour le tranchage à distance par OrcaSlicer.

IMPORTANT : cette première version technique ne doit pas encore être utilisée pour lancer une impression. Le profil officiel Anycubic Kobra X, ses dépendances machine/process/filament et les options de tranchage doivent être chargés et validés sur un vrai STL/3MF. Le champ profile_ready reste volontairement à false tant que cette étape n'est pas faite.

Le port 8098 doit rester accessible uniquement via le réseau privé Tailscale. Définir un jeton API fort dans les options de l'add-on.

Routes :
- GET /health
- POST /api/models (multipart file)
- POST /api/jobs/{id}/slice (JSON)
- GET /api/jobs/{id}
- GET /api/jobs/{id}/gcode

Données persistantes : /share/kobra_slicer.
