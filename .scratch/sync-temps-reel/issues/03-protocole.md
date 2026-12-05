# Protocole hôte–invités

Type: grilling
Status: claimed
Blocked by: 01, 02

## Question

Quel protocole entre l'hôte et les invités : transport (piste : TCP brut à messages préfixés par leur longueur, validé par le prototype ; WebSocket écarté faute de besoin et de support dans Java 8), format des messages (la sérialisation Java du prototype expose à l'exécution de code par désérialisation de données réseau), poignée de main (même version du plugin et même format de fichier SH3D, mot de passe optionnel), et mécanisme par lequel un invité qui applique ses modifications immédiatement converge quand l'hôte en a ordonné une autre avant (ADR 0002) ?
