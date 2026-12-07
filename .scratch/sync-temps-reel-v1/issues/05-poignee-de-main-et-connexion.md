# 05: Poignée de main complète et santé de la connexion

**What to build:** une session protégée et robuste : mot de passe optionnel, refus explicite d'une version différente, réseau non authentifié tenu à distance, connexions mortes ou lentes détectées. Spec : [../../sync-temps-reel/spec.md](../../sync-temps-reel/spec.md), module 7, « Modèle de menace » ; [ADR 0004](../../../docs/adr/0004-tcp-direct-sans-chiffrement.md) ; [ticket 03 de la carte](../../sync-temps-reel/issues/03-protocole.md).

**Blocked by:** 03, 04

**Status:** ready-for-agent

- [ ] `HELLO` (identifiant fixe du protocole, version du plugin, `Home.CURRENT_VERSION`, nom affiché) ; `HELLO` et le refus de version ont une forme figée pour toujours
- [ ] `CHALLENGE` (nonce, envoyé même sans mot de passe), `AUTH` = HMAC-SHA256(mot de passe, nonce), comparé en temps constant ; un `AUTH` raté attend 1 s avant de répondre
- [ ] Avant `AUTH`, seules des trames `HELLO`/`AUTH` bornées sont acceptées ; rien sur la maison avant `WELCOME` ; une trame de plus de 64 Mio coupe la connexion
- [ ] Ping toutes les 5 s si rien ne circule ; connexion morte après 15 s sans rien recevoir
- [ ] Toute fermeture volontaire passe par `BYE` avec un motif
- [ ] File d'écriture bornée ; si elle déborde, l'hôte coupe l'invité avec `BYE` `LENT`
- [ ] Mot de passe optionnel dans les dialogues, jamais mémorisé
- [ ] Interface : hôte injoignable (adresse et quoi vérifier, dialogue rouvert prérempli), mot de passe faux (dialogue rouvert avec le message), version différente (les deux versions et l'URL des releases, en texte copiable)
- [ ] Tests dans le harnais : mauvais mot de passe, version différente, trame trop grande avant `AUTH`, silence de 15 s, invité lent coupé
