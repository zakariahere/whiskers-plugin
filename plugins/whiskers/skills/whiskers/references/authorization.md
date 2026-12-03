# Authorization (OAuth 2.1, HTTP only)

stdio servers take credentials from their environment. Over HTTP, a server that leaves loopback needs
`ResourceAuth`.

Imports: `whiskers.http4s.auth._`, `whiskers.http4s.WhiskersEmber`, `org.http4s.implicits._`,
`com.comcast.ip4s._`.

## Protecting a server

<!-- snip: Auth.scala#resource-auth -->
```scala
def publicServer(server: McpServer[IO], http: Client[IO]): Resource[IO, Server] = {
  val self = uri"https://mcp.example.com/mcp" // the exact URL clients use: tokens must name it as audience
  val auth = new ResourceAuth[IO](
    ProtectedResource(self, List("https://auth.example.com"), List("notes:read", "notes:write")),
    TokenValidator.introspection(http, uri"https://auth.example.com/introspect", self),
    ResourceAuth.scopesByTool(Map("delete_note" -> Set("notes:write")))
  )
  // Off loopback only with auth in front: 401 + resource metadata, 403 insufficient_scope.
  WhiskersEmber.server(server, host = ipv4"0.0.0.0", port = port"8080", auth = Some(auth))
}
```

`ResourceAuth` serves the Protected Resource Metadata (RFC 9728) and answers `401` with
`WWW-Authenticate: Bearer resource_metadata=...`. It answers `403 insufficient_scope` when a tool needs more
scope than the token has. Tokens are checked for their audience (RFC 8707), so a token issued for another server
is refused. `TokenValidator.static(Map(token -> AuthInfo(...)))` is for tests, and `TokenValidator { token => ... }`
plugs in JWT validation.

## Who is calling

<!-- snip: Auth.scala#caller -->
```scala
val whoami: ServerTool[IO] =
  ServerTool[IO](Tool("whoami", "Says who the caller is", Tool.NoArguments)) { (_, ctx) =>
    // None on stdio and on HTTP servers without ResourceAuth
    val who = ctx.auth.flatMap(_.subject).getOrElse("anonymous")
    IO.pure(Reply.complete(CallToolResult.text(who)))
  }
```

`AuthInfo` has `subject`, `clientId`, `scopes`, `expiresAtEpochSeconds` and `claims`. Task ids are bound to
`subject` and `clientId`: another caller is told the task does not exist.

## Client side

<!-- snip: Auth.scala#oauth-client -->
```scala
val signedIn: Resource[IO, McpClient[IO]] =
  WhiskersEmber.oauthClient[IO](
    uri"https://mcp.example.com/mcp",
    Implementation("my-app", "1.0.0"),
    OAuthConfig(Authorizer.loopbackRedirect(port"8765"), clientName = "My App"),
    Authorizer.loopback[IO](port"8765", open = Some(Authorizer.openInBrowser[IO](_)))
  ) // discovery, registration, PKCE, refresh and scope step-up all happen inside
```

The client discovers the authorization server and checks its `issuer`. It then registers (pre-registered
credentials, a Client ID Metadata Document, or Dynamic Client Registration as a fallback) and runs PKCE (S256)
with `resource` indicators. It validates the redirect by `iss` (RFC 9207), refreshes tokens before they expire,
and steps up scopes on a `403`. Pass a `TokenStore` to keep tokens between runs. An OAuth failure is fatal: the
client never falls back to the 2025 protocol because of one.
