# Stack technique du plugin

Type: grilling
Status: resolved
Blocked by: 01

## Question

Avec quoi construit-on le plugin de production : langage (Java seul ou autre langage JVM), outil de build et production du `.sh3p` aplati, bibliothèques autorisées (sérialisation, réseau) vs stdlib Java 8, compilation contre quel jar Sweet Home 3D, et stratégie de tests ?

## Answer

- **Langage** : Java seul, bytecode **Java 8** (seul niveau qui tourne sur toutes les installations : Win32 et Linux embarquent Java 8), compilé depuis un JDK récent.
- **Compilation** contre le `SweetHome3D-7.5.jar` officiel (aucun jar 7.6.1 n'est publié, seulement des installeurs), téléchargé par le build et vérifié par SHA-256 fixé dans le dépôt. Les packages utilisés sont identiques en 7.5 et 7.6.1.
- **Compatibilité entre participants** (remplace « même version de SH3D ») : même version du plugin et même format de fichier SH3D (`Home.CURRENT_VERSION`). 7.5 et 7.6.1 sont donc compatibles ; but futur : un plugin par génération de format, pas par version.
- **Build** : Gradle avec wrapper ; tâche qui produit le `.sh3p` aplati, tâche qui lance deux instances SH3D isolées.
- **Dépendances** : aucune à l'exécution en v1, uniquement la bibliothèque standard. Toute dépendance future est aplatie, relocalisée et justifiée par un ADR.
- **Tests** : JUnit 5 ; intégration sans interface (hôte + invités dans une JVM sur de vrais `Home`, comme `proto.Smoke`) ; checklist manuelle pour l'interface. CI GitHub Actions dès la publication sur GitHub.
- **Dépôt** : un seul module Gradle à la racine, pas de serveur.
- **Licence** : GPL-3.0-or-later ([ADR 0003](../../../docs/adr/0003-licence-gpl3.md)).
