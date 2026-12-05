# Prototype : synchroniser le déplacement d'un meuble sans écho

Type: prototype
Status: resolved
Blocked by:

## Question

Un plugin jetable (stdlib Java 8 uniquement) permet-il, entre un hôte et un invité Sweet Home 3D 7.6.1 :

1. que l'invité reçoive le plan de l'hôte en rejoignant ;
2. qu'un déplacement de meuble soit diffusé en continu dans les deux sens, sans écho ni boucle ;
3. que Ctrl+Z n'annule que ses propres actions, et que l'annulation soit diffusée ;
4. que deux participants tirant le même meuble en même temps convergent vers le même état ;

et qu'est-ce qui casse ? Murs, assets importés, mot de passe : hors prototype. Le verdict doit dire pour chaque point : validé, validé avec contournement (lequel), ou invalidé.

Note (ticket 04) : appliquer une opération distante déclenche des réactions locales de SH3D (ex. tailles `*InPlan` recalculées) ; vérifier qu'elles restent couvertes par la suppression d'écho et ne repartent pas.

## Answer

**Verdict : le risque principal est levé.** Prototype et logs : branche `prototype/deplacement-meuble` (commit `a0a317d`, jamais fusionnée), dossier `prototype/deplacement-meuble/` (README, `logs/`). Testé sur Sweet Home 3D 7.6.1, deux instances sur la même machine, plus un test sans interface (`proto.Smoke`, hôte + 2 invités).

Mécanisme validé : l'hôte numérote chaque opération (la sienne ou celle d'un invité) et la rediffuse à tous, émetteur compris (acquittement). L'invité applique ses modifications tout de suite et ignore les valeurs distantes d'une propriété qu'il a écrite tant que l'hôte ne l'a pas acquittée. Les opérations reçues sont appliquées sur l'EDT sous un drapeau que les listeners respectent, et hors de l'`UndoableEditSupport`. Envoi regroupé toutes les 30 ms, par groupe de propriétés (position, taille, nom, couleur).

1. Arrivée : **validé**. L'invité reçoit les meubles de l'hôte (sérialisation Java des `HomePieceOfFurniture`, id conservé).
2. Mouvement continu sans écho : **validé**. ~500 opérations dans chaque sens, aucune boucle, aucune réaction de SH3D rediffusée.
3. Annuler/refaire : **validé** (confirmé par l'utilisateur en test manuel, non tracé dans les logs). Les opérations reçues n'entrent pas dans la pile locale. SH3D annule un déplacement de façon relative (`-dx, -dy`), donc Ctrl+Z n'écrase pas un déplacement fait entre-temps par un autre.
4. Conflit : **validé**. Glissements concurrents hôte/invité : 548 valeurs distantes ignorées le temps de l'acquittement, puis même état des deux côtés. Le test sans interface (3 participants, 300 déplacements concurrents, ajout et suppression concurrents) converge, et la suppression l'emporte.

Découvertes :
- **Fenêtres de modification** : au clic sur OK, la fenêtre réécrit toutes ses valeurs telles qu'elles étaient à son ouverture. Un déplacement fait entre-temps par un autre est annulé. Voir le ticket 10.
- `applicationMinimumVersion` doit valoir `7.4` : SH3D 7.6.1 se déclare 7.4 aux plugins (`Home.CURRENT_VERSION = 7400`).
- Deux instances sur une machine : `com.eteks.sweethome3d.singleInstance=false` et des `preferencesFolder`/`applicationFolders` distincts (via `JAVA_TOOL_OPTIONS` sur le lanceur de l'app).
- Des `NoSuchMethodError` sur `GestureHandler` (gestes du trackpad, thread AppKit) apparaissent dans SH3D. Ils viennent de l'application, pas du plugin (non vérifié sans plugin).

Non couvert : murs, groupes, niveaux, assets importés, deux machines réelles sur le réseau local, reconnexion.
