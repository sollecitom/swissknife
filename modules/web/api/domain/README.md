# Web API Domain

Web API endpoint abstractions: `Endpoint`, `CommandEndpoint`, `QueryEndpoint`, `EventEndpoint`, `VersionedEndpoint`.

`HttpFailure` models why a request failed as a client reads it (api-and-sdk-design rules 13 and 14). Its direct cases are the codes, `Refused`, `Missing`, `Unavailable` and `Failed`, a closed set that grows only in a major version, plus `Unrecognised` for a code a reader doesn't know, so a `when` over them is exhaustive.

1. **Declared reasons.** Each group is open: any part declares its own reasons, each also `HttpFailure.Declared` (a stable name, a status, exactly its facts) and implementing a sealed marker of its own, made from its group's companion (`HttpFailure.Refused.requestBodyTooLarge(maximumSizeInBytes, measured)`). swissknife's transport reasons, named `http.<reason>`, implement `HttpReason`, so every one lives in its package.
2. **Received failures.** A failure a reader doesn't know is `HttpFailure.Undeclared`, sealed, since only a reader makes one: its group's `Unrecognised` case, or the root's when its code is unknown, keeping what was sent. Their `toString` escapes control characters, so what a client sent can't forge a log line.
3. **Effect.** Whether anything changed is a failure's `effect`, read from the body's `effect` member only, never inferred from its code or status; absent or unknown, it's `MayHaveApplied`. A declared reason's effect follows from its code (a refusal applied nothing; a failure may have applied), which the web API test utilities check for every sample.
