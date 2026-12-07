# Sort d'un asset refusé

Type: grilling
Status: resolved
Blocked by:

## Question

Un contenu reçu peut être refusé à la réception : DOCTYPE ([ticket 11](11-xxe-modeles-recus.md)), référence hors de son unité de transfert ([ticket 12](12-url-absolues-modeles-recus.md)), bornes de ressources dépassées ([ticket 14](14-bornes-ressources.md)). Que voit alors le récepteur (meuble sans modèle, boîte, message) ? Si c'est l'hôte qui refuse, refuse-t-il l'opération qui référence ce contenu (création, changement de texture), au sens du protocole ([ticket 03](03-protocole.md)) ? L'émetteur, qui peut faire le même contrôle avant l'envoi, prévient-il l'utilisateur, voire bloque-t-il l'ajout ?

## Answer

Seuls l'émetteur et l'hôte filtrent. Un contenu refusé n'est jamais montré : ni boîte, ni meuble sans modèle ([ADR 0007](../../../docs/adr/0007-filtrage-des-contenus-a-l-emission-et-chez-l-hote.md)).

- **Émetteur (hôte ou invité)** : quand la comparaison (ADR 0005) révèle un nouveau contenu, il passe la fonction de contrôle des tickets 11, 12 et 14 hors de l'EDT, avant l'annonce ; l'opération qui l'utilise attend dans la file d'envoi. En cas d'échec, il se refuse lui-même l'ajout : retour arrière hors pile d'annulation, par le même code qu'un refus de l'hôte (objet retiré, ou dernière valeur connue du groupe de propriétés). Puis un message nomme l'objet et le motif. Rien ne part.
- **Hôte, contenu d'un invité** : une opération qui utilise un contenu n'est appliquée qu'une fois ce contenu validé. En attendant, les opérations suivantes de cet invité sont retenues dans leur ordre d'arrivée, et le fil de lecture continue de recevoir les morceaux. Les autres invités ne sont pas touchés.
- **Refus par l'hôte** (à l'annonce ou après la passe par entrée) : un message « contenu refusé » (SHA-1, motif) arrête l'envoi et libère la réservation de budget. Puis un refus est envoyé pour chaque opération qui utilise ce contenu : l'absence de l'objet pour une création, les valeurs qui font foi pour une texture. La connexion reste ouverte, sauf si l'invité envoie plus d'octets qu'annoncé (ticket 14). Les autres participants ne voient rien.
- **Budget** : chez l'hôte, un compteur unique par maison partagée, au lieu d'un par invité (modifie le ticket 14). Il couvre les contenus présents à l'ouverture au réseau et chaque contenu accepté ensuite, sans jamais rien décompter. Le compteur d'un invité honnête reste donc inférieur ou égal à celui de l'hôte. Le contrôle préalable du budget par un invité est approximatif, car il ne voit pas les contenus supprimés avant son arrivée : un refus `BUDGET` de l'hôte est un cas normal.
- **Ouverture au réseau** : l'hôte passe chaque contenu de sa maison à la même fonction (sauf ceux du catalogue reconnus par id et empreinte) et vérifie le budget. Au premier échec, l'ouverture est refusée, avec la liste des objets et de leurs motifs ; l'utilisateur les supprime ou les remplace.
- **Invité** : l'hôte ne relaie un contenu qu'une fois validé, et avant la salve qui l'utilise. L'invité valide le contenu hors de l'EDT avant d'appliquer cette salve ; les salves suivantes attendent, dans l'ordre des `seq`. La file d'écriture bornée de l'hôte (ticket 03) ne compte pas les octets des contenus : les morceaux sont lus dans le zip au moment de l'envoi.
- **Refus chez un invité** (hôte modifié, ou environnement différent) : l'invité envoie `BYE` avec le motif, garde sa fenêtre et sa copie locale, et ne se reconnecte pas tout seul. Le message dit que l'hôte n'applique pas les mêmes contrôles.
- **Motifs**, liste fermée commune aux messages de l'émetteur, au « contenu refusé », au `BYE` et au refus d'ouverture : `SIZE`, `ENTRIES`, `NAME`, `PIXELS`, `UNREADABLE_IMAGE`, `DOCTYPE`, `EXTERNAL_REFERENCE`, `LWS`, `BUDGET`. Chacun porte le nom de l'entrée en cause et les valeurs mesurées.
- **Piste écartée pour la v1** : l'hôte relaie les morceaux pendant qu'il les reçoit, chaque invité valide de son côté et jette le contenu sur un « contenu refusé ». Cela réduirait l'attente des invités au prix d'un relais avant validation.
