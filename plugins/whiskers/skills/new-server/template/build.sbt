val whiskersVersion = "0.2.0"

ThisBuild / scalaVersion := "3.3.6"
ThisBuild / scalacOptions ++= Seq("-deprecation", "-feature")

lazy val root = project
  .in(file("."))
  .settings(
    name := "my-server",
    libraryDependencies ++= Seq(
      "io.github.zakariahere" %% "whiskers"          % whiskersVersion,
      "org.typelevel"         %% "munit-cats-effect" % "2.2.1" % Test
    ),
    // `sbt assembly` writes target/scala-3.3.6/my-server.jar: what an MCP host launches with `java -jar`.
    // (Never register `sbt run` with a host: sbt prints to stdout, which is the protocol channel.)
    assembly / assemblyJarName := "my-server.jar",
    assembly / mainClass       := Some("myserver.Main")
  )
