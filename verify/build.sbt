// Compiles and tests every Scala snippet the plugin's skills quote, against the published whiskers, on both
// Scala versions whiskers supports.
//
// The skill references never contain code that is not in this project: `node scripts/snippets.mjs` copies each
// `// snip:start NAME` ... `// snip:end` region into the Markdown block that names it, and `--check` fails CI
// when the two disagree. Bump `whiskersVersion` when a new release ships, then fix whatever stops compiling.

val whiskersVersion = "0.2.0"

ThisBuild / scalaVersion       := "3.3.6"
ThisBuild / crossScalaVersions := Seq("3.3.6", "2.13.18")
ThisBuild / scalacOptions ++= Seq("-deprecation", "-feature", "-Xfatal-warnings")

lazy val verify = project
  .in(file("."))
  .settings(
    name := "whiskers-plugin-verify",
    libraryDependencies ++= Seq(
      "io.github.zakariahere" %% "whiskers"          % whiskersVersion,
      "io.github.zakariahere" %% "whiskers-http4s"   % whiskersVersion,
      "org.typelevel"         %% "munit-cats-effect" % "2.2.1"  % Test,
      "org.slf4j"              % "slf4j-nop"         % "2.0.17" % Test
    ),
    Test / fork := true
  )
