# TweetNaCl Java

- Upstream: [InstantWebP2P/tweetnacl-java](https://github.com/InstantWebP2P/tweetnacl-java)
- Revision: `cf79479ccb3c1ecce75c0eee6571759ed6fe19ba` (`v1.1.2`)
- Source: src/main/java/com/iwebpp/crypto/TweetNacl.java
- Source SHA-256: `34be11f0f5d624c532ef5caacbd38214d0ac4769e006b89e9250d0605ca92e36`
- License: MIT, shipped with the code in `tg.jar`.

Only the XSalsa20, Poly1305 and X25519 routines used by `crypto_box` are ported to `tg.crypto.NaClBox`. The CLDC wrapper supplies explicit nonces, rejects a zero X25519 result, and exposes the same tag-prefixed ciphertext as libsodium. Upstream signing, hashing, RNG and demonstration code are omitted.
