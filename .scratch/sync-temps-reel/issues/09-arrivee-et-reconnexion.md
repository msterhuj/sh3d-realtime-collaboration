# Arrivée en cours de session et reconnexion

Type: grilling
Status: resolved
Blocked by: 01, 03

## Question

Comment un invité qui rejoint une session en cours obtient-il un état cohérent pendant que les autres continuent d'éditer, et que se passe-t-il quand un invité perd brièvement la connexion (modifications non envoyées, état périmé, reprise ou nouvel état complet) ?

Piste (ticket 06) : transmettre la maison entière au format `.sh3d` via `DefaultHomeOutputStream`/`DefaultHomeInputStream` (package `io`, non garanti mais stable depuis 6.4), ou via `HomeController.open(String)` sur une URL.

Contrainte (ticket 11) : un `.sh3d` reçu sans entrée `Home.xml` serait relu via l'entrée `Home`, donc par désérialisation Java de données envoyées par l'hôte. Il faut le refuser ou passer par un chemin qui n'accepte que `Home.xml`. Les mêmes défenses s'appliquent aux modèles qu'il contient : propriété `javax.xml.accessExternalDTD`, refus de DOCTYPE, contrôle des références hors de l'unité de transfert (ticket 12).

Contrainte (ticket 13) : l'invité valide chaque contenu de l'état reçu avant de l'appliquer ; un refus lui fait quitter la session (ADR 0007). Le budget unique de l'hôte couvre les contenus présents à l'ouverture au réseau.

Contrainte ([ticket 07](07-copie-locale-invite.md)) : l'état transmis à l'arrivée porte le nom du fichier `.sh3d` de l'hôte, sans chemin ni extension, ou rien si l'hôte n'a pas encore enregistré. L'invité en tire le nom de sa copie locale, qu'il écrit dès que l'état complet est reçu.

## Answer

Règle : [ADR 0009](../../../docs/adr/0009-etat-complet-par-le-codec-et-reconnexion-par-fusion.md).

- **État complet** : il est écrit avec le codec des opérations (ticket 03), et non comme un `.sh3d`. Il contient :
  - une création par objet et les groupes de propriétés du `Home` ;
  - le `seq` S ;
  - le nom du fichier de l'hôte (ticket 07) ;
  - les SHA-1 des contenus utilisés.

  Les contraintes du ticket 11 sur `Home`/`Home.xml` ne s'appliquent donc pas. Les modèles restent contrôlés comme tout contenu reçu.
- **Prise de l'état** : l'hôte le prend dans l'EDT, entre deux salves, à partir de sa copie connue (ADR 0005). Les salves de `seq` > S suivent sur la même connexion, dans l'ordre TCP. L'hôte ne gèle rien et ne garde aucun tampon par invité en dehors de sa file d'écriture.
- **Contenus** : l'invité ne demande que les SHA-1 qu'il n'a pas : catalogue par id + empreinte (ticket 06), ou contenus déjà présents dans sa fenêtre. Il les valide (ADR 0007). Un refus lui fait quitter la session.
- **Application** : rien n'est appliqué avant que tous les contenus demandés soient reçus et validés. L'état puis les salves mises de côté sont ensuite appliqués d'un bloc. L'état de connexion affiche la progression.
- **Arrivée** : « Rejoindre » ouvre toujours une nouvelle fenêtre (`HomeController.newHome()`). Un dialogue modal y affiche la progression, avec un bouton « Annuler ». Si la connexion se perd ou que l'on annule avant l'application, la fenêtre se ferme avec un message, sans nouvelle tentative ni copie locale. La session commence quand l'état est appliqué.
- **Reconnexion** : c'est un nouvel état complet, sans journal chez l'hôte. La poignée de main est complète, avec le mot de passe gardé en mémoire pendant la session. `WELCOME` attribue un nouvel identifiant de participant, et les `opId` repartent de zéro. Les marqueurs d'annulation passent à « un autre » (ADR 0006).
  - Le `HELLO` d'une reconnexion porte l'ancien identifiant. Après `AUTH`, l'hôte ferme l'ancienne connexion et jette ce qu'il n'en a pas lu, ainsi que ce qu'il retenait pour elle (opérations en attente de validation d'un contenu, ticket 13), avant de prendre l'état.
  - `WELCOME` porte un identifiant de maison partagée, tiré à chaque ouverture au réseau. S'il diffère, la session se termine.
  - Une empreinte divergente passe par une reconnexion.
- **Déclencheurs** :
  - **Reconnexion** : erreur de socket, 15 s sans rien recevoir, `BYE` motif `LENT`, empreinte divergente.
  - **Pas de reconnexion** : `BYE` de l'hôte qui part, refus de contenu chez l'invité, refus de version, mot de passe faux.
- **Pendant la coupure** :
  - la fenêtre reste éditable et l'état de connexion affiche « Reconnexion… » ;
  - les tentatives ont lieu toutes les 2 s, avec un délai qui croît jusqu'à 10 s, pendant 2 min au plus ;
  - « Quitter la session » est disponible à tout moment.

  À l'abandon, la session se termine : la copie locale est écrite, la fenêtre devient une maison ordinaire et un message l'explique. Pour revenir, il faut refaire « Rejoindre », dans une nouvelle fenêtre et sans fusion.
- **Session et copie locale** : la session survit à la reconnexion. La copie locale est écrite à la perte de connexion, puis les écritures continuent dans le même fichier. Cela précise le ticket 07 : la perte du réseau ne termine la session qu'à l'abandon.
- **Fusion** : elle s'applique à la réception de l'état complet, avec l'ancienne copie connue comme base.
  - Une paire (objet, groupe) dont la valeur locale diffère à la fois de l'ancienne copie connue et du nouvel état est traitée comme une écriture en attente : l'état ne l'écrase pas, et elle est réémise avec le marqueur « moi ».
  - Un objet absent de l'ancienne copie connue mais présent dans l'état prend les valeurs de l'état : sa création est arrivée.
  - Un objet créé localement et absent de l'état est réémis comme création.
  - Une suppression locale d'un objet encore présent dans l'état est réémise.
  - Une suppression reçue l'emporte toujours.
  - Les contenus dont l'envoi a été interrompu sont annoncés à nouveau.

  À l'arrivée, rien n'est en attente, et la fusion ne fait rien.
