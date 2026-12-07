# TCP direct, sans chiffrement, mot de passe par défi-réponse

Les invités se connectent à l'hôte en TCP direct, avec des trames préfixées par leur longueur. Le contenu de la maison circule en clair : le réseau local est de confiance, et pour un accès distant le VPN maillé des participants (Tailscale) chiffre déjà. Le mot de passe optionnel ne circule jamais : l'hôte envoie un nonce, l'invité répond par HMAC-SHA256(mot de passe, nonce).

## Considered Options

- WebSocket : écarté. Java 8 n'en a pas dans sa bibliothèque standard (il n'arrive qu'en Java 11), donc il faudrait une dépendance. Son seul apport ici serait le découpage en messages et le ping, une centaine de lignes. Il ajouterait en plus une requête HTTP à analyser avant l'authentification. Il ne vaut que pour un client navigateur ou un proxy HTTP, hors du périmètre de la v1.
- TLS : écarté. Java 8 n'a pas d'API publique pour générer un certificat auto-signé, et sa pile TLS ne gère pas les clés partagées (PSK) dérivées d'un mot de passe.

## Consequences

- Sur un réseau local non fiable, une personne qui écoute le trafic voit la maison.
- Le serveur v2 visé (plusieurs maisons, travail à distance) devra rouvrir la question du transport et du chiffrement.
