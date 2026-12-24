# Any Remote

[![Ajouter le dépôt à Home Assistant](https://my.home-assistant.io/badges/supervisor_add_addon_repository.svg)](https://my.home-assistant.io/redirect/supervisor_add_addon_repository/?repository_url=https%3A%2F%2Fgithub.com%2Fmylan52%2FKobraXRemote)

Application Android Any Remote + add-on Home Assistant pour préparer des fichiers d'impression destinés à l'Anycubic Kobra X, avec OrcaSlicer exécuté localement sur un Raspberry Pi 5.

> **État actuel :** le tranchage et le téléchargement du G-code sont disponibles. L'application Android peut aussi envoyer un G-code déjà tranché à la Kobra X via l'API OctoPrint de l'intégration Anycubic dans Home Assistant. Le module OrcaSlicer du Raspberry Pi ne commande jamais directement l'imprimante par le protocole LAN Anycubic. Le premier lancement doit être surveillé physiquement.

## Architecture

- **Application Android** : contrôle Home Assistant, préparation des modèles, accès au service de tranchage, téléchargement et envoi sécurisé du G-code via Home Assistant.
- **Add-on Home Assistant OS** (dossier `kobra_slicer/`) : API privée sur le port TCP 8098, moteur OrcaSlicer 2.5.4 et profils Anycubic, dont le profil Kobra X 0,4 mm.
- **Réseau** : accès prévu via le réseau privé/Tailscale. Le port 8098 utilise HTTP ; ne pas l'exposer sur Internet et ne pas créer de redirection de port sur le routeur.

Le guide d'installation, la configuration, les routes API et les limites de sécurité du module sont décrits dans [kobra_slicer/README.md](kobra_slicer/README.md).

> **Important :** ce bouton ouvre la boîte de dialogue officielle d'ajout de dépôt Home Assistant avec l'URL préremplie. Le dépôt GitHub étant privé, Supervisor ne peut pas le cloner directement : l'ajout ne fonctionnera qu'après publication du dépôt ou mise à disposition d'un dépôt public dédié.

## Fonctions disponibles

- Import de modèles STL et 3MF dans le service.
- Sélection des profils de processus et de filament disponibles.
- Tranchage avec OrcaSlicer sur le Raspberry Pi.
- Consultation de l'état d'une tâche et de ses statistiques.
- Téléchargement du G-code généré vers le téléphone, puis enregistrement local.
- Envoi d'un fichier `.gcode` ou `.gco` déjà tranché via `POST /api/files/local` de l'API OctoPrint exposée par l'intégration Anycubic dans Home Assistant, avec sélection et démarrage après confirmation explicite.
- Surveillance Home Assistant en arrière-plan via un service Android au premier plan : perte/rétablissement de connexion, fin d'impression, état d'erreur et capteur de fin de filament facultatif. Android 15 peut limiter la durée quotidienne d'un service de type synchronisation ; l'application signale son interruption.
- Widget Android de statut/progression, thèmes sombre et clair, disposition tablette et icône dédiée.
- Jusqu'à 12 profils de connexion multi-imprimantes. Chaque profil mémorise l'adresse Home Assistant, son jeton, l'URL du service slicer et son jeton API dans les préférences chiffrées Android. Chaque profil doit pointer vers un service slicer configuré pour son imprimante.
- Caméra Home Assistant configurable par identifiant d'entité, aperçu vidéo plein écran, instantané local, timelapse GIF, galerie, analyse visuelle ponctuelle par Ollama local compatible vision, alerte facultative de changement visuel important (échantillonnage toutes les 5 minutes) et analyse IA locale planifiée toutes les 10 minutes pendant l'impression. Ces alertes sont indicatives, optionnelles et ne commandent jamais l'imprimante.
- Bibliothèque privée STL/3MF/G-code avec import, recherche, filtres, miniatures, historique et assemblage côte à côte de plusieurs STL.
- Aperçu G-code passif avec navigation par couche, simulation et affichage séparé des segments de supports.
- Réglages slicer courants : profils de qualité et filament, températures, hauteur de couche, remplissage/motif, parois, couches supérieures/inférieures, supports automatiques normaux/arborescents, angle, style, espacement et facteur de vitesse. Profils personnalisés, comparaison de remplissages et estimation de durée/filament/coût.
- Authentification de l'API du slicer par jeton Bearer d'au moins 32 caractères aléatoires.
- Historique local des événements d'impression, statistiques observées, échantillons de température et estimation de l'heure de fin. Export JSON des événements et échantillons de télémétrie, sans identifiants.
- Graphiques hors ligne de l'historique des températures de buse et de plateau.
- Alertes de première couche et de progression possiblement bloquée ; les alertes restent informatives et ne déclenchent aucune action automatique.
- Préférences de notification indépendantes par profil d'imprimante : fin d'impression, anomalie, connexion, filament, première couche, progression bloquée, changement caméra et anomalie visuelle IA. Elles sont respectées par la surveillance en arrière-plan.
- Plage silencieuse configurable (horaires personnalisés ou 22:00–07:00) ; les anomalies imprimante restent prioritaires. Les alertes affichées lorsque l'application est ouverte respectent également cette plage ; les alertes d'anomalie restent prioritaires.
- Vue globale multi-imprimantes en lecture seule, détection des machines indisponibles et affectation proposée d'un G-code à une imprimante libre après confirmation.
- File d'attente locale de G-code avec ajout depuis la bibliothèque et envoi manuel confirmé.
- Gestion du stock de filament (matière, couleur, poids restant et prix), avec prix réutilisé dans les estimations de coût.
- Galerie locale des instantanés caméra et commande groupée de l'éclairage caméra/enceinte.
- Sauvegarde/restauration chiffrée par mot de passe des profils et paramètres de connexion (AES-GCM, dérivation PBKDF2). Le mot de passe n'est pas récupérable.
- Assistant de configuration, centre de composants/mises à jour de l'add-on, diagnostic réseau copiable ou exportable sans divulguer les jetons.
- Mode hors ligne explicite : coupe la surveillance et bloque les connexions Home Assistant, slicer, multi-imprimantes et IA locale, tout en conservant l'accès aux profils, historiques et fichiers locaux.
- Verrouillage facultatif des commandes sensibles par PIN (PBKDF2 dans les préférences Android chiffrées), couvrant commandes imprimante, réglages vitesse/température/ventilateurs et envoi/démarrage des G-code. Le code n'est pas récupérable ; son changement ou sa désactivation nécessite le code actuel.
- Comparaison côte à côte des profils slicer personnalisés et duplication des profils imprimante.

Pour autoriser l'envoi depuis l'application, activer « Allow slicer uploads » dans la configuration de l'intégration Anycubic. Seuls les fichiers `.gcode` et `.gco` sont acceptés. Le G-code doit être tranché pour la Kobra X. Vérifier le plateau, l'outil, les températures et les macros avant confirmation ; surveiller la première couche et ne jamais lancer une première impression sans surveillance. Le tranchage logiciel ne valide pas à lui seul les paramètres mécaniques, thermiques ou les macros du firmware.

## Préparation et analyse locale des modèles

L'aperçu Android vérifie les limites réelles du volume Kobra X (X/Y ±130 mm, Z 0–260 mm), y compris les décalages de position, et prend en charge les transformations suivantes avant l'envoi au slicer : redimensionnement uniforme ou par axe, dimensions en millimètres, rotations, décalages XYZ, symétries, duplication, mise à plat et sélection d'une face à poser. Les transformations géométriques sont exportées dans un STL temporaire ; les peintures de supports et trous d'inserts utilisent un 3MF OrcaSlicer avec volumes négatifs lorsque nécessaire. Le fichier source reste inchangé.

L'outil de coupe planaire permet de conserver l'un ou l'autre côté d'un plan parallèle aux axes X, Y ou Z, ou d'un plan personnalisé défini par une normale et un décalage, puis d'exporter les deux parties dans la bibliothèque locale. **Les surfaces de coupe ne sont pas refermées automatiquement** : le maillage résultant peut être ouvert et doit être inspecté/réparé dans un outil adapté avant toute impression. L'export STL respecte le même axe et le même côté que l'aperçu.

La peinture des supports utilise les attributs de triangle `paint_supports` reconnus par OrcaSlicer : vert pour forcer un support, rouge pour l'interdire. Chaque tap marque un triangle entier. L'export est un 3MF simplifié reconstruit à partir du maillage préparé ; les métadonnées de projet/couleurs d'un 3MF source ne sont donc pas conservées lorsque cette peinture est utilisée.

Les trous d'inserts peuvent être ajoutés depuis la face supérieure : jusqu'à 12 cylindres verticaux, diamètre 1 à 30 mm et profondeur réglable. Ils sont exportés comme volumes négatifs 3MF OrcaSlicer et soustraits au tranchage ; le maillage de base doit être fermé et manifold. L'aperçu Android affiche les paramètres, mais ne calcule pas la soustraction booléenne en temps réel.

Le texte peut être ajouté en relief ou gravé sur une face supérieure plane. Le relief est construit à partir d'une grille de petits volumes ; la gravure remplace les triangles coplanaires sélectionnés par un fond et des parois. Ce traitement est volontairement limité à la face supérieure plane et ne remplace pas un outil de CAO vectoriel.

Le lecteur 3MF regroupe les maillages directs des objets construits et applique les transformations de placement des éléments de construction. Les assemblages 3MF qui ne contiennent que des références de composants imbriqués peuvent rester partiellement représentés dans l'aperçu ; le fichier 3MF original est conservé pour le tranchage tant qu'aucune transformation n'est demandée.

L'analyse locale fournit les dimensions, le volume, la surface, les arêtes ouvertes, les arêtes non-manifold, les triangles dégénérés ou dupliqués et une estimation heuristique des surplombs/risques. Le nettoyage automatique ne supprime que les triangles dégénérés et dupliqués ; il ne rebouche pas les trous et ne corrige pas les auto-intersections.

La bibliothèque locale conserve les STL, 3MF et G-code importés, avec recherche, filtres, historique, miniatures 3MF intégrées et miniatures STL isométriques générées en arrière-plan puis mises en cache. Elle permet aussi d'assembler plusieurs STL côte à côte dans un nouveau maillage (limite de 500 000 triangles). La mesure à deux points utilise désormais une intersection rayon/triangle pour viser la surface réelle du maillage, avec accrochage au sommet en secours. L'assistant de préparation peut interroger un serveur Ollama local configuré dans l'application. Seules les mesures et statistiques du maillage sont transmises ; le fichier 3D n'est pas envoyé au modèle IA. Le diagnostic visuel ponctuel de la caméra transmet un cliché au même serveur et nécessite un modèle Ollama compatible vision. Ces conseils sont expérimentaux, ne déclenchent aucune action et ne remplacent pas la surveillance de l'impression. Le service et le modèle doivent déjà être installés et accessibles sur le réseau local. Un timelapse capture 12 images sur environ deux minutes et les assemble en GIF exportable. L'aperçu G-code est une visualisation passive : il ne transmet jamais les commandes à l'imprimante.

## Limites de sécurité concernant le LAN Anycubic

Les endpoints de statut MQTT et d'identification LAN sont volontairement désactivés (HTTP 503) : le mécanisme de récupération initiale des identifiants Anycubic utilise actuellement un échange HTTP non chiffré. Le certificat client éventuellement importé ne protège pas cet échange initial.

En conséquence :
- aucune récupération du jeton LAN tournant n'est effectuée ;
- aucune connexion MQTT n'est établie ;
- le module ne propose aucune route pour démarrer, mettre en pause, reprendre ou annuler une impression, chauffer ou déplacer la machine ;
- l'import facultatif du certificat ne réactive pas ces fonctions.

Ne jamais publier les jetons API, certificats privés ou clés privées. Utiliser un jeton API aléatoire d'au moins 32 caractères, le conserver uniquement dans la configuration locale et l'application, et le renouveler immédiatement s'il a été exposé.

L'application refuse les URL HTTP publiques pour Home Assistant et limite l'URL Ollama aux adresses privées, localhost, noms .local ou Tailscale. Les redirections HTTP sont désactivées pour les requêtes HA, slicer et Ollama afin d'éviter de transmettre des jetons ou des clichés vers une autre destination. Home Assistant peut utiliser HTTPS sur un domaine public de confiance.

## Limites fonctionnelles connues

- Le tranchage expose les réglages courants listés plus haut, pas l'intégralité des centaines de paramètres de l'interface OrcaSlicer.
- La peinture manuelle force/bloque des triangles entiers via les attributs 3MF OrcaSlicer ; elle nécessite d'activer les supports automatiques. Le pinceau à rayon (0,5 à 30 mm) sélectionne les centres de triangles proches et de normales compatibles ; il ne dessine pas des structures de supports libres.
- La découpe produit des surfaces ouvertes ; elle ne calcule pas de bouchons polygonaux ni de connecteurs d'assemblage. Les trous d'inserts sont limités à des perçages verticaux depuis le dessus ; les connecteurs géométriques automatiques entre deux parties restent absents.
- L'analyse de risques et les diagnostics IA sont indicatifs. L'analyse IA caméra peut être ponctuelle ou planifiée toutes les 10 minutes si elle est activée ; elle peut manquer un défaut ou produire un faux positif et ne commande jamais l'imprimante. La comparaison d'image toutes les 5 minutes est un indicateur visuel simple.
- Le statut LAN Anycubic direct reste désactivé tant que le bootstrap HTTP non chiffré n'est pas remplacé par un échange authentifié et chiffré.

## Compilation Android et signature de production

Le workflow Codemagic `android-release` et le workflow GitHub Actions [Build Any Remote Release APK](.github/workflows/android-release.yml) produisent un APK Release signé avec une clé de production privée. Ils sont disponibles sur lancement manuel. Le workflow Debug conserve sa clé historique séparée.

Avant le premier build Release, créer une clé de signature dédiée (JKS) sur un poste de confiance, puis configurer les secrets dans Codemagic (variables sécurisées) et/ou GitHub Actions :
- `ANYREMOTE_KEYSTORE_BASE64` : contenu Base64 du fichier JKS ;
- `ANYREMOTE_STORE_PASSWORD` : mot de passe du keystore ;
- `ANYREMOTE_KEY_ALIAS` : alias de la clé ;
- `ANYREMOTE_KEY_PASSWORD` : mot de passe de la clé.

Ne jamais committer le keystore, sa version Base64 ou ses mots de passe. Conserver une sauvegarde hors ligne chiffrée : perdre la clé empêchera les mises à jour signées avec cette identité. Après configuration, télécharger l'artefact `app-release.apk` (Codemagic) ou `AnyRemote-release-apk` (GitHub Actions).

**Migration de signature :** cette clé de production est différente de la clé de débogage utilisée par les APK historiques. Android refusera une installation par-dessus l'ancienne application. Il faudra sauvegarder les données utiles puis désinstaller l'ancienne version avant d'installer le premier APK Release. Les versions Release suivantes pourront ensuite se mettre à jour normalement avec la même clé.

Une signature de production établit une identité cryptographique stable, mais ne peut pas désactiver Play Protect ni garantir l'absence de ses avertissements lors d'une installation manuelle.

## Tests du module ARM64

Le workflow [Kobra X Remote - Slicer ARM64](.github/workflows/kobra-slicer-arm64.yml) construit l'image Linux ARM64 et exécute des tests d'intégration : démarrage de l'API, authentification, import STL, tranchage avec OrcaSlicer et téléchargement du G-code. Les tests de sécurité et d'import de certificat sont également exécutés.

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


## Compilation Android

Le workflow Codemagic `android-debug` reste disponible pour produire l'APK Debug. Les déclenchements automatiques sur push ont été retirés de Codemagic et des workflows GitHub Actions : les compilations et validations ne démarrent que sur lancement manuel (`workflow_dispatch` pour GitHub Actions), au moment choisi par l'utilisateur.
