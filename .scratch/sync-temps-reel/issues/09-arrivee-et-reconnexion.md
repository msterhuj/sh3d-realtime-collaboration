# Arrivée en cours de session et reconnexion

Type: grilling
Status: open
Blocked by: 01, 03

## Question

Comment un invité qui rejoint une session en cours obtient-il un état cohérent pendant que les autres continuent d'éditer, et que se passe-t-il quand un invité perd brièvement la connexion (modifications non envoyées, état périmé, reprise ou nouvel état complet) ?

Piste (ticket 06) : transmettre la maison entière au format `.sh3d` via `DefaultHomeOutputStream`/`DefaultHomeInputStream` (package `io`, non garanti mais stable depuis 6.4), ou via `HomeController.open(String)` sur une URL.
