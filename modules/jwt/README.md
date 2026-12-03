# JWT

JWT domain types, and jose4j-based issuing and processing.

## Algorithms

Defaults follow the post-quantum guidance in NSA's CNSA 2.0: no 256-bit elliptic curves, and RSA of at least 3072 bits
as the interim measure until post-quantum JOSE algorithms are usable.

| Use | Accepted by default | Opt-in |
|-----|---------------------|--------|
| Signatures | RS256, RS384, RS512 | EdDSA (Ed25519) |
| Encryption key establishment | RSA-OAEP-256, direct | ECDH-ES (X25519) |
| RSA keys | at least 3072 bits, enforced by issuers and audiences | none |

Opting in means passing the algorithm in `acceptableSignatureAlgorithms` or
`acceptableEncryptionKeyEstablishmentAlgorithms` to `newJwtProcessorConfiguration` or `newAudienceSpecificJwtProcessor`.
Issuers encrypt with RSA-OAEP-256 for RSA audiences and ECDH-ES for X25519 ones.

## Post-quantum: waiting

ML-DSA signatures and ML-KEM key establishment are the target. Swissknife's cryptography modules already implement
both, and JDK 24+ ships them. JWTs can't use them yet. Status checked on 2026-12-03:

1. **The standard exists for signatures.** RFC 9964 registers `ML-DSA-44`, `ML-DSA-65` and `ML-DSA-87` as JOSE
   algorithms, with the `AKP` key type. ML-KEM for JOSE is still an IETF draft.
2. **jose4j doesn't support them.** 0.9.7, the latest release, has no ML-DSA or ML-KEM. It does let applications
   register their own signature algorithms, so ML-DSA could be added here on top of the JDK's implementation.
3. **Keycloak can't issue them.** From 26.5, its core library defines the ML-DSA algorithms and parses `AKP` keys,
   but 26.8.2, the latest release, still has no key provider or signer for them, so its tokens stay RSA or ECDSA.

Revisit when jose4j or Keycloak ships ML-DSA support.
