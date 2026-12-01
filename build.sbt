ThisBuild / scalaVersion := "3.3.6"
ThisBuild / scalacOptions ++= Seq("-deprecation", "-feature", "-Wunused:all")
ThisBuild / version := "0.1.0"
ThisBuild / organization := "com.blindjudge"

lazy val root = project
  .in(file("."))
  .settings(
    name := "blindjudge-ai-detector",
    libraryDependencies ++= Seq(
      "dev.zio" %% "zio" % "2.0.22",
      "dev.zio" %% "zio-streams" % "2.0.22",
      "dev.zio" %% "zio-json" % "0.6.2",
      ("org.scalameta" % "scalameta" % "4.9.9").cross(CrossVersion.for3Use2_13),
      "org.eclipse.jgit" % "org.eclipse.jgit" % "6.10.0.202406032230-r",
      "com.typesafe" % "config" % "1.4.3",
      "dev.zio" %% "zio-test" % "2.0.22" % Test,
      "dev.zio" %% "zio-test-sbt" % "2.0.22" % Test,
      "org.typelevel" %% "cats-core" % "2.12.0",
      "org.scalacheck" %% "scalacheck" % "1.18.1" % Test
    ),
    testFrameworks += new TestFramework("zio.test.sbt.ZTestFramework"),
    assembly / assemblyJarName := "blindjudge.jar",
    assembly / assemblyMergeStrategy := {
      case PathList("META-INF", "services", xs @ _*) => MergeStrategy.concat
      case PathList("META-INF", xs @ _*)             => MergeStrategy.discard
      case PathList("reference.conf")                => MergeStrategy.concat
      case PathList("module-info.class")             => MergeStrategy.discard
      case x                                         => MergeStrategy.first
    }
  )
