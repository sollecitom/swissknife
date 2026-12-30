# OpenAPI Checking Checker

Compliance rules for OpenAPI specifications: operation ID casing, mandatory fields (info, operation, request body), versioning path prefix, path/parameter naming rules, request body content types, example validation against schemas (for `application/json` and every structured `+json` media type, such as `application/problem+json`, the rule is configured to check), and field-specific rules.

An inline OpenAPI 3.1 schema is checked as the JSON Schema it is, `type` included, so an example of another JSON type is refused. An OpenAPI 3.0 model casts a single example through its typed schema when it's set (a `StringSchema` turns any example into its text), so the rule sees only the text: under a 3.0 `type: string` schema, a number or boolean example passes.
