# 21: Signalements

**What to build:** pendant qu'il édite, le participant est informé de ce qui change sous ses yeux sans qu'il l'ait voulu, toujours avec le nom de l'auteur, sans être interrompu sauf quand son action vient d'être défaite ou que la session se termine. Spec : [../../sync-temps-reel/spec.md](../../sync-temps-reel/spec.md), module 10 ; [ticket 18 de la carte](../../sync-temps-reel/issues/18-signalements.md).

**Blocked by:** 13, 15, 17, 19, 20

**Status:** ready-for-agent

- [x] Trois niveaux : tout au journal ; la barre pour ce qui change sous les yeux ; un dialogue seulement en fin de session ou quand une action de l'utilisateur est défaite
- [x] Zone de message de la barre : dernier message avec icône de niveau ; une info s'efface après 10 s ; un avertissement reste jusqu'au message suivant ou à l'ouverture de la fenêtre « Session » ; compteur des avertissements et erreurs non lus sur le bouton ; un clic ouvre la fenêtre « Session » sur la ligne du journal
- [x] Auteur toujours nommé, avec le nom désambiguïsé qu'il avait, même s'il est parti
- [x] Annulation filtrée : rien si complète ; info si partielle ; avertissement si sans effet ; même règle pour rétablir ; un seul message par Ctrl+Z
- [x] Fenêtre de modification : info pendant qu'elle est ouverte quand un autre modifie un objet sélectionné ; avertissement après OK si l'objet a été supprimé ailleurs ; fusion ordinaire au journal seul
- [x] Refus de conflit qui retire un objet ou remet une valeur visible : un avertissement par objet ; id en double au journal seul
- [x] Arrivées, départs, exclusions : info sans compteur ; empreinte divergente : avertissement avec la mention sur l'annulation ; reconnexion réussie : info avec la même mention ; chez l'hôte, invité coupé pour lenteur : info ; refus prononcés par l'hôte au journal seul
- [x] Tests dans le harnais sur les signalements émis (niveau, auteur, un par objet)

## Comments

- « Après OK » : le cœur ne distingue pas OK d'Annuler (dans les deux cas rien n'est écrit sur l'objet supprimé). Le plugin lit la valeur du `JOptionPane` de la fenêtre modale vue lors de la suppression (toutes les fenêtres de modification de SH3D en sont) : OK → avertissement dans la barre, autre valeur → info au journal seul. Une fenêtre modale sans `JOptionPane` (autre plugin) compte comme OK.
- « Fusion ordinaire au journal seul » : la fusion à la fermeture ne produit pas de ligne à part ; l'info « Alice modifie aussi … ; ses changements restent sur les champs que vous ne touchez pas », au journal, la décrit déjà.
- Conflits : signalés seulement quand l'objet a été supprimé ici par un participant connu (lui, son niveau ou son groupe), une fois par objet supprimé. Un refus qui remet une valeur sur un objet jamais supprimé ici (classe différente, conteneur inconnu de l'hôte seulement) n'est pas signalé : l'auteur n'est pas connu ici. Un retrait par refus de contenu de l'hôte passe par le dialogue de contenu refusé, pas par ce signalement.
- Refus prononcés par l'hôte : une ligne par salve refusée, sauf si elle répète la précédente (les trames d'un glissement).
- Les vérifications à l'écran (icônes, couleurs, reconnexion, divergence, invité lent) sont dans `docs/checklist-manuelle.md`, section « Signalements » ; non faites.
