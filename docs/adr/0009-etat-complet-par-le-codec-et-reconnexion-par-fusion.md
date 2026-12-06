# L'état complet passe par le codec des opérations ; une reconnexion fusionne au lieu de reprendre

Un invité qui arrive ou se reconnecte reçoit un état complet. Celui-ci n'est pas un `.sh3d` : c'est une suite de créations, une par objet, plus les groupes de propriétés du `Home`, écrite avec le codec des opérations. Il porte le `seq` de l'hôte et les SHA-1 des contenus, et l'invité ne demande que ceux qu'il n'a pas. L'hôte ne garde aucun journal par invité. Une reconnexion reçoit un nouvel état complet, sur lequel l'invité réapplique ce que l'hôte n'avait pas reçu de lui, par le mécanisme des écritures en attente.

Pourquoi : il n'y a qu'un codec, qu'un chemin de contenus (validation et budget de l'[ADR 0007](0007-filtrage-des-contenus-a-l-emission-et-chez-l-hote.md)) et qu'une façon d'appliquer un groupe. La reconnexion ne demande à l'hôte aucune mémoire de l'invité, et une coupure courte ne perd rien.

## Considered Options

- `.sh3d` via `DefaultHomeOutputStream`/`DefaultHomeInputStream` : écarté.
  - Ces classes sont dans le package `io`, qui n'est pas garanti.
  - L'entrée `Home` est lue par désérialisation Java, et il faudrait durcir `Home.xml`.
  - Les contenus devraient être extraits pour être validés.
  - Le fichier embarque l'état de vue de l'hôte.
  - Il ferait double emploi avec la table de propriétés.
- Reprise par journal (l'hôte garde les salves récentes et l'invité redemande celles qui lui manquent) : écartée. Il faudrait une mémoire bornée par invité chez l'hôte et un état complet en repli de toute façon, soit deux chemins au lieu d'un.
- Reconnexion qui écrase la fenêtre de l'invité : écartée. Une coupure de quelques secondes ferait perdre le geste en cours et tout ce qui a été fait pendant la coupure.

## Consequences

- Fusion à la reconnexion :
  - une paire (objet, groupe de propriétés) est réémise si sa valeur locale diffère à la fois de l'ancienne copie connue et du nouvel état ;
  - un objet absent de l'ancienne copie connue mais présent dans l'état prend les valeurs de l'état : sa création est déjà arrivée ;
  - les suppressions locales sont réémises, et les suppressions reçues l'emportent.
- L'édition reste possible pendant les tentatives, qui durent au plus 2 min. Au-delà, la session se termine sans fusion.
- Le `HELLO` d'une reconnexion porte l'ancien identifiant de participant. L'hôte ferme alors l'ancienne connexion et jette ce qu'il n'en a pas lu, pour qu'aucune opération périmée ne passe après l'état.
- Chaque ouverture au réseau tire un identifiant de maison partagée. Une reconnexion vers une autre maison partagée met fin à la session.
- Un oubli de la table de propriétés fait diverger l'état complet comme il ferait diverger les opérations. L'empreinte le détecte.
