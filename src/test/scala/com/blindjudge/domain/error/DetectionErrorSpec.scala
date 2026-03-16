package com.blindjudge.domain.error

import zio.test.ZIOSpecDefault
import zio.test.assertTrue
import zio.test.suite
import zio.test.test

object DetectionErrorSpec extends ZIOSpecDefault:
  override def spec =
    suite("DetectionError")(
      test("InvalidInput carries message") {
        val error: DetectionError = DetectionError.InvalidInput("bad input")
        assertTrue(error.message == "bad input")
      },
      test("RepositoryAccess carries message") {
        val error: DetectionError = DetectionError.RepositoryAccess("access denied")
        assertTrue(error.message == "access denied")
      },
      test("RepositoryClone carries message") {
        val error: DetectionError = DetectionError.RepositoryClone("clone failed")
        assertTrue(error.message == "clone failed")
      },
      test("RepositoryInspection carries message") {
        val error: DetectionError = DetectionError.RepositoryInspection("inspection failed")
        assertTrue(error.message == "inspection failed")
      },
      test("AnalysisFailed carries message") {
        val error: DetectionError = DetectionError.AnalysisFailed("analysis broke")
        assertTrue(error.message == "analysis broke")
      },
      test("all variants are subtypes of DetectionError") {
        val errors: List[DetectionError] = List(
          DetectionError.InvalidInput("a"),
          DetectionError.RepositoryAccess("b"),
          DetectionError.RepositoryClone("c"),
          DetectionError.RepositoryInspection("d"),
          DetectionError.AnalysisFailed("e")
        )
        assertTrue(errors.size == 5, errors.forall(_.message.nonEmpty))
      }
    )
