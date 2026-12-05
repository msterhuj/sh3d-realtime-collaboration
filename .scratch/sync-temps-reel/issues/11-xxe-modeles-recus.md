# Durcir le parseur XML contre les modèles reçus

Type: research
Status: resolved
Blocked by:

## Question

Le chargeur de modèles Collada (`.dae`) de Sweet Home 3D utilise un `SAXParserFactory` non durci (voir [docs/research/sh3d-xml-fragments.md](../../../docs/research/sh3d-xml-fragments.md)). Un participant authentifié pourrait donc envoyer un modèle qui lit des fichiers locaux ou contacte un hôte arbitraire à l'ouverture (XXE). Une propriété système JAXP posée au chargement du plugin (`javax.xml.accessExternalDTD=""`, `accessExternalSchema`, limites d'expansion d'entités) neutralise-t-elle ces attaques dans toute la JVM, sur les Java embarqués par SH3D 7.5/7.6.1 (Java 8 sur Win32/Linux, plus récent ailleurs) ? Casse-t-elle un usage légitime de SH3D (import de modèles, `Home.xml`, catalogues, mise à jour) ? Si non, quel repli : valider ou réécrire les `.dae` reçus avant de les donner à SH3D ?

## Answer

Voir [docs/research/xml-durcissement.md](../../../docs/research/xml-durcissement.md).

- **Propriété globale** : le plugin fixe `javax.xml.accessExternalDTD=""` dans son constructeur. SH3D crée un nouveau `SAXParser` à chaque analyse (`DAELoader`, `DefaultHomeInputStream`, vérification des mises à jour), avec le Xerces interne du JDK. Le JDK lit la propriété à chaque création de parseur : la fixer après le démarrage de SH3D suffit donc. Testé sur les JDK 17 et 21 (lecture de fichier, entités paramètres, DTD externes, exfiltration hors bande : tout est bloqué). Pour Java 8, 11 et 15, la conclusion repose sur la lecture des sources, sans exécution. La doc du JDK dit que le moment de lecture n'est pas spécifié. Les attaques par expansion d'entités sont déjà bornées par les limites par défaut du JDK.
- **Rien de cassé dans SH3D** : `Home.xml` et le fichier des mises à jour n'ont pas de DOCTYPE, les schémas Collada ne sont jamais chargés, `java.util.prefs` fournit sa propre DTD. Seul risque : un autre plugin qui chargerait des DTD externes.
- **Seconde défense, sur chaque modèle reçu** : avant de créer la `TemporaryURLContent`, une pré-analyse refuse le modèle dès qu'elle voit un DOCTYPE. Elle décode le texte comme SH3D (UTF-16, BOM). On vérifie par le contenu, pas par l'extension : `ModelManager` essaie OBJ, DAE, 3DS puis LWS quel que soit le nom du fichier.
- **Hors de ce ticket** (lu dans le code, non testé) : des URL absolues dans un modèle peuvent faire contacter un hôte arbitraire (ticket 12). Une maison reçue sans `Home.xml` serait relue par désérialisation Java (contrainte ajoutée au ticket 09).
