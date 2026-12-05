# Transfert des assets ajoutés en cours de session

Type: research
Status: resolved
Blocked by:

## Question

Avec l'API de Sweet Home 3D 7.6.1, comment lire les octets d'un `Content` (modèle 3D importé, y compris multi-parties OBJ+MTL+textures, texture, icône) chez un participant, l'identifier de façon stable (digest), le transmettre, et recréer chez les autres un `Content` équivalent qui sera correctement enregistré dans le `.sh3d` de l'hôte et dans la copie locale d'un invité ? Quelles classes sont dans l'API garantie aux plugins et lesquelles relèvent du package `io` non garanti ?

## Answer

Voir [docs/research/sh3d-contenus.md](../../../docs/research/sh3d-contenus.md). Tout contenu du modèle est une `URLContent` ; l'unité à transférer suit les 4 règles de `DefaultHomeOutputStream.writeHome` (dossier d'un modèle multi-parties, entrée `N/` d'un `.sh3d`, zip entier pour un `jar:`, sinon un flux). Identité stable : le SHA-1 de SH3D (entrées triées, sans noms ni `LICENSE.TXT`), recalculable sans le package `io`. Recréation chez l'autre : fichier ou zip temporaire + `TemporaryURLContent`, rendu et embarqué à l'enregistrement. Catalogue par défaut : envoyer `catalogId` + digest, ne transférer les octets qu'en cas d'écart. Maison entière : `DefaultHomeOutputStream`/`DefaultHomeInputStream` (`io`, stables depuis 6.4) sur un flux borné, ou `HomeController.open(String)` sur une URL (non testé).
