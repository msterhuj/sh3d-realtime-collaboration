# Durcir le parseur XML contre les modèles reçus

Type: research
Status: claimed
Blocked by:

## Question

Le chargeur de modèles Collada (`.dae`) de Sweet Home 3D utilise un `SAXParserFactory` non durci (voir [docs/research/sh3d-xml-fragments.md](../../../docs/research/sh3d-xml-fragments.md)). Un participant authentifié pourrait donc envoyer un modèle qui lit des fichiers locaux ou contacte un hôte arbitraire à l'ouverture (XXE). Une propriété système JAXP posée au chargement du plugin (`javax.xml.accessExternalDTD=""`, `accessExternalSchema`, limites d'expansion d'entités) neutralise-t-elle ces attaques dans toute la JVM, sur les Java embarqués par SH3D 7.5/7.6.1 (Java 8 sur Win32/Linux, plus récent ailleurs) ? Casse-t-elle un usage légitime de SH3D (import de modèles, `Home.xml`, catalogues, mise à jour) ? Si non, quel repli : valider ou réécrire les `.dae` reçus avant de les donner à SH3D ?
