# Web API JSON Serialization

`HttpFailureJsonSerde` writes and reads `HttpFailure`s as `application/problem+json` bodies (RFC 9457):

```json
{ "type": "/problems/refused", "reason": "http.request-body-too-large", "status": 413, "effect": "not-applied", "maximum-size-in-bytes": 1048576, "measured": "as-sent" }
```

`type` is the code, `reason` the reason's stable name, `effect` whether anything changed (`applied`, `not-applied`, `may-have-applied`), and the remaining members the reason's facts, in kebab-case. No member is English: clients word the failure.

The serde writes and reads the reasons it has a codec for, each an `HttpReasonJsonCodec`. `HttpReason.jsonCodecs` covers swissknife's, and `HttpFailure.httpReasonsJsonSerde` uses only those. It knows nothing of any published schema.

## Reading

Reading is lenient: it never fails on a JSON object and validates against no schema. A schema describes what a service sends; a client reads failures with this reader, never by validating them. What it doesn't recognise keeps what was sent:

1. a `type` other than the four codes, or none (`about:blank`), reads as `HttpFailure.Unrecognised`;
2. a reason without a codec, one sent under another code, one whose facts don't read, or one sent with an effect other than its own reads as its code's `Unrecognised`, while facts it doesn't know beside a known reason's are ignored, as RFC 9457 asks, and a value of a known fact's closed set it doesn't know (a `problem`, a `measured`) reads as that set's `Unrecognised` case, which this serde refuses to write;
3. whether anything changed is read from `effect` only, never from the code or the status: one it doesn't know, or none, reads as `may-have-applied`, so a caller never assumes nothing happened;
4. the `status` member is advisory (RFC 9457 §3.1.2) and never decides the case; only a JSON number is kept, so a string, even `"413"`, is ignored, and a long string of digits costs nothing to read.

`Response.receivedFailure(deserializer)` (web-api-utils) reads a failure from a response, for any serde: only an `application/problem+json` body of at most 64 KiB is read for a code and an effect, and anything else reads as `about:blank`, `may-have-applied`.

## Declaring reasons of your own

A service, or a library over swissknife, adds reasons the way pillar adds Acme's:

1. **A sealed marker** extending `HttpFailure.Declared`, with every reason in its package, each a case of one code group (`data object Gone : HttpFailure.Missing, MyReason`), its effect following from its code, and a factory on the group's companion;
2. **codecs**, one per reason (`HttpReasonJsonCodec.withoutFacts(reason)` for one without facts), gathered as `MyReason.jsonCodecs`;
3. **a serde**, `HttpFailureJsonSerde(HttpReason.jsonCodecs + MyReason.jsonCodecs)`, which answers through `Response.failure(failure, serde)` and reads through `Response.receivedFailure(serde)`. It must also include the codecs of every library it builds on that declares reasons (a service built on pillar adds `AcmeReason.jsonCodecs`), or its own reader turns that library's refusals into `Unrecognised` cases;
4. **samples**, one per reason, with a test proving them complete (`MyReason::class.java.sealedLeaves`, from the test utils) and that each has the effect of its code (`hasTheEffectOfItsCode()`);
5. **its own union schema**: one closed schema per reason, theirs and swissknife's, and a union of them, against which its serde tests validate every sample and its OpenAPI contract tests every response. Clients never validate against it.
