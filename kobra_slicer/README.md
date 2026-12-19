# Kobra X Slicer — add-on local Home Assistant OS (Raspberry Pi 5)

Le service embarque OrcaSlicer 2.5.4 et les profils officiels Anycubic, dont **Anycubic Kobra X 0.4 nozzle**. Il expose une API privée sur le port TCP 8098.

## Installation sur Home Assistant OS

**Important : le dépôt GitHub KobraXRemote est privé.** Home Assistant Supervisor ne peut pas cloner ce dépôt privé depuis la boutique d'add-ons sans authentification. Ne pas essayer d'ajouter directement cette URL comme dépôt personnalisé.

Installer le dossier comme add-on local :

1. Copier le dossier complet `kobra_slicer` dans le dossier `/addons/` de Home Assistant, de façon à obtenir `/addons/kobra_slicer/config.yaml`, `Dockerfile`, `build.yaml`, `run.sh` et `server/main.py`.
2. Dans Home Assistant, ouvrir **Paramètres → Add-ons → Boutique des add-ons**, puis utiliser le menu en haut à droite et **Recharger**.
3. Ouvrir la section des add-ons locaux, sélectionner **Kobra X Slicer**, puis installer.
4. Dans la configuration, définir un jeton API aléatoire long (au moins 32 caractères) et conserver exactement le même jeton dans l'application Android.
5. Démarrer l'add-on. La première construction de l'image peut prendre un certain temps sur le Raspberry Pi 5.
6. Depuis le téléphone connecté à Tailscale, l'URL de l'API est `http://100.119.86.121:8098` si l'adresse Tailscale du Home Assistant n'a pas changé.

Ne pas créer de redirection de port sur la box Internet. Le port 8098 est en HTTP et doit rester accessible uniquement depuis le réseau privé/Tailscale de confiance. Le point de santé `GET /health` est sans authentification ; toutes les routes `/api/*` exigent `Authorization: Bearer <api_token>`.

Les fichiers persistants sont conservés dans `/share/kobra_slicer`.

## Installation de l'identité TLS Anycubic (lecture seule)

La lecture d'état MQTT de la Kobra X nécessite le certificat client installé par Anycubic Slicer Next sur un PC Windows. Le dépôt fournit le script PowerShell 5.1 `tools/windows/import_anycubic_certificate.ps1` :

1. Installer et ouvrir Anycubic Slicer Next au moins une fois sur le PC Windows où il est déjà configuré.
2. Vérifier que le PC et le Raspberry Pi sont connectés à Tailscale.
3. Télécharger le script depuis le dépôt privé et l'exécuter dans Windows PowerShell (pas besoin de copier/coller le certificat ou la clé dans une conversation).
4. Saisir l'adresse Tailscale du module, puis le jeton API configuré dans l'add-on. Le jeton est demandé en saisie sécurisée.
5. Le script extrait localement les blocs PEM de `cloud_mqtt.dll`, les transmet uniquement à l'API authentifiée sur le réseau privé et le serveur vérifie la paire certificat/clé avant de l'installer avec des permissions restrictives.

Le script ne déclenche aucune action sur l'imprimante. Ne jamais publier ni partager le fichier de clé privée. Si l'import échoue, ne pas modifier manuellement les certificats : conserver le message d'erreur et diagnostiquer avant de poursuivre.

## API

- `GET /health` : disponibilité du moteur et état des profils (sans authentification).
- `GET /api/profiles` : profils de couche et filaments disponibles (Bearer requis).
- `GET /api/printer/status` : ouverture d'une session MQTT TLS en lecture seule et remontée des températures/état. Requiert les fichiers client Anycubic `anycubic_slicer.pem` et `anycubic_slicer_key.pem` placés localement dans `/share/kobra_slicer/config/`; la clé privée n'est jamais retournée ni journalisée.
- `GET /api/printer/identify` : contrôle HTTP en lecture seule de l'identité LAN (modèle Kobra X 20030, mode LAN), sans récupérer ni exposer le jeton tournant (Bearer requis). L'adresse IPv4 privée se règle avec l'option `printer_host` (par défaut `192.168.1.33`).
- `POST /api/models` : import multipart STL/3MF (Bearer requis).
- `POST /api/jobs/{id}/slice` : tranchage (Bearer requis).
- `GET /api/jobs/{id}` : état et statistiques (Bearer requis).
- `GET /api/jobs/{id}/gcode` : téléchargement du G-code (Bearer requis).

## Tests et limites

Le workflow GitHub construit l'image **linux/arm64**, lance l'API, vérifie l'authentification, importe un STL, exécute OrcaSlicer avec le profil Kobra X, puis vérifie et télécharge un G-code non vide. Ce test sous émulation ARM64 valide le logiciel et son API, mais ne remplace pas le test sur le Raspberry Pi 5 réel.

Avant toute impression réelle, vérifier dans OrcaSlicer les dimensions, le plateau, le filament, les températures, le start/end G-code et les macros propres au firmware de l'imprimante. Le premier lancement doit être surveillé. Aucun test CI ne peut valider la mécanique, le firmware ou la connexion physique à la Kobra X.
