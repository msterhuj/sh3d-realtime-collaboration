# Arrivée en cours de session et reconnexion

Type: grilling
Status: claimed
Blocked by: 01, 03

## Question

Comment un invité qui rejoint une session en cours obtient-il un état cohérent pendant que les autres continuent d'éditer, et que se passe-t-il quand un invité perd brièvement la connexion (modifications non envoyées, état périmé, reprise ou nouvel état complet) ?

Piste (ticket 06) : transmettre la maison entière au format `.sh3d` via `DefaultHomeOutputStream`/`DefaultHomeInputStream` (package `io`, non garanti mais stable depuis 6.4), ou via `HomeController.open(String)` sur une URL.

Contrainte (ticket 11) : un `.sh3d` reçu sans entrée `Home.xml` serait relu via l'entrée `Home`, donc par désérialisation Java de données envoyées par l'hôte. Il faut le refuser ou passer par un chemin qui n'accepte que `Home.xml`. Les mêmes défenses s'appliquent aux modèles qu'il contient : propriété `javax.xml.accessExternalDTD`, refus de DOCTYPE, contrôle des références hors de l'unité de transfert (ticket 12).

Contrainte (ticket 13) : l'invité valide chaque contenu de l'état reçu avant de l'appliquer ; un refus lui fait quitter la session (ADR 0007). Le budget unique de l'hôte couvre les contenus présents à l'ouverture au réseau.

Contrainte ([ticket 07](07-copie-locale-invite.md)) : l'état transmis à l'arrivée porte le nom du fichier `.sh3d` de l'hôte, sans chemin ni extension, ou rien si l'hôte n'a pas encore enregistré. L'invité en tire le nom de sa copie locale, qu'il écrit dès que l'état complet est reçu.
