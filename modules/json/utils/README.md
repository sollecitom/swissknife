# JSON Utils

JSON serialization/deserialization framework with `JsonSerde`, `JsonSerializer`, and `JsonDeserializer` interfaces, JSON schema validation support, and compliance checking rules (mandatory additionalProperties, disallow const keyword, whitelisted field name alphabets).

The `getRequired*` extension functions in `JsonExtensions.kt` use `!!` and unchecked casts. This is by design — they are intended for use after the payload has been validated (e.g., JWT verification, schema validation). They assume the fields exist and have the correct types.

A hostile payload can't make a reader parse a long string of digits, which takes time growing with the square of its length (about 20 s for a million digits): `getIntOrNull`, `getLongOrNull` and `getIntArrayOrNull` read JSON numbers only and refuse a number written as text, naming the field, while `getBigIntegerOrNull` and `getBigDecimalOrNull`, which read a number written as text as org.json does, read one longer than `JsonParsing.MAX_NUMBER_LENGTH` characters (1,000, the bound JSON parsing puts on a number) as absent.
