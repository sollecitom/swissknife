# JSON Parsing

Strict parsing of JSON text into org.json values: `JSONObject.parse` and `JSONArray.parse` accept only standard JSON (RFC 8259, without lone surrogates), `attemptToParse` tells whether text or UTF-8 bytes are JSON as a `JsonParsing` result, whose `Malformed` case names how they fell short (not UTF-8, not JSON, over a limit, refused on policy, or the wrong kind of value), and `parseLeadingValue` reads the object a text starts with. It depends on org.json and jackson-core alone, so any module can parse JSON without the rest of `json-utils`.
