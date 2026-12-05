# Prototype : synchroniser le déplacement d'un meuble sans écho

Type: prototype
Status: open
Blocked by:

## Question

Un plugin jetable (stdlib Java 8 uniquement) permet-il, entre un hôte et un invité Sweet Home 3D 7.6.1 :

1. que l'invité reçoive le plan de l'hôte en rejoignant ;
2. qu'un déplacement de meuble soit diffusé en continu dans les deux sens, sans écho ni boucle ;
3. que Ctrl+Z n'annule que ses propres actions, et que l'annulation soit diffusée ;
4. que deux participants tirant le même meuble en même temps convergent vers le même état ;

et qu'est-ce qui casse ? Murs, assets importés, mot de passe : hors prototype. Le verdict doit dire pour chaque point : validé, validé avec contournement (lequel), ou invalidé.
