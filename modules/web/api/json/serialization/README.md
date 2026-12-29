# Web API JSON Serialization

`HttpFailureJsonSerde` writes and reads `HttpFailure`s as `application/problem+json` bodies (RFC 9457):

```json
{ "type": "/problems/refused", "reason": "http.request-body-too-large", "status": 413, "effect": "not-applied", "maximum-size-in-bytes": 1048576 }
```

`type` is the code, `reason` the reason's stable name, `effect` whether anything changed (`applied`, `not-applied`, `may-have-applied`), and the remaining members the reason's facts, in kebab-case. No member is English: clients word the failure.

The serde writes and reads the reasons it has a codec for, each an `HttpReasonJsonCodec`; `HttpReason.jsonCodecs` covers swissknife's, and `HttpFailure.jsonSerde` uses only those. A part declaring reasons of its own builds a serde with its codecs added. It knows nothing of any published schema.

Reading never fails on a JSON object; what it doesn't recognise keeps what was sent:

1. a `type` other than the four codes, or none (`about:blank`), reads as `HttpFailure.Unrecognised`;
2. a reason without a codec, one sent under another code, one whose facts don't read, or one sent with an effect other than its own reads as its code's `Unrecognised`, while facts it doesn't know beside a known reason's are ignored, as RFC 9457 asks;
3. an `effect` it doesn't know, or none, reads as `may-have-applied`, so a caller never assumes nothing happened;
4. the `status` member is advisory (RFC 9457 §3.1.2) and never decides the case.
