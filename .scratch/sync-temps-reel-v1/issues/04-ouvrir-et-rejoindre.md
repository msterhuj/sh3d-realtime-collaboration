# 04: Ouvrir au réseau et rejoindre depuis Sweet Home 3D

**What to build:** le ticket 03 devient utilisable dans Sweet Home 3D : l'hôte ouvre sa maison au réseau depuis le menu « Session », un invité la rejoint par `IP:port` dans une nouvelle fenêtre, et un meuble déplacé dans une instance bouge dans l'autre. Spec : [../../sync-temps-reel/spec.md](../../sync-temps-reel/spec.md), modules 9 et 10, « Cycle de vie d'une session » ; [ticket 17 de la carte](../../sync-temps-reel/issues/17-ux-session.md), [ticket 09](../../sync-temps-reel/issues/09-arrivee-et-reconnexion.md).

**Blocked by:** 03

**Status:** ready-for-agent

- [x] Menu « Session » avant Aide : « Ouvrir au réseau… » / « Fermer au réseau » (une action dont le libellé change), « Rejoindre… », « Quitter la session » (invité seulement) ; rien dans la barre d'outils
- [x] Dialogue d'ouverture : nom affiché, port (7654 par défaut, mémorisé) ; un port occupé ramène au dialogue
- [x] Après l'ouverture, un dialogue liste les IPv4 non locales en `IP:port` avec « Copier », celle de Tailscale (100.64/10) étiquetée, et un avertissement sur le pare-feu
- [x] Dialogue « Rejoindre » : nom affiché, `IP:port` (5 dernières adresses, 7654 si le port manque) ; connexion abandonnée au bout de 10 s
- [x] « Rejoindre » ouvre une nouvelle fenêtre (`HomeController.newHome()`) avec un dialogue de progression et « Annuler » ; une arrivée annulée ou coupée ferme la fenêtre avec un message
- [x] Exécuteur EDT réel ; une session par fenêtre ; « Ouvrir au réseau » inactif dans une fenêtre déjà en session
- [x] Nom affiché prérempli du dernier nom, sinon `user.name` ; préférences du plugin (nom, port, adresses), jamais le mot de passe
- [x] `ResourceBundle` français et anglais selon `UserPreferences.getLanguage()`, anglais par défaut
- [ ] Démo manuelle sur deux instances lancées par la tâche Gradle, y compris rejoindre sa propre maison sur 127.0.0.1

## Comments

- Démo manuelle non faite : `runTwoInstances` lance bien les deux instances avec le plugin chargé (journaux sans erreur), mais ouvrir, rejoindre et déplacer à la main reste à un humain (`docs/checklist-manuelle.md`, sections « Menu « Session » » et « Dialogues »). Le même parcours est automatisé entre deux vraies fenêtres SH3D d'une même JVM (`SessionWindowsTest`).
- Le nom affiché de l'hôte est mémorisé mais pas encore transmis : le protocole ne le porte pas avant le ticket 05 (`WELCOME`) et la barre du ticket 20.
- « Quitter la session » et « Fermer au réseau » agissent sans confirmation ni copie locale (tickets 18 et 20). Une coupure après l'arrivée rend la fenêtre ordinaire avec un message simple, en attendant la reconnexion (ticket 19) et le dialogue de fin subie (ticket 20).
- Hôte injoignable : message avec l'adresse et quoi vérifier, puis dialogue « Rejoindre » rouvert prérempli, déjà fait ici (case d'interface du ticket 05, pour la partie « hôte injoignable »).
- La nouvelle fenêtre ne s'ouvre qu'au `WELCOME` de l'hôte : la connexion et la poignée de main (10 s au plus) se font derrière un dialogue avec « Annuler » dans la fenêtre qui rejoint ; un hôte injoignable, muet, un mot de passe faux ou une autre version n'ouvrent donc aucune fenêtre.
- Le `Home` de la nouvelle fenêtre est créé avec la hauteur des murs de l'hôte, reçue dans le `WELCOME` (`wallHeight` est `final`) : `newHome()` la prend des préférences, réglées le temps de l'appel.
