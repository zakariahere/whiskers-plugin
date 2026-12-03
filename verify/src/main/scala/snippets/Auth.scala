package snippets

import cats.effect.{IO, Resource}
import com.comcast.ip4s._
import org.http4s.client.Client
import org.http4s.implicits._
import org.http4s.server.Server
import whiskers._
import whiskers.client.McpClient
import whiskers.http4s.WhiskersEmber
import whiskers.http4s.auth._
import whiskers.server._

object Auth {

  // snip:start resource-auth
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
  // snip:end

  // snip:start caller
  val whoami: ServerTool[IO] =
    ServerTool[IO](Tool("whoami", "Says who the caller is", Tool.NoArguments)) { (_, ctx) =>
      // None on stdio and on HTTP servers without ResourceAuth
      val who = ctx.auth.flatMap(_.subject).getOrElse("anonymous")
      IO.pure(Reply.complete(CallToolResult.text(who)))
    }
  // snip:end

  // snip:start oauth-client
  val signedIn: Resource[IO, McpClient[IO]] =
    WhiskersEmber.oauthClient[IO](
      uri"https://mcp.example.com/mcp",
      Implementation("my-app", "1.0.0"),
      OAuthConfig(Authorizer.loopbackRedirect(port"8765"), clientName = "My App"),
      Authorizer.loopback[IO](port"8765", open = Some(Authorizer.openInBrowser[IO](_)))
    ) // discovery, registration, PKCE, refresh and scope step-up all happen inside
  // snip:end
}
