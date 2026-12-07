# 21: Signalements

**What to build:** pendant qu'il édite, le participant est informé de ce qui change sous ses yeux sans qu'il l'ait voulu, toujours avec le nom de l'auteur, sans être interrompu sauf quand son action vient d'être défaite ou que la session se termine. Spec : [../../sync-temps-reel/spec.md](../../sync-temps-reel/spec.md), module 10 ; [ticket 18 de la carte](../../sync-temps-reel/issues/18-signalements.md).

**Blocked by:** 13, 15, 17, 19, 20

**Status:** ready-for-agent

- [ ] Trois niveaux : tout au journal ; la barre pour ce qui change sous les yeux ; un dialogue seulement en fin de session ou quand une action de l'utilisateur est défaite
- [ ] Zone de message de la barre : dernier message avec icône de niveau ; une info s'efface après 10 s ; un avertissement reste jusqu'au message suivant ou à l'ouverture de la fenêtre « Session » ; compteur des avertissements et erreurs non lus sur le bouton ; un clic ouvre la fenêtre « Session » sur la ligne du journal
- [ ] Auteur toujours nommé, avec le nom désambiguïsé qu'il avait, même s'il est parti
- [ ] Annulation filtrée : rien si complète ; info si partielle ; avertissement si sans effet ; même règle pour rétablir ; un seul message par Ctrl+Z
- [ ] Fenêtre de modification : info pendant qu'elle est ouverte quand un autre modifie un objet sélectionné ; avertissement après OK si l'objet a été supprimé ailleurs ; fusion ordinaire au journal seul
- [ ] Refus de conflit qui retire un objet ou remet une valeur visible : un avertissement par objet ; id en double au journal seul
- [ ] Arrivées, départs, exclusions : info sans compteur ; empreinte divergente : avertissement avec la mention sur l'annulation ; reconnexion réussie : info avec la même mention ; chez l'hôte, invité coupé pour lenteur : info ; refus prononcés par l'hôte au journal seul
- [ ] Tests dans le harnais sur les signalements émis (niveau, auteur, un par objet)
