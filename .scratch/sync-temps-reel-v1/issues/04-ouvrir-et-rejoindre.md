# 04: Ouvrir au réseau et rejoindre depuis Sweet Home 3D

**What to build:** le ticket 03 devient utilisable dans Sweet Home 3D : l'hôte ouvre sa maison au réseau depuis le menu « Session », un invité la rejoint par `IP:port` dans une nouvelle fenêtre, et un meuble déplacé dans une instance bouge dans l'autre. Spec : [../../sync-temps-reel/spec.md](../../sync-temps-reel/spec.md), modules 9 et 10, « Cycle de vie d'une session » ; [ticket 17 de la carte](../../sync-temps-reel/issues/17-ux-session.md), [ticket 09](../../sync-temps-reel/issues/09-arrivee-et-reconnexion.md).

**Blocked by:** 03

**Status:** ready-for-agent

- [ ] Menu « Session » avant Aide : « Ouvrir au réseau… » / « Fermer au réseau » (une action dont le libellé change), « Rejoindre… », « Quitter la session » (invité seulement) ; rien dans la barre d'outils
- [ ] Dialogue d'ouverture : nom affiché, port (7654 par défaut, mémorisé) ; un port occupé ramène au dialogue
- [ ] Après l'ouverture, un dialogue liste les IPv4 non locales en `IP:port` avec « Copier », celle de Tailscale (100.64/10) étiquetée, et un avertissement sur le pare-feu
- [ ] Dialogue « Rejoindre » : nom affiché, `IP:port` (5 dernières adresses, 7654 si le port manque) ; connexion abandonnée au bout de 10 s
- [ ] « Rejoindre » ouvre une nouvelle fenêtre (`HomeController.newHome()`) avec un dialogue de progression et « Annuler » ; une arrivée annulée ou coupée ferme la fenêtre avec un message
- [ ] Exécuteur EDT réel ; une session par fenêtre ; « Ouvrir au réseau » inactif dans une fenêtre déjà en session
- [ ] Nom affiché prérempli du dernier nom, sinon `user.name` ; préférences du plugin (nom, port, adresses), jamais le mot de passe
- [ ] `ResourceBundle` français et anglais selon `UserPreferences.getLanguage()`, anglais par défaut
- [ ] Démo manuelle sur deux instances lancées par la tâche Gradle, y compris rejoindre sa propre maison sur 127.0.0.1
