# URL absolues dans les modèles reçus

Type: research
Status: claimed
Blocked by:

## Question

Un modèle reçu peut contenir des URL absolues : `init_from` d'un `.dae`, `mtllib` et `map_Kd` d'un `.obj`/`.mtl`, et l'équivalent dans les formats 3DS et LWS. Le récepteur irait alors chercher ces ressources chez l'hôte de son choix (requêtes vers le réseau local, fuite de l'IP), ou lirait des fichiers locaux via `file:` (voir [docs/research/xml-durcissement.md](../../../docs/research/xml-durcissement.md)). Quels chargeurs de SH3D résolvent quelles références, relatives ou absolues ? Peut-on refuser à la réception tout modèle qui référence quelque chose hors de son unité de transfert (ticket 06), sans rejeter les modèles légitimes du catalogue et des imports ? À quel coût ?
