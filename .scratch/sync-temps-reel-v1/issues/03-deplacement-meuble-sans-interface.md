# 03: Déplacement d'un meuble synchronisé, sans interface

**What to build:** le premier fil de bout en bout. Dans une JVM, un hôte et des invités, chacun sur un vrai `Home`, reliés par le vrai protocole sur loopback TCP : un invité qui arrive reçoit les meubles de l'hôte, et un meuble déplacé chez n'importe qui bouge chez tous, en continu, sans écho, et tout le monde converge. Ce ticket pose le harnais de session sans interface (seam principal) et la forme de tous les modules du cœur. Spec : [../../sync-temps-reel/spec.md](../../sync-temps-reel/spec.md), modules 1 à 7 ; [ADR 0002](../../../docs/adr/0002-hote-ordonne-derniere-ecriture-gagne.md), [0005](../../../docs/adr/0005-detection-par-comparaison.md), [0009](../../../docs/adr/0009-etat-complet-par-le-codec-et-reconnexion-par-fusion.md) ; prior art : `proto.Smoke` dans `prototype/deplacement-meuble/`.

**Blocked by:** 01

**Status:** ready-for-agent

- [x] Harnais : un hôte et N invités, chacun avec son exécuteur qui tient lieu d'EDT ; le test modifie le modèle, attend que tout soit calme, puis compare les empreintes de tous les participants
- [x] Transport minimal : trames préfixées par leur longueur, `TCP_NODELAY`, fil de lecture et fil d'écriture par connexion, `HELLO`/`WELCOME` sans mot de passe
- [x] Table de propriétés sous forme de données, réduite pour l'instant à la création d'un meuble du catalogue (contenus désignés par id + empreinte) et au groupe « position » (`x`, `y`, `angle`) ; codec binaire piloté par la table, sans sérialisation Java
- [x] Les écouteurs ne font que marquer l'objet touché ; toutes les 30 ms, comparaison à la copie connue et envoi d'une salve, la dernière valeur par (objet, groupe)
- [x] L'hôte attribue un `seq` à chaque salve et la rediffuse à tous, émetteur compris ; la salve porte son émetteur
- [x] L'invité ignore les valeurs distantes d'une paire en attente et la libère à l'acquittement de son dernier `opId`
- [x] Application d'une salve hors de l'`UndoableEditSupport`, sous un drapeau que les écouteurs respectent ; copie connue remise à jour après application, cascades de SH3D comprises, sans rien envoyer
- [x] État complet à l'arrivée par le codec (créations, `seq` S) ; les salves de `seq` > S reçues pendant l'arrivée sont appliquées ensuite
- [x] Logique de l'hôte sans Swing
- [x] Test : 3 participants, déplacements concurrents du même meuble, empreintes égales et aucune boucle

## Comments

- Empreinte d'un contenu : SHA-1 du flux, égal à celui de SH3D pour un contenu à fichier unique seulement ; le digest à entrées triées (modèles zippés, multi-parties) reste au ticket 12. Un contenu absent du catalogue local ou d'empreinte différente coupe la connexion.
- File d'écriture non bornée : la borne et `BYE` `LENT` relèvent du ticket 05.
- Ajouts et suppressions locaux en cours de session ne sont pas encore détectés (ticket 06).
