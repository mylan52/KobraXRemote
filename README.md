# Kobra X Remote — projet Android natif

Application Android native pour piloter une Anycubic Kobra X via Home Assistant et le VPN Tailscale.

## Compilation en ligne avec GitHub Actions

Aucun Android Studio ni SDK Android à installer sur le PC.

1. Crée un dépôt GitHub vide : https://github.com/new
2. Choisis un nom, par exemple `KobraXRemote`. Pour éviter de publier le code, choisis **Private**.
3. Dans le dépôt, clique sur **Add file → Upload files**.
4. Décompresse cette archive sur ton PC, ouvre le dossier `KobraXRemote`, puis glisse-dépose **tout son contenu** dans GitHub. Il faut notamment conserver le dossier caché `.github` et son fichier `workflows/android-apk.yml`.
5. Clique sur **Commit changes**.
6. Ouvre l'onglet **Actions** du dépôt. Le workflow **Build Kobra X Remote APK** démarre automatiquement. Sinon, ouvre-le et clique sur **Run workflow**.
7. Attends que l'exécution affiche une coche verte. Ouvre l'exécution, puis récupère `KobraXRemote-debug-apk` dans **Artifacts**.
8. Décompresse l'artefact téléchargé : tu trouveras `app-debug.apk`. Transfère-le sur ton Redmi A2 et installe-le. Android peut demander d'autoriser l'installation depuis cette source.

La compilation est effectuée sur GitHub Actions avec Java 17, Gradle 8.9 et Android SDK 35. L'APK généré est une version **debug**, adaptée aux essais et non publiée sur le Play Store. Version actuelle du code : **1.1.1**.

## Configuration de l'application

1. Installer et connecter Tailscale sur le téléphone.
2. Dans l'application, vérifier l'adresse Home Assistant préremplie : `http://100.119.86.121:8123` (port HTTP standard de Home Assistant ; remplacer l'adresse IP si l'adresse Tailscale du Pi a changé). Le trafic HTTP reste protégé par le tunnel chiffré Tailscale : ne pas exposer ce port directement sur Internet.
3. Saisir un jeton d'accès longue durée Home Assistant créé pour cette application. Ne jamais le partager.
4. Appuyer sur **Enregistrer**, puis **Tester / actualiser**.

## Fonctions présentes dans cette première version

- Connexion Home Assistant par API REST avec jeton Bearer.
- Stockage chiffré du jeton sur l'appareil (AndroidX Security / Android Keystore).
- Lecture des états principaux de la Kobra X.
- Pause, reprise, arrêt avec confirmation.
- Contrôle vitesse, lumières, températures cibles et ventilateurs.
- Sélection et validation des fichiers G-code (.gcode/.gco), puis envoi via l'API OctoPrint exposée par l'intégration Anycubic. Les projets 3MF doivent être tranchés dans le slicer avant envoi.
- Tentative d'affichage d'un instantané caméra Home Assistant.

## Important avant le premier lancement d'impression

Le fichier doit déjà être tranché pour la Kobra X. L'envoi utilise l'API OctoPrint compatible de l'intégration, route `POST /api/files/local`, avec `select=true` et `print=true`. L'option « Allow slicer uploads » doit être activée dans la configuration de l'intégration. Le démarrage de l'impression depuis ce client reste à valider sur l'imprimante réelle : faire le premier essai sous surveillance et vérifier le comportement avant toute impression longue.

## Limites de cette archive

Le dépôt contient le **code source et le workflow de compilation**. Chaque commit sur `main` déclenche une nouvelle compilation ; l'APK est disponible dans les artefacts GitHub Actions pendant 14 jours. Le workflow n'utilise aucun secret GitHub et ne nécessite pas d'y enregistrer le jeton Home Assistant : le jeton est saisi directement dans l'application sur le téléphone.
