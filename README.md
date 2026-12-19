# KobraXRemote

Projet Android + Home Assistant pour préparer des fichiers d'impression destinés à l'Anycubic Kobra X, avec OrcaSlicer exécuté localement sur un Raspberry Pi 5.

> **État actuel :** le tranchage et le téléchargement du G-code sont disponibles. L'envoi direct du G-code à l'imprimante et les commandes physiques depuis le module de tranchage ne sont pas implémentés. Les essais mécaniques sur une imprimante réelle restent distincts des tests logiciels CI.

## Architecture

- **Application Android** : interface mobile pour accéder au service de tranchage et récupérer le G-code généré.
- **Add-on Home Assistant OS** (dossier `kobra_slicer/`) : API privée sur le port TCP 8098, moteur OrcaSlicer 2.5.4 et profils Anycubic, dont le profil Kobra X 0,4 mm.
- **Réseau** : accès prévu via le réseau privé/Tailscale. Le port 8098 utilise HTTP ; ne pas l'exposer sur Internet et ne pas créer de redirection de port sur le routeur.

Le guide d'installation, la configuration, les routes API et les limites de sécurité du module sont décrits dans [kobra_slicer/README.md](kobra_slicer/README.md).

## Fonctions disponibles

- Import de modèles STL et 3MF dans le service.
- Sélection des profils de processus et de filament disponibles.
- Tranchage avec OrcaSlicer sur le Raspberry Pi.
- Consultation de l'état d'une tâche et de ses statistiques.
- Téléchargement du G-code généré vers le téléphone, puis enregistrement local.
- Authentification de l'API du slicer par jeton Bearer.

Le G-code téléchargé doit être vérifié avant toute utilisation. Le tranchage logiciel ne valide pas à lui seul les paramètres mécaniques, thermiques ou les macros du firmware.

## Limites de sécurité concernant le LAN Anycubic

Les endpoints de statut MQTT et d'identification LAN sont volontairement désactivés (HTTP 503) : le mécanisme de récupération initiale des identifiants Anycubic utilise actuellement un échange HTTP non chiffré. Le certificat client éventuellement importé ne protège pas cet échange initial.

En conséquence :
- aucune récupération du jeton LAN tournant n'est effectuée ;
- aucune connexion MQTT n'est établie ;
- le module ne propose aucune route pour démarrer, mettre en pause, reprendre ou annuler une impression, chauffer ou déplacer la machine ;
- l'import facultatif du certificat ne réactive pas ces fonctions.

Ne jamais publier les jetons API, certificats privés ou clés privées. Utiliser un jeton API long et unique, le conserver uniquement dans la configuration locale et l'application, et le renouveler immédiatement s'il a été exposé.

## Compilation Android

Le workflow [Build Kobra X Remote APK](.github/workflows/android-apk.yml) compile l'APK debug avec Java 17, Gradle 8.9 et Android SDK 35. Il est déclenché par les changements pertinents sur les branches configurées ou manuellement depuis GitHub Actions.

Après une exécution réussie, télécharger l'artefact **KobraXRemote-debug-apk** depuis la page de l'exécution. L'APK debug est destiné aux essais ; ce n'est pas une publication Play Store.

## Tests du module ARM64

Le workflow [Kobra X Slicer ARM64](.github/workflows/kobra-slicer-arm64.yml) construit l'image Linux ARM64 et exécute des tests d'intégration : démarrage de l'API, authentification, import STL, tranchage avec OrcaSlicer et téléchargement du G-code. Les tests de sécurité et d'import de certificat sont également exécutés.

Ces tests valident le comportement logiciel dans l'environnement CI ; ils ne remplacent pas un essai sur le Raspberry Pi et l'imprimante réels.

## Arborescence principale

- `app/` : application Android.
- `kobra_slicer/` : add-on Home Assistant OS, serveur API et moteur OrcaSlicer.
- `tools/windows/` : outils Windows facultatifs, dont le script d'import du certificat.
- `.github/workflows/` : compilation Android, intégration ARM64 et contrôles associés.

## Procédure avant une impression réelle

1. Vérifier le G-code, le profil machine, le filament, le plateau, les températures et les macros propres au firmware.
2. Transférer le fichier par une méthode prise en charge par l'imprimante, indépendamment de ce module.
3. Effectuer le premier essai sous surveillance et rester à proximité de l'arrêt d'urgence.
4. Ne pas considérer une réussite CI ou un tranchage réussi comme une validation de sécurité mécanique.

Voir [le guide du module Home Assistant](kobra_slicer/README.md) pour les détails techniques et les limitations actuelles.
