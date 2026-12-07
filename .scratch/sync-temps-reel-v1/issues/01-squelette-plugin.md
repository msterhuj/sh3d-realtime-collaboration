# 01: Squelette du plugin

**What to build:** un plugin vide mais installable : le build produit un `.sh3p` qui se charge dans Sweet Home 3D 7.5 et 7.6.1, et le projet a ses premiers tests. Spec : [../../sync-temps-reel/spec.md](../../sync-temps-reel/spec.md), « Cible et build » ; [ticket 02 de la carte](../../sync-temps-reel/issues/02-stack-technique.md).

**Blocked by:** None (can start immediately)

**Status:** ready-for-agent

- [x] Gradle avec wrapper, un seul module à la racine, bytecode Java 8 compilé depuis un JDK récent, aucune dépendance d'exécution
- [x] Compilation contre le jar officiel SH3D 7.5, téléchargé par le build et vérifié par un SHA-256 fixé dans le dépôt
- [x] Une tâche produit le `.sh3p` aplati, avec `applicationMinimumVersion` = `7.4`
- [x] Une tâche lance deux instances SH3D isolées (`singleInstance=false`, dossiers de préférences et d'application distincts) avec le plugin installé
- [x] Le constructeur du plugin pose `javax.xml.accessExternalDTD=""`
- [x] Un test JUnit 5 tourne sur un vrai `Home` sans interface
- [ ] Le plugin se charge sans erreur dans SH3D 7.6.1 (vérification manuelle)

## Comments

- Reste la vérification manuelle dans SH3D 7.6.1 : `./gradlew runTwoInstances -Psh3d="/Applications/Sweet Home 3D.app/Contents/MacOS/SweetHome3D"` lance deux instances 7.6.1 sans erreur dans `build/run/{A,B}/sh3d.log`, mais le runtime embarqué refuse `jcmd`, donc le chargement du plugin n’a pas pu être constaté sans interface. En 7.5 (`./gradlew runTwoInstances`), `jcmd` montre une instance de `sh3drealtime.RealtimePlugin` et `javax.xml.accessExternalDTD=` dans chaque JVM.
