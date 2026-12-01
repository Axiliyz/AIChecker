package com.blindjudge.infrastructure.ai_detection.git

import java.nio.file.Path
import zio.test.ZIOSpecDefault
import zio.test.assertTrue
import zio.test.suite
import zio.test.test

object RepositorySnapshotLoaderSpec extends ZIOSpecDefault:
  private val root = Path.of("/repo")
  private def excluded(rel: String) = RepositorySnapshotLoader.isExcluded(root, root.resolve(rel))

  override def spec =
    suite("RepositorySnapshotLoader.isExcluded")(
      test("skips hidden folders and build output, keeps sources") {
        assertTrue(
          excluded(".cache/github-repositories/abc/Main.scala"),
          excluded(".git/x.scala"),
          excluded("project/target/Gen.scala"),
          !excluded("src/main/scala/Main.scala"),
          !excluded("build.sc")
        )
      }
    )
