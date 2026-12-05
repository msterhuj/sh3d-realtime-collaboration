# L'hôte héberge la maison partagée dans son Sweet Home 3D

Pour des petits projets à 2–5 personnes, la personne qui possède le `.sh3d` l'« ouvre au réseau » depuis son Sweet Home 3D (comme « Open to LAN » dans Minecraft) : le plugin de l'hôte embarque le serveur, les invités s'y connectent par adresse sur le réseau local. Pas de serveur central : le fichier reste chez son propriétaire, rien à déployer ni à maintenir.

## Considered Options

- Serveur central auto-hébergé (Docker sur homelab) faisant autorité et persistant les maisons : écarté, infrastructure à maintenir et persistance dupliquée du `.sh3d` pour un usage ponctuel.

## Consequences

- La session s'arrête quand l'hôte part ; pas de migration d'hôte.
- Réseau local uniquement ; l'accès distant passe par un VPN maillé (Tailscale ou équivalent), hors du produit.
- La persistance est le `.sh3d` de l'hôte, enregistré normalement par l'hôte.
