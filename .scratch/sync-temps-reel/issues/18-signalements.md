# Signalements pendant l'édition

Type: grilling
Status: resolved
Blocked by: 17

## Question

Quels événements de synchronisation l'utilisateur doit-il voir pendant qu'il édite, et sous quelle forme, dans l'interface de session arrêtée au [ticket 17](17-ux-session.md) ? Le journal de session reçoit déjà tout ; il s'agit de choisir ce qui apparaît aussi dans la barre de session ou dans un dialogue. Une annulation filtrée, partielle ou sans effet ([ticket 08](08-annuler-cas-limites.md)) ; dans une fenêtre de modification ouverte, la modification de l'objet par un autre ([ticket 10](10-fenetres-modification-valeurs-perimees.md)) ; les refus de contenus ([ticket 13](13-asset-refuse.md) : message à l'émetteur, refus d'ouvrir la maison avec la liste des objets, départ d'un invité qui refuse) ; les refus d'opérations par l'hôte ([ticket 03](03-protocole.md)).

## Answer

Fait : la salve rediffusée porte son émetteur (l'invité y reconnaît ses `opId`), le plugin peut donc toujours nommer l'auteur d'un changement.

- **Trois niveaux** : tout événement va au journal de session ; certains s'affichent en plus.
  - **Dialogue modal** : seulement quand la session se termine (ticket 17) ou quand une action que l'utilisateur vient de faire est défaite et qu'il doit en lire la raison pour corriger.
  - **Barre de session** : ce qui change sous les yeux de l'utilisateur sans qu'il l'ait voulu.
  - **Journal seul** : le reste.
- **Forme dans la barre** : une zone de message entre le centre et le bouton « Session ».
  - Elle affiche le dernier message, avec une icône de niveau. Une info s'efface après 10 s. Un avertissement ou une erreur reste jusqu'au message suivant ou jusqu'à l'ouverture de la fenêtre « Session ».
  - Le bouton « Session » porte le compteur des avertissements et erreurs non lus.
  - Un clic sur le message ouvre la fenêtre « Session » sur la ligne du journal.
  - Ni bulle flottante, ni notification système.
- **Auteur nommé** : « … par Alice », avec le nom désambiguïsé (« Alice (2) »). Si l'auteur est parti, le message garde le nom qu'il avait.
- **Annulation filtrée** (ticket 08) : un seul message par Ctrl+Z, rien si l'annulation est complète.
  - Sans effet : avertissement, par exemple « Rien à annuler : la table a été supprimée par Alice ».
  - Partielle : info, par exemple « Annulation partielle : 2 objets modifiés depuis par Alice sont restés tels quels ».
  - Même règle pour rétablir.
- **Fenêtre de modification** (ticket 10) :
  - Pendant qu'elle est ouverte, une opération distante sur un objet sélectionné à l'ouverture donne une info dans la barre, visible derrière la fenêtre modale : « Alice modifie aussi cet objet ; ses changements restent sur les champs que vous ne touchez pas ».
  - Objet supprimé ailleurs pendant ce temps : avertissement après OK, « Vos modifications de la table sont perdues : elle a été supprimée par Alice ».
  - Fusion ordinaire : journal seul.
- **Refus d'opération en cas de conflit** (ticket 03) :
  - Un refus qui retire un objet ou remet une valeur visible donne un avertissement dans la barre, un seul par objet (un glissement sur un meuble supprimé donne un seul message, pas un par trame).
  - Un refus d'id en double (l'émetteur retire son doublon, rien ne change à l'écran) : journal seul.
- **Contenu refusé**, par l'émetteur lui-même ou par l'hôte (ticket 13) : dialogue modal qui nomme l'objet, le motif traduit, la valeur mesurée et la limite (« Le modèle de "Canapé" fait 81 Mio, au-delà de la limite de 64 Mio »).
  - Un refus `BUDGET` explique aussi comment récupérer de la marge : fermer au réseau puis rouvrir.
  - Plusieurs refus dans une même passe donnent un seul dialogue qui les liste.
- **Refus d'ouverture au réseau** : dialogue modal avec un tableau (objet, niveau, motif, valeurs mesurées) et un bouton « Copier ». Pas de sélection dans le plan en v1.
- **Autres événements de session** :
  - Arrivée, départ ou exclusion d'un autre participant : info dans la barre, sans compteur.
  - Empreinte divergente : avertissement, « Écart avec l'hôte : maison resynchronisée. Vos actions précédentes ne peuvent plus être annulées. » (l'état complet met tous les marqueurs à « un autre »).
  - Reconnexion réussie : info, avec la même mention sur l'annulation.
  - Écriture de la copie locale : journal seul ; son échec reste en rouge dans la barre (ticket 17).
  - Chez l'hôte : un invité coupé parce que trop lent donne une info (« Bob coupé, il se reconnecte »). Les refus que l'hôte prononce sur les opérations ou les contenus d'un invité ne vont qu'au journal.
- Glossaire : **Signalement**. Pas d'ADR.
