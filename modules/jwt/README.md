# JWT

JWT domain types, and jose4j-based issuing and processing.

## Algorithms

Defaults follow the post-quantum guidance in NSA's CNSA 2.0: ML-DSA signatures, no 256-bit elliptic curves, and RSA of at
least 3072 bits as the interim measure where post-quantum algorithms aren't usable yet.

| Use | Accepted by default | Opt-in |
|-----|---------------------|--------|
| Signatures | ML-DSA-44, ML-DSA-65, ML-DSA-87, RS256, RS384, RS512 | EdDSA (Ed25519) |
| Encryption key establishment | RSA-OAEP-256, direct | ECDH-ES (X25519) |
| RSA keys | at least 3072 bits, enforced by issuers and audiences | none |

Opting in means passing the algorithm in `acceptableSignatureAlgorithms` or
`acceptableEncryptionKeyEstablishmentAlgorithms` to `newJwtProcessorConfiguration` or `newAudienceSpecificJwtProcessor`.
Issuers encrypt with RSA-OAEP-256 for RSA audiences and ECDH-ES for X25519 ones.

## Post-quantum

**Signatures: ML-DSA, supported.** RFC 9964 registers `ML-DSA-44`, `ML-DSA-65` and `ML-DSA-87` as JOSE algorithms.
jose4j doesn't implement them, so `MLDSAJoseSignatureAlgorithm` adds them to jose4j on top of the JDK's ML-DSA, and the
issuers and processors register it before use. Issue with `newMLDSAJwtIssuer`; processors verify with the issuer's
public key.

**Still waiting.** Status checked on 2026-12-03:

1. **ML-KEM key establishment for JWE.** Still an IETF draft, and not in jose4j, so encryption stays RSA-OAEP-256.
2. **ML-DSA keys from a JWKS.** jose4j can't parse the `AKP` key type, so a processor resolving keys from a JWKS
   couldn't verify ML-DSA tokens. The processors take the issuer's public key directly.
3. **Keycloak issuing ML-DSA tokens.** From 26.5, its core library defines the ML-DSA algorithms and parses `AKP` keys,
   but 26.8.2, the latest release, still has no key provider or signer for them, so its tokens stay RSA or ECDSA.

Revisit when jose4j or Keycloak ships ML-DSA support, or JOSE ML-KEM is standardised.
