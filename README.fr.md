# Any Control

<p align="center">
  <strong>Application Android et service de tranchage Home Assistant pour l'Anycubic Kobra X</strong><br>
  Préparez vos modèles 3D, tranchez-les localement avec OrcaSlicer et utilisez les fonctions d'impression prises en charge via Home Assistant.
</p>

<p align="center">
  <strong>Français</strong> · <a href="README.md">English</a>
</p>

<p align="center">
  <img src="https://img.shields.io/badge/plateforme-Android-3DDC84?logo=android&logoColor=white" alt="Android">
  <img src="https://img.shields.io/badge/Home%20Assistant-OS-41BDF5?logo=homeassistant&logoColor=white" alt="Home Assistant OS">
  <img src="https://img.shields.io/badge/trancheur-OrcaSlicer-orange" alt="OrcaSlicer">
  <img src="https://img.shields.io/badge/licence-PolyForm%20Noncommercial-blue" alt="PolyForm Noncommercial">
</p>

[![Ajouter le dépôt à Home Assistant](https://my.home-assistant.io/badges/supervisor_add_addon_repository.svg)](https://my.home-assistant.io/redirect/supervisor_add_addon_repository/?repository_url=https%3A%2F%2Fgithub.com%2Fmylan52%2FKobraXRemote)

> **Fonctionnement actuel :** le service de tranchage peut importer des modèles STL/3MF, les trancher avec OrcaSlicer et fournir le G-code à télécharger. L'application Android peut envoyer un G-code déjà tranché via l'API OctoPrint exposée par l'intégration Anycubic de Home Assistant, après confirmation explicite. L'add-on slicer ne commande **pas** directement l'imprimante par le protocole LAN Anycubic.

## Sommaire

1. [Présentation](#présentation)
2. [Architecture](#architecture)
3. [Fonctionnalités](#fonctionnalités)
4. [Prérequis](#prérequis)
5. [Installation](#installation)
6. [Configuration et sécurité](#configuration-et-sécurité)
7. [Préparation des modèles](#préparation-des-modèles)
8. [Impression et sécurité](#impression-et-sécurité)
9. [Compilation Android et signature](#compilation-android-et-signature)
10. [Tests et limites](#tests-et-limites)
11. [Aperçu de l’interface](#aperçu-de-linterface)
12. [Organisation du dépôt](#organisation-du-dépôt)
13. [Licence](#licence)

---

## Présentation

**Any Control** associe une application Android à un add-on Home Assistant OS. L'add-on exécute OrcaSlicer localement, avec les profils officiels Anycubic, afin de préparer et trancher les modèles depuis un Raspberry Pi ou un autre hôte Home Assistant OS compatible.

Le dépôt contient l'application Android et l'add-on situé dans `kobra_slicer/`. Son guide d'installation, ses options de configuration et la référence de son API sont détaillés dans [kobra_slicer/README.md](kobra_slicer/README.md).

## Architecture

| Composant | Rôle |
|---|---|
| Application Android | Connexion Home Assistant, profils imprimante, préparation des modèles, interface slicer, bibliothèque locale, aperçu G-code et fonctions d'impression prises en charge. |
| Add-on Home Assistant OS (`kobra_slicer/`) | API HTTP privée sur le port TCP `8098`, OrcaSlicer 2.5.4 et profils Anycubic, dont Kobra X avec buse de 0,4 mm. |
| Intégration Home Assistant | Fournit la route d'envoi compatible OctoPrint utilisée par l'application après confirmation de l'utilisateur. |
| Réseau privé | L'API du slicer est destinée au réseau local de confiance ou à Tailscale. Ne pas exposer directement le port `8098` sur Internet. |

## Fonctionnalités

### Application Android

- Connexion à Home Assistant et au service de tranchage configuré.
- Jusqu'à 12 profils de connexion chiffrés pour plusieurs imprimantes et instances slicer.
- Bibliothèque locale privée de modèles STL/3MF avec recherche, filtres, miniatures et historique.
- Inspection des modèles, mesures, statistiques de maillage et outils de préparation.
- Redimensionnement uniforme ou par axe, dimensions en millimètres, rotations, décalages XYZ, symétries, duplication, mise à plat et pose d'une face sur le plateau.
- Découpe planaire, peinture des supports, trous d'inserts et texte en relief/gravure, dans les limites décrites plus bas.
- Réglages slicer : qualité, filament, températures, hauteur de couche, remplissage, parois, couches supérieures/inférieures et supports.
- Affichage des tâches de tranchage, statistiques et fichiers G-code multi-plateaux.
- Lecteur G-code passif avec navigation par couche, simulation et affichage séparé des supports.
- Envoi d'un fichier `.gcode` ou `.gco` déjà tranché via l'intégration Anycubic de Home Assistant, après confirmation explicite.
- Widgets de statut imprimante, thèmes clair/sombre, disposition tablette et notifications facultatives en arrière-plan.
- Aperçu des caméras Home Assistant, instantanés, timelapse GIF local et galerie.
- Analyse caméra informative facultative avec un modèle de vision Ollama hébergé localement ; l'IA ne commande jamais l'imprimante.
- Historique local des événements, échantillons de température, estimations et export JSON.
- Stock de filament, file d'attente G-code locale, préférences de notification, plage silencieuse et verrouillage PIN facultatif des commandes sensibles.
- Export et restauration chiffrés des profils de connexion et paramètres.

### Add-on de tranchage Home Assistant

- Exécute OrcaSlicer 2.5.4 localement.
- Importe les fichiers STL et 3MF et expose les profils de processus et de filament disponibles.
- Tranche les projets et renvoie l'état des tâches, les statistiques et les fichiers G-code.
- Prend en charge les projets 3MF multi-plateaux ; chaque plateau reste un fichier G-code distinct.
- Protège les routes API en validant le jeton Bearer Home Assistant auprès de l’API Core.
- Conserve les tâches et fichiers persistants dans `/share/kobra_slicer`.
- Intègre un mécanisme facultatif de mise à jour depuis le dépôt GitHub public.

## Aperçu de l’interface

Les visuels ci-dessous sont des **reconstitutions illustratives** réalisées à partir du code actuel de l’application Android. Ils présentent les principales rubriques et la navigation ; ce ne sont pas des captures d’écran en direct et les valeurs d’exemple ne correspondent pas à une session réelle de l’imprimante.

| Tableau de bord | Slicer et bibliothèque 3D |
|---|---|
| ![Tableau de bord Any Control — aperçu illustratif](docs/screenshots/dashboard.svg) | ![Slicer Any Control — aperçu illustratif](docs/screenshots/slicer.svg) |

| Caméra et surveillance | Réglages et connexion |
|---|---|
| ![Caméra Any Control — aperçu illustratif](docs/screenshots/camera.svg) | ![Réglages Any Control — aperçu illustratif](docs/screenshots/settings.svg) |

---

## Prérequis

### Application Android

- Un appareil Android compatible.
- Une instance Home Assistant accessible.
- Pour le tranchage, une instance active de l'add-on `kobra_slicer` et un jeton d’accès longue durée Home Assistant valide.
- Une connexion réseau privée de confiance. Tailscale convient à l'accès distant sans exposer publiquement le port du slicer.

### Add-on slicer

- Home Assistant OS prenant en charge les add-ons locaux.
- Hôte ARM64 recommandé ; le Raspberry Pi 5 est la plateforme de référence documentée.
- Espace disque suffisant pour les modèles importés, les fichiers temporaires et le G-code.
- Connectivité réseau entre le téléphone Android et Home Assistant.

## Installation

### Installer l'add-on depuis ce dépôt

1. Ouvrir la boutique des add-ons de Home Assistant.
2. Ouvrir le menu en haut à droite, puis **Dépôts**.
3. Ajouter l'adresse :
   `https://github.com/mylan52/KobraXRemote`
4. Recharger la boutique, rechercher **Kobra X Remote - Slicer**, puis l'installer.
5. Démarrer l’add-on et configurer l’application Android avec un jeton longue durée Home Assistant valide.

[Ajouter ce dépôt à Home Assistant](https://my.home-assistant.io/redirect/supervisor_add_addon_repository/?repository_url=https%3A%2F%2Fgithub.com%2Fmylan52%2FKobraXRemote)

### Installer comme add-on local

Pour une installation locale, copier le dossier complet `kobra_slicer/` dans le dossier `/addons/` de Home Assistant. Le chemin doit notamment contenir `/addons/kobra_slicer/config.yaml`, `Dockerfile`, `build.yaml`, `run.sh` et `server/main.py`.

Ensuite :

1. Ouvrir **Paramètres → Add-ons → Boutique des add-ons**, puis recharger la boutique.
2. Rechercher l'add-on local **Kobra X Remote - Slicer**.
3. Configurer les options de l’add-on.
4. Installer et démarrer l'add-on.
5. Renseigner dans l’application Android l’URL du slicer et le jeton longue durée Home Assistant.

Consulter le [guide complet de l'add-on](kobra_slicer/README.md) pour les options exactes, les routes API, le fonctionnement des mises à jour et les informations relatives au certificat.

## Configuration et sécurité

- L'API du slicer écoute par défaut sur le port TCP `8098`.
- `GET /health` est le point de santé accessible sans authentification.
- Toutes les routes `/api/*` exigent `Authorization: Bearer <jeton_home_assistant>`. L’add-on valide ce jeton auprès de Home Assistant sans suivre les redirections.
- Renseigner l’option `ha_api_url` de l’add-on avec l’URL Core de confiance de votre Home Assistant (racine ou `/api/`) ; les installations existantes conservent leur ancienne valeur par défaut. Ne pas inclure d’identifiants dans cette URL.
- Utiliser un jeton d’accès longue durée Home Assistant (au moins 32 caractères), pas un mot de passe généré pour l’add-on. Ne jamais le committer ni le partager dans des captures d’écran, journaux ou tickets.
- Garder le point d'accès HTTP du slicer sur un réseau local ou Tailscale de confiance. **Ne pas créer de redirection de port Internet et ne pas exposer publiquement le port 8098.**
- Les données persistantes de l'add-on sont conservées dans `/share/kobra_slicer`.
- Le script Windows facultatif d'import du certificat n'est pas nécessaire au tranchage et n'active pas la télémétrie LAN directe.
- Les endpoints de statut et d'identification LAN Anycubic sont volontairement désactivés (HTTP 503). Le mécanisme actuel de récupération des identifiants utilise un échange HTTP non chiffré : l'add-on ne récupère donc pas le jeton LAN tournant et n'établit pas de connexion MQTT.

L'application bloque également les URL HTTP publiques pour Home Assistant et désactive les redirections HTTP automatiques pour les requêtes authentifiées HA, slicer et Ollama, afin de limiter les risques de transmission des identifiants à une autre destination.

## Préparation des modèles

L'aperçu Android vérifie le volume d'impression de la Kobra X (X/Y ±130 mm, Z 0–260 mm), y compris les décalages des objets. Les opérations disponibles comprennent :

- Redimensionnement uniforme ou par axe et dimensions exactes en millimètres.
- Rotation, translation XYZ, symétrie et duplication.
- Pose d'une face sélectionnée sur le plateau et mise à plat.
- Découpe planaire selon X/Y/Z ou un plan personnalisé.
- Peinture des supports avec les attributs 3MF reconnus par OrcaSlicer.
- Trous verticaux pour inserts, exportés comme volumes négatifs 3MF.
- Texte en relief ou gravé sur une face supérieure plane.
- Inspection du maillage, mesures et indicateurs heuristiques de surplombs/risques.

Le modèle source est conservé tant que l'utilisateur n'exporte pas une version préparée. Certaines opérations créent des maillages simplifiés ou temporaires ; lire les limites avant d'utiliser le résultat.

## Impression et sécurité

L'add-on slicer prépare uniquement le G-code. Il ne démarre, ne met en pause, ne reprend, n'arrête, ne chauffe et ne déplace pas l'imprimante via le protocole LAN Anycubic.

Le flux d'envoi pris en charge dans l'application Android utilise l'API compatible OctoPrint exposée par l'intégration Anycubic dans Home Assistant. Pour l'autoriser, activer **Allow slicer uploads** dans la configuration de cette intégration. Seuls les fichiers `.gcode` et `.gco` sont acceptés. Le fichier doit avoir été tranché pour la Kobra X cible.

Avant de confirmer un transfert ou une impression :

1. Vérifier l'imprimante cible et le plateau.
2. Contrôler l'outil, le filament, les températures, le start/end G-code et les macros du firmware.
3. Confirmer que le G-code correspond à l'imprimante et au firmware installés.
4. Surveiller la première couche et rester à proximité de l'arrêt d'urgence.
5. Ne jamais laisser une première impression réelle sans surveillance.

Un test CI réussi ou un tranchage terminé ne valide ni la mécanique, ni le firmware, ni le comportement thermique, ni la connexion physique de l'imprimante.

## Compilation Android et signature

GitHub Actions propose des workflows de compilation Android déclenchés manuellement. Le workflow Release peut produire un APK signé ; le workflow Debug utilise une identité de signature distincte.

Pour configurer la signature de production, créer un keystore JKS dédié sur un ordinateur de confiance et ajouter ces secrets au fournisseur de compilation :

- `ANYREMOTE_KEYSTORE_BASE64` : fichier JKS encodé en Base64.
- `ANYREMOTE_STORE_PASSWORD` : mot de passe du keystore.
- `ANYREMOTE_KEY_ALIAS` : alias de la clé de signature.
- `ANYREMOTE_KEY_PASSWORD` : mot de passe de la clé.

Ne jamais committer le keystore, son contenu Base64 ou ses mots de passe. Conserver une sauvegarde hors ligne chiffrée : perdre la clé empêche les futures mises à jour signées avec la même identité.

**Migration de signature :** la clé de production est différente de l'ancienne clé Debug. Android peut refuser l'installation du premier APK Release par-dessus une version Debug. Sauvegarder les données utiles, désinstaller la version Debug, puis installer l'APK Release. Les versions Release suivantes pourront être mises à jour normalement avec la même clé.

Une signature de production fournit une identité cryptographique stable ; elle ne désactive pas Play Protect et ne garantit pas la disparition des avertissements lors d'une installation manuelle.

## Tests et limites

Le workflow ARM64 construit l'image de l'add-on et teste le démarrage de l'API, l'authentification, l'import STL, le tranchage OrcaSlicer et le téléchargement du G-code. Des contrôles supplémentaires portent sur la sécurité et l'import du certificat.

Les tests CI valident le comportement logiciel dans l'environnement de test. Ils ne remplacent pas un essai sur le véritable hôte Home Assistant et l'imprimante.

Limites connues :

- L'interface slicer Android expose les réglages courants, pas l'intégralité des paramètres OrcaSlicer.
- La peinture des supports marque des triangles entiers ; ce n'est pas un éditeur libre de structures de supports.
- Les découpes planaires ne sont pas refermées automatiquement et ne génèrent pas de connecteurs d'assemblage.
- Les trous d'inserts sont des perçages verticaux depuis la face supérieure et nécessitent un maillage de base fermé et manifold.
- Le relief et la gravure de texte sont limités aux faces supérieures planes.
- Certains projets 3MF constitués uniquement de références de composants imbriqués peuvent être partiellement représentés dans l'aperçu Android. Le 3MF original est conservé pour le tranchage lorsqu'aucune transformation n'est demandée.
- Le nettoyage du maillage supprime les triangles dégénérés et dupliqués ; il ne rebouche pas les trous et ne corrige pas les auto-intersections.
- Les analyses IA et les indicateurs visuels de risque sont informatifs et expérimentaux ; ils peuvent produire des faux positifs ou manquer un défaut.
- La télémétrie LAN Anycubic directe reste désactivée tant que son mécanisme de récupération des identifiants ne peut pas être authentifié et chiffré.

## Organisation du dépôt

- `app/` : application Android.
- `kobra_slicer/` : add-on Home Assistant OS, serveur API et moteur OrcaSlicer.
- `tools/windows/` : utilitaires Windows facultatifs, dont la préparation du certificat.
- `.github/workflows/` : workflows de compilation Android et de test ARM64 de l'add-on.

## Licence

Ce dépôt est distribué sous la licence **PolyForm Noncommercial 1.0.0**. L'utilisation, la modification et la redistribution sont autorisées pour les usages non commerciaux permis par la licence, sous réserve de respecter ses conditions et de conserver les mentions requises.

L'utilisation commerciale n'est pas accordée par cette licence. Consulter le fichier [LICENSE](LICENSE) ou le texte officiel : https://polyformproject.org/licenses/noncommercial/1.0.0.

Copyright (c) 2026 mylan52.

### Projets 3MF et historique des G-code (candidat de développement)

- L’aperçu local résout les assemblages imbriqués et les références vers les fichiers de modèle internes du 3MF. Les transformations et les unités du fichier sont prises en compte. Il s’agit d’un aperçu géométrique de l’ensemble du build, pas d’une simulation de supports, de couleur ou de volumes négatifs.
- Le bouton **Trancher le projet 3MF original** transmet le fichier sans export intermédiaire. Choisis la disposition originale (sans réorganisation forcée), ou l’arrangement automatique, puis tous les plateaux ou un numéro précis ; les plateaux Orca détectés dans les métadonnées sont proposés avec leur nom et nombre d’instances. Les réglages de tranchage Any Control restent appliqués. La conservation de disposition et la sélection ciblée nécessitent un add-on qui expose les nouvelles capacités dans `/health`.
- Après le tranchage, affiche le parcours G-code directement ou enregistre le plateau. L’historique permet de récupérer un plateau sans retrancher, depuis le cache ou le même slicer. Les tranchages interrompus côté téléphone peuvent être retrouvés via leur identifiant de tâche, sans relancer automatiquement OrcaSlicer. Les tâches peuvent expirer après 14 jours d’inactivité. Les anciennes entrées sans serveur vérifiable restent consultables mais ne sont pas téléchargées automatiquement.
