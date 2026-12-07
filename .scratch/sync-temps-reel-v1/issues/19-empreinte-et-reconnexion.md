# 19: Empreinte et reconnexion

**What to build:** une divergence entre participants est détectée et réparée toute seule, et un invité dont le réseau coupe se reconnecte automatiquement sans rien perdre de ce qu'il a fait pendant la coupure, en continuant à éditer. Spec : [../../sync-temps-reel/spec.md](../../sync-temps-reel/spec.md), modules 5 et 6, « Cycle de vie d'une session » ; [ADR 0009](../../../docs/adr/0009-etat-complet-par-le-codec-et-reconnexion-par-fusion.md) ; [ticket 09 de la carte](../../sync-temps-reel/issues/09-arrivee-et-reconnexion.md).

**Blocked by:** 05, 06, 12

**Status:** ready-for-agent

- [x] Empreinte toutes les 10 s quand rien n'est en attente : hash de l'état synchronisé au `seq` courant, objet par objet dans un ordre stable, sans l'ordre des collections ; un écart fait journaliser puis reconnecter
- [x] Déclencheurs de reconnexion : erreur de socket, 15 s de silence, `BYE` `LENT`, empreinte divergente ; pas de reconnexion sur départ de l'hôte, contenu refusé, refus de version, mot de passe faux, `EXCLU`
- [x] Tentatives toutes les 2 s, délai croissant jusqu'à 10 s, 2 min au plus ; fenêtre éditable ; « Quitter la session » disponible ; à l'abandon, la session se termine sans fusion
- [x] Poignée de main complète avec le mot de passe gardé en mémoire ; le `HELLO` porte l'ancien identifiant de participant ; l'hôte ferme l'ancienne connexion et jette ce qu'il n'en a pas lu ou retenait avant de prendre l'état ; nouvel identifiant, `opId` remis à zéro
- [x] `WELCOME` porte l'identifiant de maison partagée, tiré à chaque ouverture au réseau ; s'il diffère, la session se termine
- [x] Fusion sur le nouvel état complet : paire réémise si sa valeur locale diffère de l'ancienne copie connue et du nouvel état ; créations locales absentes de l'état réémises ; suppressions locales réémises ; suppressions reçues gagnantes ; contenus interrompus annoncés à nouveau ; tous les marqueurs passent à « un autre »
- [x] Tests dans le harnais : coupure pendant un geste avec modifications des deux côtés, empreinte divergente provoquée, hôte qui a fermé puis rouvert au réseau

## Comments

- L'empreinte divergente est journalisée (`java.util.logging` et journal de session, `reconnecting.DIVERGED`). Un écart qu'une reconnexion ne répare pas (motif de mur inconnu de l'invité, ticket 08) ne fait reconnecter qu'une fois, puis n'est plus que journalisé tant que les empreintes ne retombent pas d'accord.
- Barre : « Reconnexion… » et le temps écoulé pendant les tentatives ; l'abandon passe par la fin de session commune (journal, dialogue avec la cause et la copie locale). Le passage des marqueurs à « un autre » revient au ticket 15, branché sur `Guest.Listener.reconnected()`.
- Seuls `LOST`, `SLOW` et `DIVERGED` reconnectent ; toute autre raison (`EXCLUDED`, futures raisons de contenu refusé) termine la session.
- Vérifications manuelles ajoutées à `docs/checklist-manuelle.md` (coupure réseau réelle, abandon après 2 min, hôte rouvert).
