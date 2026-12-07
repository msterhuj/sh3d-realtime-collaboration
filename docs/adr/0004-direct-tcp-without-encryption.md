# Direct TCP, no encryption, challenge-response password

Guests connect to the host over direct TCP, with length-prefixed frames. The home's content travels in clear text: the local network is trusted, and for remote access the participants' mesh VPN (Tailscale) already encrypts. The optional password never travels: the host sends a nonce, the guest answers with HMAC-SHA256(password, nonce).

## Considered Options

- WebSocket: rejected. Java 8 has none in its standard library (it only arrives in Java 11), so it would need a dependency. Its only contribution here would be message framing and ping, about a hundred lines. It would also add an HTTP request to parse before authentication. It is only worth it for a browser client or an HTTP proxy, outside the v1 scope.
- TLS: rejected. Java 8 has no public API to generate a self-signed certificate, and its TLS stack does not support pre-shared keys (PSK) derived from a password.

## Consequences

- On an untrusted local network, someone listening to the traffic sees the home.
- The targeted v2 server (several homes, remote work) will have to reopen the question of transport and encryption.
