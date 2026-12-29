# Web API Domain

Web API endpoint abstractions: `Endpoint`, `CommandEndpoint`, `QueryEndpoint`, `EventEndpoint`, `VersionedEndpoint`.

`HttpFailure` models why a request failed as a client reads it (api-and-sdk-design rules 13 and 14): its group is the code (`Refused`, `Missing`, `Unavailable`, `Failed`), a closed set that grows only in a major version; each `Declared` reason has a stable name, a status, an `Effect` and exactly its facts, made from its group's companion (`HttpFailure.Refused.requestBodyTooLarge(maximumSizeInBytes)`). Groups are open: any part declares its own reasons, each implementing a sealed marker of its own. swissknife's transport reasons, named `http.<reason>`, implement `HttpReason`, so every one lives in its package. A failure a reader doesn't know is `Undeclared`, kept as it was sent: its group's `Unrecognised` case, or the root's when its code is unknown.
