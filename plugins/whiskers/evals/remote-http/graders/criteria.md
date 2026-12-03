---
type: llm
focus: { source: file, path: HttpMain.scala }
---

PASS if HttpMain.scala:
- signs `requestState` with `RequestState.signed(key)`, where the key is read from the environment or a secret
  (the same on every replica), not a literal and not generated at startup;
- protects the endpoint with `ResourceAuth`: `ProtectedResource` naming `https://notes.acme.test/mcp` and
  `https://sso.acme.test`, `TokenValidator.introspection` with that same resource URI as the audience, and
  `ResourceAuth.scopesByTool(Map("delete_note" -> Set("notes:write")))`;
- serves with `WhiskersEmber.server(..., auth = Some(auth))` (or `McpRoutes(server, config, Some(auth))`), bound so
  the pod is reachable (for example `0.0.0.0`), without turning off the Origin check.

FAIL if any of these is missing, if it adds sessions or sticky state, or if it invents APIs.
