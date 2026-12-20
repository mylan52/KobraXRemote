# Journal des modifications

## 1.1.2 — intégration complète et envoi G-code

- Réunion de l'application Android avancée et de l'add-on Home Assistant OS / OrcaSlicer ARM64 dans la branche principale.
- Conservation de la configuration Home Assistant sur le port 8123 et migration des anciennes adresses enregistrées sur le port 80.
- Rétablissement de l'envoi d'un G-code déjà tranché via l'API OctoPrint de l'intégration Anycubic dans Home Assistant, avec confirmation explicite, contrôle d'extension et limite de taille.
- L'envoi n'utilise pas les endpoints LAN Anycubic non sécurisés ; le module slicer du Pi reste incapable de commander directement les mouvements ou la chauffe.
- Version Android 1.1.2 (versionCode 4).

## 1.1.0 — application Android

- Aperçu STL/3MF OpenGL, transformations XYZ, miroir, duplication, orientation, alignement, dimensions, axes et transparence.
- Découpe selon X/Y/Z ou plan personnalisé, export des deux côtés, trous d'inserts verticaux par volumes négatifs 3MF et préparation de texte en relief/gravure sur face supérieure plane.
- Analyse du maillage, réparation conservatrice, mesure de surface/distance, analyse des surplombs et estimation heuristique des risques.
- Bibliothèque locale STL/3MF/G-code, miniatures, filtres, recherche, historique, assemblage STL et aperçu/simulation G-code.
- Réglages OrcaSlicer courants, profils personnalisés, supports automatiques normaux/arborescents, peinture triangle par triangle des supports forcés/bloqués en 3MF, comparaison de remplissages et statistiques de tranchage.
- Caméra Home Assistant configurable, instantanés, timelapse GIF, analyse visuelle ponctuelle Ollama et assistant local de préparation 3D.
- Surveillance Android en arrière-plan, alertes, widget de statut, thèmes, disposition tablette et jusqu'à 12 profils de connexion chiffrés.
- Validation des destinations réseau, suppression des redirections HTTP et durcissement des jetons API.
- Les transformations sont exportées dans un STL temporaire ; la peinture de supports et les trous d'inserts utilisent un 3MF préparé. Le fichier source est conservé.

## 0.5.0 — add-on Home Assistant OS

- Dépendances Python centralisées et suivies.
- Jeton Bearer d'au moins 32 caractères requis.
- Tests API de refus du statut LAN sans aucun contact de l'imprimante.
- Validation ARM64 d'intégration OrcaSlicer et téléchargement du G-code.
- Le statut LAN Anycubic reste désactivé : le bootstrap actuel utilise HTTP non chiffré.

## Limites connues

- Les coupes restent ouvertes : aucun bouchon polygonal n'est généré automatiquement.
- La peinture manuelle marque des triangles entiers pour forcer ou bloquer les supports ; un pinceau à rayon configurable est disponible, mais pas de structures de supports dessinées librement.
- Les trous d'inserts sont verticaux depuis le dessus et exigent un maillage fermé/manifold ; les connecteurs géométriques automatiques entre deux parties ne sont pas pris en charge.
- Le texte est rasterisé sur une face supérieure plane ; il ne remplace pas un outil de CAO vectoriel.
- L'aperçu 3MF gère les maillages directs et les transformations des éléments de construction, mais pas toutes les hiérarchies de composants imbriqués.
- L'interface expose les réglages slicer courants, pas l'intégralité des paramètres OrcaSlicer.
- Les analyses IA et de risque sont indicatives ; aucun diagnostic ne garantit la réussite d'une impression.
- Aucun test mécanique ou d'impression réelle n'est couvert par la CI.
