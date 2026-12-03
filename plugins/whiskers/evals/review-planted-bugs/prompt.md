---
description: Finds the planted misuse in a whiskers server
tags: [review]
max_turns: 20
allowed_tools: [Read, Glob, Grep, Skill, Agent]
---

Review this whiskers MCP server a colleague wrote, and list what is wrong and how to fix each issue. Reply in the
chat; do not write files.

```scala
import cats.effect.{IO, IOApp}
import cats.effect.unsafe.implicits.global
import io.circe.{Decoder, JsonObject}
import whiskers._
import whiskers.server._
import whiskers.stdio.StdioServer

final case class Order(item: String, qty: Int)
object Order { implicit val d: Decoder[Order] = Decoder.forProduct2("item", "qty")(Order.apply) }

object Shop extends IOApp.Simple {
  var ordersPlaced = 0
  val stock: Map[String, Int] = Map("cat food" -> 3)

  def place(o: Order): IO[Unit] = IO { ordersPlaced += 1 }

  val order: ServerTool[IO] =
    ServerTool.typed[IO, Order](Tool("order", "Orders things", JsonObject.empty)) { (o, ctx) =>
      if (stock.getOrElse(o.item, 0) < o.qty)
        throw new RuntimeException(s"out of stock (db=jdbc:postgresql://prod-db:5432/shop)")
      place(o) *> ctx.elicit("ok", InputRequest.confirm(s"Order ${o.qty} x ${o.item}?")) { _ =>
        IO.pure(Reply.complete(CallToolResult.text(s"Ordered. Total orders: $ordersPlaced")))
      }
    }

  val server: McpServer[IO] = McpServer.builder[IO](Implementation("shop", "1.0")).withTool(order).build

  def stats: Int = IO(ordersPlaced).unsafeRunSync()

  def run: IO[Unit] = IO.println("shop server ready") *> StdioServer.run(server)
}
```
