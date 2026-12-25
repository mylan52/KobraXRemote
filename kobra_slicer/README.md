# Kobra X Remote - Slicer — add-on local Home Assistant OS (Raspberry Pi 5)

[![Ajouter le dépôt à Home Assistant](https://my.home-assistant.io/badges/supervisor_add_addon_repository.svg)](https://my.home-assistant.io/redirect/supervisor_add_addon_repository/?repository_url=https%3A%2F%2Fgithub.com%2Fmylan52%2FKobraXRemote)

Le service embarque OrcaSlicer 2.5.4 et les profils officiels Anycubic, dont **Anycubic Kobra X 0.4 nozzle**. Il expose une API privée sur le port TCP 8098.

> **Important :** le bouton ouvre la boîte de dialogue officielle d'ajout de dépôt Home Assistant. Le dépôt GitHub est public et peut être ajouté à la boutique Home Assistant. Si l'add-on reste installé localement depuis `/addons/kobra_slicer`, Home Assistant ne suit toutefois pas ses commits comme une installation issue de la boutique.

## Installation sur Home Assistant OS

Le dépôt GitHub `mylan52/KobraXRemote` est public et peut être ajouté comme dépôt personnalisé dans la boutique Home Assistant. Un add-on déjà installé depuis `/addons/kobra_slicer` reste toutefois un add-on local ; Home Assistant ne le convertit pas automatiquement en installation suivie par le dépôt.

Installer le dossier comme add-on local :

1. Copier le dossier complet `kobra_slicer` dans le dossier `/addons/` de Home Assistant, de façon à obtenir `/addons/kobra_slicer/config.yaml`, `Dockerfile`, `build.yaml`, `run.sh` et `server/main.py`.
2. Dans Home Assistant, ouvrir **Paramètres → Add-ons → Boutique des add-ons**, puis utiliser le menu en haut à droite et **Recharger**.
3. Ouvrir la section des add-ons locaux, sélectionner **Kobra X Remote - Slicer**, puis installer.
4. Dans l’application Android, renseigner un jeton d’accès longue durée Home Assistant valide ; le slicer le vérifie auprès de l’API Core. L’ancien jeton propre au slicer n’est plus utilisé.
5. Vérifier l’option `ha_api_url` dans les réglages de l’add-on (adresse Core de Home Assistant, par exemple `http://homeassistant:8123/api/` ou l’adresse LAN privée et le port réellement utilisés). L’ancienne adresse est conservée par défaut pour les installations existantes. Démarrer l'add-on. La première construction de l'image peut prendre un certain temps sur le Raspberry Pi 5.
6. Depuis le téléphone connecté à Tailscale, renseigner l’adresse Tailscale de **votre** Home Assistant, avec le port `8098`, dans le champ URL du slicer.

Ne pas créer de redirection de port sur la box Internet. Le port 8098 est en HTTP et doit rester accessible uniquement depuis le réseau privé/Tailscale de confiance. Le point de santé `GET /health` est sans authentification ; toutes les routes `/api/*` exigent `Authorization: Bearer <jeton_home_assistant>` et le serveur refuse tout jeton de moins de 32 caractères et ne suit pas les redirections lors de la validation.

L’option `ha_api_url` accepte une URL HTTP(S) de confiance vers votre instance Home Assistant (racine ou `/api/`). N’y saisissez ni jeton, ni identifiant, ni mot de passe ; ne redirigez jamais les jetons vers un serveur public non approuvé. Une URL mal formée déclenche une erreur 503 explicite sans requête réseau.

Les fichiers persistants sont conservés dans `/share/kobra_slicer`. Les tâches de tranchage inactives sont automatiquement supprimées après 14 jours sans accès ; consulter, trancher ou télécharger une tâche renouvelle ce délai. Cela évite l'accumulation indéfinie de modèles et de G-code sur le stockage du Raspberry Pi.

L'application Android peut enregistrer jusqu'à 12 profils de connexion chiffrés. Pour plusieurs imprimantes, chaque profil doit pointer vers le service slicer approprié et un jeton valide pour l’instance Home Assistant correspondante. Le champ `printer_host` est réservé à une future télémétrie sécurisée ; il reste facultatif et n'est pas utilisé tant que les endpoints LAN Anycubic sont désactivés. Le module actuel ne gère qu'une instance d'add-on par imprimante.

## Certificat client Anycubic — préparation facultative

Le dépôt conserve un script PowerShell 5.1 `tools/windows/import_anycubic_certificate.ps1` pour préparer localement l'identité client d'Anycubic Slicer Next. **Cette identité n'active pas la télémétrie dans la version actuelle** : le bootstrap préalable des identifiants MQTT utilise un endpoint HTTP non chiffré, donc la connexion reste désactivée par sécurité. L'import du certificat est facultatif et ne doit pas être interprété comme une activation du statut LAN.

1. Installer et ouvrir Anycubic Slicer Next au moins une fois sur le PC Windows où il est déjà configuré.
2. Vérifier que le PC et le Raspberry Pi sont connectés à Tailscale.
3. Télécharger le script depuis le dépôt GitHub et l'exécuter dans Windows PowerShell (pas besoin de copier/coller le certificat ou la clé dans une conversation).
4. Saisir l'adresse IPv4 Tailscale du module (100.64.0.0/10), puis le jeton longue durée Home Assistant utilisé dans Any Remote. Depuis le SSO (version 0.6.2), l'API du slicer valide directement ce jeton auprès de Home Assistant : l'ancien jeton API propre au slicer ne fonctionne plus. Le script refuse les noms DNS, les adresses publiques et les IP LAN ordinaires avant de demander le jeton. Le jeton est demandé en saisie sécurisée.
5. Le script extrait localement les blocs PEM de `cloud_mqtt.dll`, les transmet uniquement à l'API authentifiée sur le réseau privé et le serveur vérifie la paire certificat/clé avant de l'installer avec des permissions restrictives.

Le script ne déclenche aucune action sur l'imprimante. Ne jamais publier ni partager le fichier de clé privée. Il n'est pas nécessaire de lancer ce script pour utiliser le tranchage et le téléchargement du G-code. Même après import, les endpoints de statut restent désactivés tant qu'un bootstrap chiffré et authentifié n'a pas été démontré.

## API

- `GET /health` : disponibilité du moteur, état des profils, version de l'add-on et état de l'auto-updater (sans authentification). Aucun identifiant GitHub ni SHA privé n'est exposé.
- `GET /api/profiles` : profils de couche et filaments disponibles (Bearer requis).
- `GET /api/printer/status` : volontairement désactivé (HTTP 503). Le bootstrap des identifiants MQTT utilise actuellement HTTP non chiffré ; la présence d'un certificat MQTT ne protège pas cet échange initial. Aucun identifiant n'est demandé à l'imprimante.
- `GET /api/printer/identify` : volontairement désactivé (HTTP 503). L'endpoint Anycubic `/info` transmet un jeton LAN tournant en HTTP non chiffré ; aucune requête n'est donc envoyée tant qu'un mécanisme de bootstrap authentifié/chiffré n'a pas été vérifié.
- `POST /api/models` : import multipart STL/3MF non vide (Bearer requis). Les fichiers vides reçoivent HTTP 422.
- `POST /api/jobs/{id}/slice` : tranchage (Bearer requis). `plate=0` demande à OrcaSlicer de trancher tous les plateaux du projet 3MF ; une valeur positive cible un plateau précis.
- `GET /api/jobs/{id}` : état, statistiques et liste des G-code par plateau (Bearer requis).
- `GET /api/jobs/{id}/gcode?plate={n}` : téléchargement du G-code du plateau `n` (Bearer requis). Sans paramètre, conserve la compatibilité et renvoie le premier G-code.

## Tranchage multi-plateaux

Le service utilise l'option officielle OrcaSlicer `--slice 0` pour trancher tous les plateaux d'un projet 3MF. Chaque fichier `plate_N.gcode` est indexé dans les métadonnées du travail ; l'application Android affiche ensuite la liste, demande quel plateau préparer, puis permet de basculer vers un autre plateau sans relancer le tranchage. Les fichiers restent séparés : ils ne sont jamais concaténés dans un G-code unique. Le fonctionnement doit être validé sur un projet 3MF multi-plateaux réel avec le profil de l'imprimante cible avant toute impression. Attention : les opérations de transformation préparées dans l'aperçu Android exportent un maillage aplati et peuvent supprimer la répartition des plateaux ; l'application affiche un avertissement et recommande de trancher le 3MF original sans transformation pour conserver sa structure.

## Tests et limites

Le workflow GitHub, déclenché manuellement (`workflow_dispatch`), construit l'image **linux/arm64**, lance l'API, vérifie l'authentification, importe un STL, exécute OrcaSlicer avec le profil Kobra X, puis vérifie et télécharge un G-code non vide. Ce test sous émulation ARM64 valide le logiciel et son API, mais ne remplace pas le test sur le Raspberry Pi 5 réel.

Avant toute impression réelle, vérifier dans OrcaSlicer les dimensions, le plateau, le filament, les températures, le start/end G-code et les macros propres au firmware de l'imprimante. Le premier lancement doit être surveillé. Aucun test CI ne peut valider la mécanique, le firmware ou la connexion physique à la Kobra X.


## Mises à jour automatiques depuis GitHub

La version actuelle confie les mises à jour du conteneur à Home Assistant Supervisor ; le serveur n’exécute plus l’ancien processus d’auto-mise à jour GitHub. Les données de travail restent dans `/share/kobra_slicer`.

Options conservées pour compatibilité avec les installations anciennes (l’auto-updater n’est pas démarré par le script actuel) :
- `auto_update` : option historique désactivée par défaut ; elle ne déclenche pas l’ancien auto-updater dans la version actuelle.
- `github_token`, `update_branch` et `update_interval_hours` : options historiques non utilisées par le démarrage actuel.
- `max_upload_mb` : taille maximale d'un modèle (200 Mo par défaut, plage autorisée de 1 à 2000 Mo). La fréquence de mise à jour est limitée à 1–168 heures.

Ne jamais exposer le port 8098 sur Internet. Le jeton GitHub n’est pas requis pour le fonctionnement courant du slicer.

### Disposition et sélection d’un plateau

Le JSON de `POST /api/jobs/{job_id}/slice` accepte `arrange` (booléen, par défaut `true`) et `plate` (0 pour tous, 1–99 pour un plateau). Avec `arrange: false`, le moteur reçoit `--arrange 0` sans repositionnement Z forcé. Une sélection précise échoue si les fichiers G-code ne correspondent pas exclusivement au numéro demandé. La réponse confirme `arrange` et `requested_plate`; `GET /health` expose `capabilities.arrangement_option` et `capabilities.selective_plate`. Les profils Any Control restent appliqués au projet.
