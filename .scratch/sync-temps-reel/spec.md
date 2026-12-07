# Spec v1 : édition temps réel d'une maison partagée Sweet Home 3D

Status: ready-for-agent

Issue de la [carte](map.md) : chaque décision ci-dessous renvoie à son ticket ou à son ADR, qui portent le détail et les faits mesurés. Vocabulaire : [GLOSSARY.md](../../GLOSSARY.md). Groupes de propriétés : [table de propriétés](table-proprietes.md).

## Problem Statement

Sweet Home 3D n'édite un plan qu'à une personne à la fois. Pour travailler à deux ou cinq sur la même maison (famille qui aménage, archi et client, petite équipe), on s'échange des `.sh3d` : chacun attend son tour, les versions divergent, les modifications de l'un écrasent celles de l'autre et se perdent. Il n'existe aucun moyen de voir le travail des autres pendant qu'on dessine, ni de rester dans son propre Sweet Home 3D, avec ses catalogues et ses habitudes.

## Solution

Un plugin Sweet Home 3D (`.sh3p`, 7.5 et 7.6.1) qui ajoute un menu « Session ». Le participant qui possède le `.sh3d` (l'hôte) ouvre sa maison au réseau local ; les autres (les invités) la rejoignent en saisissant `IP:port` et un mot de passe optionnel. Pas de serveur à installer : le plugin de l'hôte fait foi ([ADR 0001](../../docs/adr/0001-hote-ouvre-au-reseau.md)).

Pendant la session, tout ce que le `.sh3d` persiste est synchronisé en continu, façon Figma : un meuble qu'on glisse bouge chez les autres pendant le geste. L'hôte ordonne les opérations ; deux modifications concurrentes du même groupe de propriétés se tranchent par la dernière écriture, une suppression l'emporte ([ADR 0002](../../docs/adr/0002-hote-ordonne-derniere-ecriture-gagne.md)). Ctrl+Z n'annule que ses propres actions. Les fenêtres de modification n'écrasent plus ce que les autres ont changé pendant qu'elles étaient ouvertes. Les modèles, textures et images ajoutés en cours de session voyagent avec la maison, après contrôle. Seul l'hôte enregistre le `.sh3d` ; chaque invité garde une copie locale. Une barre en bas de la fenêtre montre le rôle, l'état de la connexion et les événements qui changent la maison sous les yeux du participant.

## User Stories

### Ouvrir et rejoindre

1. En tant qu'hôte, je veux ouvrir ma maison au réseau depuis un menu « Session », pour que d'autres l'éditent avec moi sans installer de serveur.
2. En tant qu'hôte, je veux choisir le port (7654 par défaut, mémorisé), pour contourner un port occupé ou ouvrir deux maisons à la fois.
3. En tant qu'hôte, je veux protéger la session par un mot de passe optionnel qui n'est jamais mémorisé, pour qu'une personne du même réseau ne la rejoigne pas sans y être invitée.
4. En tant qu'hôte, je veux voir après l'ouverture la liste des adresses `IP:port` à communiquer, avec un bouton « Copier » et l'adresse Tailscale étiquetée, pour savoir quoi envoyer aux invités.
5. En tant qu'hôte, je veux être averti que le pare-feu peut me demander une autorisation, pour ne pas bloquer les invités par erreur.
6. En tant qu'hôte, je veux pouvoir ouvrir au réseau une maison jamais enregistrée, pour commencer à plusieurs sur une feuille blanche.
7. En tant qu'hôte, je veux que l'ouverture soit refusée avec un tableau des objets en cause (objet, niveau, motif, valeurs mesurées, bouton « Copier ») si ma maison contient un contenu que les invités refuseraient, pour corriger avant que quiconque ne voie un objet dégradé.
8. En tant qu'hôte, je veux voir la progression du contrôle des contenus de ma maison à l'ouverture, pour savoir que l'application n'est pas bloquée.
9. En tant qu'hôte, je veux être renvoyé au dialogue d'ouverture si le port est occupé, pour en choisir un autre.
10. En tant qu'invité, je veux rejoindre une maison partagée en saisissant `IP:port` (port 7654 si absent), avec la liste de mes 5 dernières adresses, pour ne pas retaper l'adresse à chaque fois.
11. En tant que participant, je veux saisir un nom affiché, prérempli du dernier utilisé ou du nom du compte, pour que les autres sachent qui fait quoi.
12. En tant que participant, je veux que deux personnes au même nom soient distinguées (« Alice (2) »), pour ne pas confondre leurs actions.
13. En tant qu'invité, je veux qu'une connexion qui n'aboutit pas en 10 s s'arrête avec un message qui dit quoi vérifier (même réseau ou Tailscale, pare-feu de l'hôte, port), puis rouvre le dialogue prérempli.
14. En tant qu'invité, je veux qu'un mot de passe faux rouvre le dialogue avec un message, pour réessayer tout de suite.
15. En tant qu'invité, je veux qu'une version de plugin ou un format de fichier SH3D différent soit refusé avec les deux versions et l'adresse de la page des releases, en texte copiable, pour savoir quoi installer.
16. En tant qu'invité, je veux que « Rejoindre », une fois la connexion acceptée par l'hôte, ouvre une nouvelle fenêtre avec un dialogue de progression et un bouton « Annuler », pour ne jamais perdre la maison ouverte dans ma fenêtre actuelle.
17. En tant qu'invité, je veux qu'une arrivée annulée ou coupée avant d'aboutir ferme la nouvelle fenêtre avec un message, sans fichier laissé derrière.
18. En tant qu'invité qui arrive en cours de session, je veux recevoir l'état de la maison telle qu'elle est à cet instant, puis les modifications faites pendant mon arrivée, pour être à jour sans que les autres s'arrêtent.
19. En tant qu'invité, je veux ne télécharger que les contenus que je n'ai pas déjà (catalogue par défaut, contenus déjà présents), pour arriver vite.
20. En tant que participant, je veux pouvoir rejoindre depuis une autre fenêtre ma propre maison (127.0.0.1), pour tester seul.
21. En tant que participant, je veux avoir une session par fenêtre et pouvoir rejoindre plusieurs maisons dans plusieurs fenêtres.
22. En tant que participant qui travaille à distance, je veux pouvoir passer par mon VPN maillé (Tailscale), sans que le produit gère Internet lui-même.

### Éditer ensemble

23. En tant que participant, je veux voir un meuble glissé par un autre bouger pendant son geste, pour comprendre ce qu'il fait en temps réel.
24. En tant que participant, je veux que mes propres modifications s'appliquent tout de suite chez moi, sans attendre l'hôte, pour que l'édition reste fluide.
25. En tant que participant, je veux que tout ce que le `.sh3d` enregistre soit synchronisé : murs, pièces, polylignes, cotes, textes, meubles, portes et fenêtres, lumières, étagères, groupes de meubles, niveaux, boussole, environnement (sol, ciel, lumière, transparence des murs), image de fond, réglages d'impression, caméras mémorisées, chemin vidéo et propriétés personnalisées des autres plugins.
26. En tant que participant, je veux que ma sélection, mon niveau affiché, mon zoom, ma caméra et mes réglages photo et vidéo restent à moi, pour ne pas être déplacé par les autres.
27. En tant que participant, je veux que deux personnes qui tirent le même meuble en même temps finissent avec la même maison, pour ne jamais diverger.
28. En tant que participant, je veux qu'une modification concurrente d'un même groupe de propriétés soit tranchée en bloc (la position entière, pas un x de l'un et un y de l'autre), pour ne jamais voir une géométrie mi-l'une mi-l'autre.
29. En tant que participant, je veux qu'un coin de murs partagé reste fermé quand deux personnes en tirent les extrémités, pour ne pas avoir à reprendre les jonctions.
30. En tant que participant, je veux qu'une suppression l'emporte sur une modification concurrente, pour qu'un objet supprimé ne ressuscite pas.
31. En tant que participant, je veux que regrouper, dégrouper et réordonner des meubles se synchronisent, même pendant qu'un autre déplace un meuble du groupe.
32. En tant que participant, je veux voir un mur ou une pièce en cours de tracé chez un autre, pour ne pas dessiner par-dessus.
33. En tant que participant dont la modification a perdu un conflit, je veux être averti dans la barre de session, une fois par objet, avec le nom de l'auteur (« … supprimée par Alice »), pour comprendre pourquoi ma modification a disparu.
34. En tant que participant, je veux que les modifications que Sweet Home 3D fait sans prévenir (porte liée au mur, élévation d'une polyligne, impression réécrite à la suppression d'un niveau, tailles en plan recalculées) soient synchronisées quand même, pour qu'aucun oubli ne fasse diverger les maisons.
35. En tant que participant, je veux que les réactions de mon Sweet Home 3D à une modification reçue ne repartent pas vers les autres, pour éviter échos et boucles.
36. En tant que participant, je veux que les modifications reçues ne changent pas le niveau que je regarde, pour ne pas perdre ma place.
37. En tant que participant sur une grande maison (jusqu'à ce que Sweet Home 3D lui-même cède), je veux que la synchronisation ne soit jamais le facteur limitant, y compris pour un déplacement de centaines d'objets.

### Annuler et refaire

38. En tant que participant, je veux que Ctrl+Z n'annule que mes propres modifications, pour ne jamais défaire le travail des autres.
39. En tant que participant, je veux que mon annulation et mon rétablissement soient diffusés, pour que les autres voient la maison annulée.
40. En tant que participant, je veux qu'une annulation laisse en place une valeur qu'un autre a réécrite depuis, pour ne pas effacer son renommage ou son déplacement.
41. En tant que participant, je veux qu'annuler la suppression d'un mur dont un voisin a bougé fasse revenir le mur sans ramener le voisin en arrière.
42. En tant que participant, je veux qu'annuler l'ajout d'un niveau que d'autres ont garni ne supprime pas ce niveau ni son contenu.
43. En tant que participant, je veux qu'une annulation sans effet (objet supprimé par un autre) m'avertisse dans la barre en nommant l'auteur, pour comprendre pourquoi rien n'a changé.
44. En tant que participant, je veux qu'une annulation partielle me le signale d'une info, et qu'une annulation complète ne dise rien.
45. En tant que participant, je veux que la même règle vaille pour Ctrl+Z, le menu, la barre d'outils, le menu contextuel et la barre de menus de macOS, pour ne jamais tomber sur un chemin qui défait le travail des autres.
46. En tant que participant, je veux savoir, après une resynchronisation ou une reconnexion, que mes actions précédentes ne peuvent plus être annulées.

### Fenêtres de modification

47. En tant que participant, je veux que valider une fenêtre de modification n'écrase pas les champs qu'un autre a changés pendant qu'elle était ouverte et que je n'ai pas touchés, pour ne pas défaire son travail sans le savoir.
48. En tant que participant, je veux que les champs que j'ai changés dans la fenêtre s'appliquent, même si un autre a modifié l'objet entre-temps.
49. En tant que participant dont la fenêtre est ouverte, je veux une info dans la barre quand un autre modifie aussi l'objet, visible derrière la fenêtre.
50. En tant que participant, je veux être averti après OK quand l'objet que je modifiais a été supprimé par un autre, pour savoir que mes modifications sont perdues.
51. En tant que participant, je veux que la règle vaille pour toute fenêtre modale, y compris celles d'autres plugins.

### Contenus

52. En tant que participant, je veux importer un modèle, une texture ou une image de fond en cours de session et que les autres les reçoivent, pour travailler avec mes propres meubles.
53. En tant que participant, je veux que mes mouvements continuent d'être diffusés pendant le transfert d'un gros modèle.
54. En tant que participant, je veux que l'ajout d'un contenu trop gros, trop riche ou dangereux soit refusé avant l'envoi, avec un dialogue qui nomme l'objet, le motif, la valeur mesurée et la limite (« Le modèle de "Canapé" fait 81 Mio, au-delà de la limite de 64 Mio »), puis défait chez moi.
55. En tant que participant, je veux qu'un refus `BUDGET` de l'hôte m'explique comment récupérer de la marge (fermer au réseau puis rouvrir).
56. En tant que participant, je veux plusieurs refus d'une même passe dans un seul dialogue.
57. En tant que participant, je veux ne jamais voir d'objet dégradé (boîte, meuble sans modèle) à la place d'un contenu refusé.
58. En tant que participant, je veux qu'un modèle reçu ne puisse ni lire mes fichiers, ni contacter une machine du réseau, ni épuiser ma mémoire avec une image ou une archive démesurée.
59. En tant qu'invité, je veux quitter la session avec un message clair si l'hôte m'envoie un contenu que mes contrôles refusent, pour ne jamais travailler sur une maison fausse.
60. En tant que participant, je veux que les contenus reçus soient enregistrés dans le `.sh3d` comme s'ils avaient été importés chez moi.

### Enregistrer et garder une trace

61. En tant qu'hôte, je veux enregistrer la maison partagée avec Ctrl+S comme d'habitude, pour que mon `.sh3d` reste la référence.
62. En tant qu'hôte, je veux que ma maison reste marquée modifiée tant qu'une modification reçue n'est pas enregistrée, même après une annulation, pour que Sweet Home 3D me propose d'enregistrer à la fermeture.
63. En tant qu'hôte, je veux qu'une modification reçue pendant que j'enregistre laisse la maison marquée modifiée, pour ne pas la perdre.
64. En tant qu'invité, je veux une copie locale écrite à l'arrivée, toutes les 5 minutes si elle a changé et à toute déconnexion, dans `Documents/Sweet Home 3D Realtime`, nommée d'après le fichier de l'hôte et horodatée, jamais écrasée, pour garder le travail si l'hôte disparaît.
65. En tant qu'invité, je veux voir le chemin de ma copie locale dans la barre et ouvrir son dossier d'un clic, en rouge si l'écriture échoue.
66. En tant qu'invité, je veux que Ctrl+S écrive ma copie locale et qu'« Enregistrer sous » la déplace, comme pour une maison ordinaire.
67. En tant qu'invité, je veux que ma fenêtre devienne une maison ordinaire à la fin de la session, pour continuer seul si je le souhaite.
68. En tant que participant, je veux que la récupération automatique de Sweet Home 3D couvre le travail des autres après un plantage.

### Coupures, reconnexion, fin de session

69. En tant qu'invité dont le réseau coupe brièvement, je veux être reconnecté automatiquement sans rien perdre de ce que j'ai fait pendant la coupure.
70. En tant qu'invité, je veux pouvoir continuer à éditer pendant la reconnexion, avec « Reconnexion… » et le temps écoulé dans la barre.
71. En tant qu'invité, je veux que la reconnexion abandonne au bout de 2 minutes, écrive ma copie locale et me l'explique dans un dialogue.
72. En tant qu'invité, je veux pouvoir quitter la session à tout moment, après confirmation.
73. En tant qu'invité, je veux un dialogue qui nomme la cause et le chemin de ma copie locale quand la session se termine sans mon accord (départ de l'hôte, abandon, exclusion, contenu refusé).
74. En tant que participant, je veux que les maisons se resynchronisent d'elles-mêmes si elles divergent, avec un avertissement.
75. En tant qu'invité lent, je veux être coupé puis reconnecté plutôt que de ralentir l'hôte et les autres.
76. En tant qu'hôte, je veux fermer la session au réseau, après confirmation si des invités sont connectés.
77. En tant qu'hôte, je veux que fermer ma fenêtre ou quitter Sweet Home 3D termine proprement la session pour tous.
78. En tant qu'hôte, je veux exclure un invité après confirmation, pour arrêter un vandale ; pour le tenir dehors, je rouvre avec un autre mot de passe.

### Suivre la session

79. En tant que participant, je veux une barre de session en bas de la fenêtre qui montre mon rôle et l'état (« Hôte · 3 participants », « Invité chez Alice · connecté »).
80. En tant que participant, je veux une fenêtre « Session » non modale qui liste les participants (hôte marqué, « vous ») et le journal de session.
81. En tant que participant, je veux un journal de session horodaté (arrivées, départs, coupures, refus, copies locales, resynchronisations), copiable et conservé dans un fichier après la session, pour comprendre ce qui s'est passé ou le joindre à un rapport de bug.
82. En tant que participant, je veux le dernier signalement dans la barre, une info qui s'efface après 10 s, un avertissement qui reste, et un compteur des avertissements non lus sur le bouton « Session ».
83. En tant que participant, je veux cliquer sur un signalement pour ouvrir la fenêtre « Session » sur la ligne correspondante.
84. En tant que participant, je veux être informé des arrivées, départs et exclusions des autres.
85. En tant que participant, je veux que les dialogues ne m'interrompent que lorsque la session se termine ou qu'une action que je viens de faire est défaite.
86. En tant que participant, je veux l'interface en français ou en anglais selon la langue de Sweet Home 3D.

### Installer

87. En tant qu'utilisateur, je veux installer le plugin par double-clic sur un `.sh3p` publié dans les releases GitHub.
88. En tant qu'utilisateur sous Windows 32 bits ou Linux avec le Java 8 embarqué, je veux que le plugin fonctionne.
89. En tant qu'utilisateur d'une grande maison, je veux que le README explique comment donner plus de mémoire à Sweet Home 3D.
90. En tant que mainteneur, je veux que l'hôte ne transmette jamais de code (plugin, classes) aux invités.

## Implementation Decisions

### Cible et build ([ticket 02](issues/02-stack-technique.md))

- Java seul, bytecode Java 8, aucune dépendance d'exécution. Compilé contre le jar officiel SH3D 7.5, téléchargé par le build et vérifié par SHA-256 fixé dans le dépôt. Les packages utilisés sont identiques en 7.5 et 7.6.1.
- `applicationMinimumVersion` = `7.4` (7.6.1 se déclare 7.4 aux plugins).
- Gradle avec wrapper, un seul module à la racine. Une tâche produit le `.sh3p` aplati ; une autre lance deux instances SH3D isolées (`singleInstance=false`, dossiers de préférences et d'application distincts).
- JUnit 5. CI GitHub Actions à la publication. GPL-3.0-or-later ([ADR 0003](../../docs/adr/0003-licence-gpl3.md)).
- Compatibilité entre participants : même version du plugin et même `Home.CURRENT_VERSION`.

### Modules

Des modules profonds, chacun derrière une interface étroite. Seuls les modules d'intégration et d'interface touchent Swing.

1. **Table de propriétés** : la [table](table-proprietes.md) sous forme de données. Pour chacune des 15 classes, plus `Home`, `HomeEnvironment` et `Compass` : champs fixés à la création, groupes dans l'ordre d'application, accesseur de chaque propriété, ordre des propriétés dans un groupe, références (objet par id, contenu par SHA-1, motif de mur par nom), conditions (`resizable`, `texturable`, `horizontallyRotatable`). Elle pilote seule le codec, la création, la comparaison, l'application et l'empreinte. Un oubli dans la table diverge et l'empreinte le détecte ([ADR 0009](../../docs/adr/0009-etat-complet-par-le-codec-et-reconnexion-par-fusion.md)).
2. **Copie connue et détection** ([ADR 0005](../../docs/adr/0005-detection-par-comparaison.md)). Les écouteurs de SH3D ne font que marquer un objet comme touché. Toutes les 30 ms, chaque objet touché est comparé groupe par groupe à sa copie connue, relue après application (normalisation des angles). Les propriétés du `Home` sont comparées à chaque envoi. Le module tient, par paire (objet, groupe) et par existence d'objet :
   - la copie connue ;
   - le dernier écrivain « moi / un autre » ([ADR 0006](../../docs/adr/0006-annulation-filtree-par-dernier-ecrivain.md)) ;
   - les écritures en attente, au dernier `opId` émis ;
   - la mémoire du mode fenêtre ([ADR 0008](../../docs/adr/0008-fusion-a-trois-a-la-fermeture-des-fenetres.md)).

   L'index du groupe « conteneur » est lu dans une table construite une fois par passe, jamais par `indexOf` sur chaque meuble ([ticket 15](issues/15-grandes-maisons.md)).
3. **Application d'une salve** (une tâche de l'EDT, ordre de la table, [ticket 05](issues/05-granularite-operations.md)) :
   1. envoi des modifications locales en attente ;
   2. mémorisation de `selectedLevel` ;
   3. créations avec id et champs de création ; un groupe de meubles est construit avec ses enfants ;
   4. groupes de propriétés, niveaux d'abord, groupe de meubles avant ses enfants ;
   5. suppressions (sans effet sur un objet absent ; un groupe vidé est supprimé) ;
   6. restauration de `selectedLevel`, puis remise à jour de la copie connue des objets touchés, sans rien envoyer.

   L'application se fait hors de l'`UndoableEditSupport`, sous un drapeau que les écouteurs respectent. Un id inconnu devient `null` pour une jonction de mur ou un niveau imprimé ; un niveau ou un conteneur inconnu entraîne un refus. `boundToWall` est appliqué en dernier. Les objets valeur sont remplacés en entier, jamais modifiés en place. Le récepteur, hôte ou invité, applique d'un bloc toutes les salves en attente : la dernière valeur par (objet, groupe), dans l'ordre des `seq`, puis les acquittements de chacun ([ticket 15](issues/15-grandes-maisons.md)).
4. **Codec** ([ticket 03](issues/03-protocole.md)). Binaire, écrit à la main sur `DataOutputStream`/`DataInputStream`, piloté par la table. Jamais de sérialisation Java ni de XML de SH3D.
   - Une modification porte l'id, le groupe et ses valeurs dans l'ordre de la table.
   - Une création porte la classe (liste fermée des 15 classes), les champs de création et tous les groupes.
   - Une suppression porte l'id.
   - Un meuble est construit à partir d'un `PieceOfFurniture`, `DoorOrWindow`, `Light` ou `ShelfUnit` écrit par le plugin, qui porte les champs de création.
5. **Cœur de l'hôte**, sans Swing : il ne dépend que du `Home`, des connexions et d'un exécuteur qui tient lieu d'EDT.
   - Il attribue un `seq` global à chaque salve et la rediffuse à tous, émetteur compris : c'est l'acquittement. La salve porte son émetteur.
   - Il n'écarte jamais une opération en silence : une opération non appliquée reçoit un refus qui porte les valeurs du groupe qui font foi, ou l'absence de l'objet.
   - Il envoie l'empreinte toutes les 10 s quand rien n'est en attente : un hash de l'état synchronisé au `seq` courant, objet par objet dans un ordre stable, sans l'ordre des collections.
   - Il prend l'état complet entre deux salves, à partir de la copie connue.
   - Il tient l'attente des opérations qui utilisent un contenu en cours de validation, par invité et dans l'ordre d'arrivée, ainsi que le budget unique de la maison partagée.
   - Il tire un identifiant de maison partagée à chaque ouverture au réseau, et attribue les identifiants de participant.
6. **Cœur de l'invité**, sans Swing. Il gère :
   - les écritures en attente : une valeur distante d'une paire en attente est ignorée, et la paire est libérée à l'acquittement de son dernier `opId` ; une suppression reçue s'applique toujours et purge les écritures en attente de l'objet ;
   - l'application des refus ;
   - l'application de l'état complet, puis des salves mises de côté ;
   - la fusion à la reconnexion ([ADR 0009](../../docs/adr/0009-etat-complet-par-le-codec-et-reconnexion-par-fusion.md)) : une paire réémise si sa valeur locale diffère à la fois de l'ancienne copie connue et du nouvel état ; les créations locales absentes de l'état et les suppressions locales sont réémises ; les suppressions reçues l'emportent ; les contenus interrompus sont annoncés à nouveau ;
   - les déclencheurs de reconnexion.

   Les ids des nouveaux objets sont générés localement par SH3D. Annuler sa propre suppression recrée l'objet avec le même id. Une création d'un id déjà présent reçoit un refus, et l'émetteur retire son doublon.
7. **Transport et poignée de main** ([ADR 0004](../../docs/adr/0004-tcp-direct-sans-chiffrement.md), [ticket 03](issues/03-protocole.md)).
   - TCP direct, `TCP_NODELAY`, trames préfixées par leur longueur sur 4 octets ; une trame de plus de 64 Mio coupe la connexion.
   - Par connexion, un fil de lecture et un fil d'écriture avec une file bornée ; si la file déborde, l'hôte coupe l'invité (`BYE` `LENT`).
   - Ping toutes les 5 s si rien ne circule ; connexion morte après 15 s sans rien recevoir.
   - Poignée de main : `HELLO` (identifiant fixe du protocole, version du plugin, `Home.CURRENT_VERSION`, nom affiché, ancien identifiant de participant en cas de reconnexion) → refus de version ou `CHALLENGE` (nonce, envoyé même sans mot de passe) → `AUTH` (HMAC-SHA256(mot de passe, nonce), comparé en temps constant, réponse retardée d'1 s en cas d'échec) → `WELCOME` (identifiant de participant, identifiant de maison partagée, hauteur des murs de la maison) → état complet. Rien sur la maison n'est échangé avant `WELCOME`. Avant `AUTH`, seules des trames `HELLO`/`AUTH` bornées sont acceptées.
   - `HELLO` et le refus de version ont une forme figée pour toujours. Il n'y a aucune autre évolution de schéma.
   - Toute fermeture volontaire passe par `BYE` avec un motif (dont `EXCLU`, `LENT`, départ de l'hôte, contenu refusé et ses motifs).
8. **Contenus** ([tickets 06](issues/06-assets-en-session.md), [11](issues/11-xxe-modeles-recus.md), [12](issues/12-url-absolues-modeles-recus.md), [13](issues/13-asset-refuse.md), [14](issues/14-bornes-ressources.md) ; [ADR 0007](../../docs/adr/0007-filtrage-des-contenus-a-l-emission-et-chez-l-hote.md)).
   - **Identité** : le SHA-1 de SH3D (entrées triées, sans noms ni `LICENSE.TXT`), recalculé sans le package `io`. L'unité de transfert suit les 4 règles de `writeHome`. Le catalogue par défaut est désigné par id et empreinte ; les octets ne passent qu'en cas d'écart.
   - **Transfert** : annonce (SHA-1, tailles), demande des seuls contenus manquants, morceaux sur la même connexion, entrelacés avec les salves, lus dans le zip au moment de l'envoi (la file bornée ne compte pas leurs octets).
   - **Fonction de contrôle**, pure, sur les octets reçus, avant la `TemporaryURLContent`. Elle commence par réécrire tout modèle dans un zip neuf. En une passe par entrée :
     - bornes : 64 Mio décompressés, 256 entrées et noms de 1 024 octets au plus par contenu ; 2²⁶ px par image, lus dans l'en-tête ;
     - refus de tout DOCTYPE (texte décodé comme SH3D, UTF-16 et BOM compris), vérifié sur le contenu et non sur l'extension ;
     - références des quatre chargeurs : acceptées seulement si le JDK les résout dans le même zip, ou si la résolution échoue ;
     - refus de tout fichier principal LWS.

     Une annonce au-delà des bornes d'un contenu (entrées, noms, taille totale) est refusée sans demande. Par session : 1 Gio et 4 096 contenus distincts, réservés à l'annonce, chez l'hôte comme chez chaque invité pour ce qu'il reçoit. Chaque entrée est comptée à la réception ; un dépassement de l'annonce viole le protocole et coupe la connexion. Le résultat est soit accepté, soit un motif de la liste fermée (`TAILLE`, `ENTREES`, `NOM`, `PIXELS`, `IMAGE_ILLISIBLE`, `DOCTYPE`, `REFERENCE_EXTERNE`, `LWS`, `BUDGET`), avec le nom de l'entrée et les valeurs mesurées.
   - **Qui filtre** :
     - l'émetteur contrôle hors de l'EDT avant l'annonce ; sur un échec, il se refuse lui-même l'ajout, hors pile d'annulation, par le code des refus ;
     - l'hôte contrôle les contenus des invités, et toute sa maison avant l'ouverture (sauf le catalogue reconnu) ; il ne relaie un contenu qu'une fois validé, avant la salve qui l'utilise ;
     - un contenu refusé par l'hôte donne un message « contenu refusé » puis un refus de chaque opération qui l'utilise ;
     - un invité contrôle aussi ce qu'il reçoit, n'applique une salve qu'une fois ses contenus validés, et quitte la session s'il refuse un contenu.
   - **Recréation** : zip temporaire puis `TemporaryURLContent`, embarqué normalement à l'enregistrement.
   - Le constructeur du plugin pose `javax.xml.accessExternalDTD=""`.
9. **Intégration SH3D** (par fenêtre ; Swing).
   - Exécuteur EDT et détection du mode fenêtre : une fenêtre modale est affichée, testé à chaque salve et avant d'appliquer une valeur distante.
   - **Rebranchement des actions** ([ticket 19](issues/19-interception-actions.md)) : dans un `invokeLater` lancé depuis `init()`, `UNDO`, `REDO`, `SAVE`, `SAVE_AS`, `SAVE_AND_COMPRESS` et `CLOSE` sont remplacées dans l'`ActionMap` par des actions qui délèguent à l'originale et encadrent `actionPerformed`. Chaque bouton de la barre de menus, de la barre d'outils et des menus contextuels qui portait l'originale est réaffecté avec un décorateur public du même type. Le nombre d'origines rebranchées est contrôlé et tout écart journalisé. Sans réflexion.
   - **Filtre d'annulation** ([ADR 0006](../../docs/adr/0006-annulation-filtree-par-dernier-ecrivain.md)) :
     - « avant » envoie la salve locale en attente ;
     - SH3D annule ou rétablit tel quel ;
     - « après » compare les objets touchés : un groupe modifié, ou l'existence d'un objet, ne garde la nouvelle valeur que si son dernier écrivain est « moi », sinon la valeur connue est remise sans envoi ;
     - un conteneur dont un élément a « un autre » pour dernier écrivain compte comme écrit par un autre ;
     - les références disparues sont nettoyées localement par la règle de l'hôte ;
     - le résultat (complet, partiel, sans effet) part en signalement.
   - **Indicateur « modifié »** ([ticket 16](issues/16-modified-apres-annulation.md), [ticket 19](issues/19-interception-actions.md)) : au premier lot distant appliqué après chaque passage de `modified` à false, le plugin bascule `HomeEnvironment.VIDEO_QUALITY` aller-retour sous le drapeau d'application distante, puis fait `setModified(true)`. L'encadrement de `SAVE*`/`CLOSE` note le dernier `seq` appliqué au clonage. Si un `seq` plus récent a été appliqué quand `modified` passe à false, le plugin rebascule dans un `invokeLater`.
   - **Copie locale** ([ticket 07](issues/07-copie-locale-invite.md)) :
     - à l'arrivée : `setName` sur le chemin `<Documents>/Sweet Home 3D Realtime/<nom du fichier de l'hôte ou « Maison partagée »> <AAAA-MM-JJ HHhMM>.sh3d` (suffixe ` (2)`… en cas de collision), première écriture, ajout aux maisons récentes ;
     - toutes les 5 min si la maison est modifiée : clone et `setModified(false)` dans l'EDT, `HomeRecorder.writeHome` hors de l'EDT dans un fichier temporaire, renommage atomique ; sur un échec, la bascule est refaite, l'échec s'affiche en rouge et l'écriture est retentée au tick suivant ;
     - écriture immédiate quand la session se termine sans fermer la fenêtre, et synchrone dans `destroy()` à la fermeture.

     Ctrl+S et « Enregistrer sous » ne sont pas interceptés. La récupération automatique est laissée telle quelle.
   - Session par fenêtre : une arrivée ouvre une nouvelle fenêtre (`HomeController.newHome()`).
10. **Interface** ([ticket 17](issues/17-ux-session.md), [ticket 18](issues/18-signalements.md)).
    - Menu « Session » avant Aide : « Ouvrir au réseau… » / « Fermer au réseau » (une seule action dont le libellé change), « Rejoindre… », « Quitter la session » (invité seulement). Rien dans la barre d'outils.
    - Barre de session dans le `BorderLayout.SOUTH` du panneau de contenu du `HomePane`, jamais un `JToolBar` :
      - à gauche : rôle et état ;
      - au centre, chez l'invité : chemin de la copie locale ;
      - zone de signalement ;
      - à droite : bouton « Session » avec le compteur des non lus.
    - Fenêtre « Session » non modale : participants, avec « Exclure » chez l'hôte, puis le journal.
    - Journal de session :
      - événements de session seulement, une ligne horodatée par événement, niveaux info/avertissement/erreur ;
      - 1 000 lignes en mémoire, chaque ligne ajoutée à `Documents/Sweet Home 3D Realtime/Journaux/<nom de la maison> <AAAA-MM-JJ HHhMM>.log`, jamais supprimé automatiquement ;
      - boutons « Copier » et « Ouvrir le dossier ».
    - Les trois niveaux de signalement suivent le [ticket 18](issues/18-signalements.md) : dialogue seulement en fin de session ou quand l'action de l'utilisateur est défaite ; barre pour ce qui change sous ses yeux ; journal pour le reste. L'auteur est toujours nommé, avec le nom désambiguïsé qu'il avait.
    - Préférences du plugin : dernier nom affiché, port, 5 dernières adresses. Jamais le mot de passe ; il n'est gardé en mémoire que pendant la session, pour les reconnexions.
    - `ResourceBundle` français et anglais, suivant `UserPreferences.getLanguage()`, anglais par défaut. Les motifs de refus restent des codes dans le protocole et sont traduits à l'affichage.

### Cycle de vie d'une session

- **Ouverture** : dialogue (nom, port, mot de passe), puis contrôle des contenus avec progression (refus avec tableau au premier échec), puis ouverture du port, puis dialogue des adresses (IPv4 non locales, Tailscale 100.64/10 étiquetée, avertissement pare-feu).
- **Arrivée** ([ticket 09](issues/09-arrivee-et-reconnexion.md)) : connexion et poignée de main derrière un dialogue avec « Annuler » dans la fenêtre qui rejoint, 10 s au plus jusqu'au `WELCOME` ; puis nouvelle fenêtre, dont le `Home` est créé avec la hauteur des murs de l'hôte (`wallHeight` est `final`), et dialogue de progression avec « Annuler ». L'état complet porte des créations par objet, les groupes du `Home`, le `seq` S, le nom du fichier de l'hôte et les SHA-1 des contenus. Rien n'est appliqué avant que les contenus demandés soient reçus et validés ; l'état et les salves de `seq` > S mises de côté sont ensuite appliqués d'un bloc. La session commence à ce moment, et tous les marqueurs passent à « un autre ».
- **Reconnexion** :
  - déclencheurs : erreur de socket, 15 s de silence, `BYE` `LENT`, empreinte divergente ;
  - pas de reconnexion sur : départ de l'hôte, contenu refusé chez l'invité, refus de version, mot de passe faux, `EXCLU` ;
  - tentatives toutes les 2 s, délai croissant jusqu'à 10 s, 2 min au plus, fenêtre éditable pendant ce temps ;
  - poignée de main complète : nouvel identifiant de participant, `opId` remis à zéro ;
  - l'hôte ferme l'ancienne connexion et jette ce qu'il n'en a pas lu ou retenait, avant de prendre l'état ;
  - un identifiant de maison partagée différent termine la session ;
  - la copie locale est écrite à la perte de connexion.
- **Fin** :
  - l'hôte qui ferme au réseau, ferme sa fenêtre ou quitte envoie `BYE` à tous ;
  - « Quitter la session » demande confirmation, écrit la copie locale, et la fenêtre devient une maison ordinaire ;
  - une fin subie donne un dialogue modal.
- **Exclusion** : `BYE` `EXCLU`, sans bannissement. Elle ne rend pas de budget.

### Modèle de menace ([ticket 03](issues/03-protocole.md))

Défense complète contre le réseau non authentifié. Protection des participants authentifiés contre l'exécution de code et la fuite de fichiers locaux : pas de sérialisation Java, classes en liste fermée, aucune URL de contenu, références confinées, DOCTYPE refusé, tailles bornées. Pas de protection contre le vandalisme : l'exclusion y répond. Le contenu circule en clair.

## Testing Decisions

- **Un bon test** passe par le comportement visible d'une session : la maison de chaque participant, les signalements, les messages sur le fil. Il ne regarde jamais les structures internes (copie connue, marqueurs, files). Un test de convergence se termine toujours par l'égalité des empreintes de tous les participants, plus les valeurs attendues des objets concernés.
- **Seam principal : le harnais de session sans interface.** Dans une JVM, un hôte et N invités, chacun sur un vrai `Home` SH3D et ses contrôleurs (sans vue), reliés par le vrai protocole en TCP sur loopback. Chacun a son exécuteur, qui tient lieu d'EDT. Le test modifie le modèle ou appelle les contrôleurs (déplacement, annulation, fenêtres de modification via leurs contrôleurs, mode fenêtre simulé), attend que tout soit calme, puis vérifie. Il couvre :
  - l'aller-retour de chaque classe, groupe par groupe : chaque groupe de la table mis à une valeur non par défaut chez un participant, puis égalité champ par champ chez les autres, à l'arrivée comme en cours de session ;
  - la convergence sous écritures concurrentes, la dernière écriture par groupe, la suppression gagnante, le coin de murs partagé ;
  - les groupes de meubles : rotation, redimensionnement, miroir, imbrication, regroupement et dégroupement concurrents d'un déplacement d'enfant ;
  - les mutations silencieuses (`boundToWall`, élévation des polylignes, `print` après `deleteLevel`) et l'absence d'écho des cascades ;
  - les refus (objet supprimé, niveau ou conteneur inconnu, id en double) ;
  - le filtre d'annulation, avec les cas du [ticket 08](issues/08-annuler-cas-limites.md) ;
  - la fusion à trois des neuf contrôleurs de fenêtre de modification ([ticket 10](issues/10-fenetres-modification-valeurs-perimees.md)), y compris un objet supprimé pendant que la fenêtre est ouverte (fenêtre de niveau comprise) ;
  - l'arrivée en cours d'édition, la reconnexion avec fusion, l'empreinte divergente provoquée ;
  - l'invité lent coupé, la poignée de main (version, mot de passe, trames avant `AUTH`) ;
  - les contenus : transfert, demande des seuls manquants, attente des opérations, refus par l'émetteur, par l'hôte et chez l'invité, budget ;
  - les signalements émis (auteur nommé, un par objet).
- **Seam 2 : la fonction de contrôle des contenus**, pure : octets → accepté, ou motif et valeurs mesurées. Tests sur table, un cas par motif et par borne (de part et d'autre), avec les DOCTYPE en UTF-16 et avec BOM, les références des quatre chargeurs (relatives, absolues, `../`, `//hôte`, UNC), les extensions trompeuses et les en-têtes d'image. Elle doit accepter le catalogue par défaut.
- **Seam 3 : l'intégration avec le vrai jar SH3D**, une passe par version visée (7.5, 7.6.1). Elle vérifie le nombre d'origines rebranchées après la construction de la fenêtre, et que chaque origine passe une fois par « avant → action → après ». Elle rejoue les scénarios S1 et S3 du [ticket 16](issues/16-modified-apres-annulation.md) (bascule `VIDEO_QUALITY`). Ces tests reposent sur des détails internes de SH3D ; ils sont à relancer à chaque nouvelle version visée.
- **Checklist manuelle** pour l'interface : menu, dialogues, barre de session, fenêtre « Session », signalements, deux instances lancées par la tâche Gradle, et au moins une passe sur deux machines réelles et une sous Windows avec Java 8.
- **Prior art** : `proto.Smoke`, le test sans interface du prototype de déplacement (hôte et 2 invités dans une JVM, 300 déplacements concurrents, ajout et suppression concurrents ; dossier `prototype/deplacement-meuble/`). La vérification sans interface des neuf contrôleurs, sur la branche du prototype des fenêtres de modification. Les bancs de mesure de la recherche « grandes maisons » (sur sa branche).

## Out of Scope

- Serveur central (Docker, plusieurs maisons, travail à distance) : visé pour une v2 ([ADR 0001](../../docs/adr/0001-hote-ouvre-au-reseau.md)).
- Édition hors ligne longue et fusion ultérieure ; migration d'hôte.
- Participants avec des versions différentes du plugin ou du format SH3D.
- Accès par Internet intégré au produit ; chiffrement du trafic ([ADR 0004](../../docs/adr/0004-tcp-direct-sans-chiffrement.md)).
- Verrou d'objet à la sélection, présence des autres (sélection, curseurs, couleurs).
- Découverte automatique de l'hôte sur le réseau local.
- Version Mac App Store de Sweet Home 3D.
- Mise à jour automatique du plugin, ou transfert du plugin par l'hôte.
- Bannissement (aucune identité stable).
- Tests automatisés de l'interface sur deux instances réelles.
- Garde de géométrie contre l'`OutOfMemoryError` des modèles denses sur petit tas ; avertissement préventif sur le tas.
- Mise à jour en direct des fenêtres de modification ouvertes.
- Sélection dans le plan des objets cités par un refus d'ouverture.
- Relais des morceaux de contenu par l'hôte avant validation.

## Further Notes

- **Limites acceptées** :
  - une fenêtre de modification ouverte affiche des valeurs périmées ; ressaisir la valeur d'ouverture d'un champ changé ailleurs perd cette saisie ; un `null` remplacé par un défaut des préférences compte comme une écriture ([ADR 0008](../../docs/adr/0008-fusion-a-trois-a-la-fermeture-des-fenetres.md)) ;
  - une annulation peut être partielle, ou sans effet tout en consommant un Ctrl+Z ;
  - deux caméras mémorisées en même temps : l'une peut se perdre ;
  - l'ordre des collections peut légèrement diverger ;
  - un vandale peut épuiser le budget de la maison ;
  - un `OutOfMemoryError` transitoire reste possible sur petit tas ;
  - la case de fermeture et « Quitter » de macOS ne passent par aucune action : chez l'hôte, des salves appliquées pendant l'écriture de fermeture peuvent manquer au fichier.
- **Non exécutés, à vérifier pendant l'implémentation** :
  - Java 8 et Windows 32 bits (durcissement XML, garde des références, bornes) ;
  - rebranchement des actions sous Windows et Linux réels (seul Metal sous macOS l'a reproduit) ;
  - 3DS non mesuré ;
  - maisons réelles de plusieurs milliers d'objets, déplacements de murs et de pièces dans SH3D réel.
- **Point ouvert** : si la propriété système `additionalLoaderClasses` est posée, les modèles reçus passent par des chargeurs inconnus de la garde. Par défaut, journaliser un avertissement à l'ouverture et à l'arrivée ; trancher à l'implémentation entre refuser et signaler ([ticket 12](issues/12-url-absolues-modeles-recus.md)).
- **Option non retenue en v1** : construire le `Home` de l'arrivée avant de le montrer (environ 4 s d'EDT à 6 650 objets contre 0,6 s pour la galerie). À reprendre seulement si des maisons de plusieurs milliers d'objets comptent ; cela modifierait l'ordre « fenêtre, puis dialogue de progression ».
- La logique de l'hôte sans Swing sert aussi le futur serveur v2 sans écran.
