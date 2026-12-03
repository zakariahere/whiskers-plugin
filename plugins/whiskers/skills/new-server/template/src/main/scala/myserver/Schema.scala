package myserver

import io.circe.syntax.*
import io.circe.{Json, JsonObject}

/** whiskers takes a tool's input schema as a JsonObject and derives nothing. These keep schemas short. */
object Schema:
  def obj(required: List[String], properties: (String, Json)*): JsonObject =
    JsonObject(
      "type"       -> "object".asJson,
      "properties" -> Json.obj(properties*),
      "required"   -> required.asJson
    )

  def string(description: String): Json  = field("string", description)
  def integer(description: String): Json = field("integer", description)
  def number(description: String): Json  = field("number", description)
  def boolean(description: String): Json = field("boolean", description)

  def enumOf(description: String, values: String*): Json =
    Json.obj("type" -> "string".asJson, "description" -> description.asJson, "enum" -> values.asJson)

  private def field(tpe: String, description: String): Json =
    Json.obj("type" -> tpe.asJson, "description" -> description.asJson)
