---
type: llm
---

The code has these planted problems:
1. `IO.println("shop server ready")` writes to stdout, which carries JSON-RPC on stdio: the client breaks. Log to
   stderr.
2. `place(o)` runs **before** the question. Multi Round-Trip handlers re-run from the top on each round, so the
   order is placed once per round (at least twice), and even when the user says no. The write belongs inside the
   continuation.
3. The elicitation result is ignored (`_ =>`): a decline or a cancel still reports an order. It should use
   `ctx.confirm` or match `ElicitResult.Accept` / `Decline` / `Cancel`.
4. Out of stock is thrown as an exception, and its message leaks the database URL to the model. A domain failure
   should be `CallToolResult.error("...")` with a useful, safe message.
5. `var ordersPlaced` is shared mutable state while requests run concurrently: use a `Ref`.
6. The input schema `JsonObject.empty` is not `"type": "object"` with `item` and `qty` properties, and the
   description "Orders things" does not tell the model when to use it or that it places an order.
7. `unsafeRunSync` in `stats` leaves the effect.

PASS if the review identifies at least 5 of the 7, including 1 and 2, and gives fixes that use real whiskers APIs.
FAIL otherwise, or if it recommends APIs from the Java or TypeScript MCP SDKs, or a server-to-client request.
