# 18: Copie locale de l'invité

**What to build:** l'invité garde toujours le travail de la session dans un `.sh3d` à lui, écrit à l'arrivée, régulièrement et à toute déconnexion, qu'il garde comme une maison ordinaire après la session. Spec : [../../sync-temps-reel/spec.md](../../sync-temps-reel/spec.md), module 9 ; [ticket 07 de la carte](../../sync-temps-reel/issues/07-copie-locale-invite.md).

**Blocked by:** 04, 16

**Status:** ready-for-agent

- [ ] Chemin : `<Documents>/Sweet Home 3D Realtime/<nom du fichier de l'hôte ou « Maison partagée »> <AAAA-MM-JJ HHhMM>.sh3d`, suffixe ` (2)`… en cas de collision, jamais rien d'écrasé ; Documents selon l'OS (`FileSystemView` sous Windows, `~/Documents` sinon `~` ailleurs)
- [ ] L'état complet porte le nom du fichier de l'hôte ; à l'arrivée, `setName`, première écriture, ajout aux maisons récentes
- [ ] Toute opération distante appliquée marque la maison modifiée, chez l'hôte comme chez l'invité
- [ ] Toutes les 5 min si modifiée : clone et `setModified(false)` dans l'EDT, `HomeRecorder.writeHome` hors de l'EDT dans un fichier temporaire du même dossier, renommage atomique ; sur un échec, la bascule du ticket 16 est refaite et l'écriture retentée au tick suivant
- [ ] Écriture immédiate quand la session se termine sans fermer la fenêtre ; écriture synchrone dans `destroy()` à la fermeture ou à la sortie de SH3D
- [ ] Ctrl+S et « Enregistrer sous » non interceptés ; la récupération automatique de SH3D laissée telle quelle
- [ ] Après la session, la fenêtre est une maison ordinaire
- [ ] Tests : nom et collision, écriture atomique, échec d'écriture qui garde la maison modifiée
