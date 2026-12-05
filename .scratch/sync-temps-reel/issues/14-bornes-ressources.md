# Bornes de ressources des contenus reçus

Type: research
Status: claimed
Blocked by:

## Question

Un participant authentifié peut envoyer un contenu qui épuise la mémoire ou le temps du récepteur, sans rien exécuter : zip à fort taux de compression, très grand nombre d'entrées, image aux dimensions énormes (décodée par `ImageIO` dans les chargeurs et `TextureManager`), OBJ de centaines de Mo, maison entière à l'arrivée. Le protocole ne borne qu'une trame, à 64 Mio ([ticket 03](03-protocole.md)), et [docs/research/sh3d-contenus.md](../../../docs/research/sh3d-contenus.md) §9 dit seulement « borner les tailles annoncées ». Quelles bornes poser (octets par contenu et par session, entrées, dimensions d'image lues dans l'en-tête avant décodage, temps de chargement) ? Où les vérifier sans décoder ? Quelles valeurs laissent passer le catalogue par défaut et des imports réalistes ? Que fait SH3D lui-même face à ces cas ?
