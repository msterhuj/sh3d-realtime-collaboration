# Inventaire du modèle à synchroniser

Type: research
Status: resolved
Blocked by:

## Question

Pour Sweet Home 3D 7.6.1, quelle est la liste exhaustive des classes du modèle persistées dans le `.sh3d` et, pour chacune, de ses propriétés modifiables (setter, type, événement émis ou non, `*.Property` correspondante) ? Inclure les relations entre objets (jointures de murs, niveaux, enfants de groupes, portes/fenêtres dans les murs, textures, matériaux, `HomeEnvironment`, `Compass`, points de vue enregistrés, propriétés personnalisées), les changements non notifiés et comment ils pourraient être détectés, et ce qui relève de l'état de vue à ne pas synchroniser.

## Answer

Voir [docs/research/sh3d-inventaire-modele.md](../../../docs/research/sh3d-inventaire-modele.md). Points structurants : 15 classes `HomeObject` + `Home` + 11 types valeur ; plusieurs changements silencieux (dont un bug SH3D : `setModelTransformations` émet `MODEL_MATERIALS`) avec un moyen de détection pour chacun ; beaucoup d'état de vue rangé dans les propriétés du `Home` (préfixe `com.eteks.sweethome3d.`) et dans le modèle (niveau sélectionné, caméras, tri) ; appliquer une opération distante déclenche des réactions locales de SH3D qui ne doivent pas repartir ; relations stockées limitées (niveau, jonctions de murs non réciproques, enfants de groupes) ; les gestes émettent des états intermédiaires, d'où des groupes de propriétés envoyés par lot.
