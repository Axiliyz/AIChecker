package com.blindjudge

import java.nio.file.Files
import zio.test.ZIOSpecDefault
import zio.test.assertTrue
import zio.test.suite
import zio.test.test

object SubmissionDirsSpec extends ZIOSpecDefault:
  override def spec =
    suite("Boot.submissionDirs")(
      test("keeps visible folders with Scala code, skips hidden and code-less ones") {
        val root = Files.createTempDirectory("submissions")
        for dir <- List("ivanov/src", "petrov", ".cache/x", "docs") do
          Files.createDirectories(root.resolve(dir))
        Files.writeString(root.resolve("ivanov/src/Main.scala"), "object Main")
        Files.writeString(root.resolve("petrov/App.scala"), "object App")
        Files.writeString(root.resolve(".cache/x/Gen.scala"), "object Gen")
        Files.writeString(root.resolve("docs/readme.md"), "text")

        assertTrue(Boot.submissionDirs(root).map(_.getFileName.toString) == Vector("ivanov", "petrov"))
      }
    )
