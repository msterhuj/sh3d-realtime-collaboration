# Granularité des opérations et groupes de propriétés

Type: grilling
Status: claimed
Blocked by: 01, 04

## Question

Quelle forme prend une opération (création, suppression, modification) pour chaque type d'objet, quels groupes de propriétés sont traités en bloc par la règle « dernière écriture gagnante » (ADR 0002), et comment traite-t-on les relations entre objets (jointures de murs, groupes de meubles, niveaux) et les changements que Sweet Home 3D ne notifie pas ?

À trancher aussi, d'après l'inventaire (ticket 04) : statut de `basePlanLocked`, `Level.viewable`, réglages photo/vidéo, heure et objectif des caméras (modèle partagé ou état de vue) ; traitement des réactions automatiques de SH3D à une opération distante (tailles en plan, niveau sélectionné, hauteur du visiteur, recalcul des groupes).

Le résultat est la table de propriétés : pour chaque classe, ses groupes, l'accès à chaque propriété et l'ordre d'application des setters. Le codec binaire, les créations et l'empreinte de l'état sont tous pilotés par cette table (ticket 03).
