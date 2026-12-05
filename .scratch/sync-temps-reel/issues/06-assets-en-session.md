# Transfert des assets ajoutés en cours de session

Type: research
Status: open
Blocked by:

## Question

Avec l'API de Sweet Home 3D 7.6.1, comment lire les octets d'un `Content` (modèle 3D importé, y compris multi-parties OBJ+MTL+textures, texture, icône) chez un participant, l'identifier de façon stable (digest), le transmettre, et recréer chez les autres un `Content` équivalent qui sera correctement enregistré dans le `.sh3d` de l'hôte et dans la copie locale d'un invité ? Quelles classes sont dans l'API garantie aux plugins et lesquelles relèvent du package `io` non garanti ?
