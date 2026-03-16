package com.blindjudge.domain.model

import zio.test.ZIOSpecDefault
import zio.test.assertTrue
import zio.test.suite
import zio.test.test

object DetectionLevelSpec extends ZIOSpecDefault:
  override def spec =
    suite("DetectionLevel")(
      test("level weights sum to 1.0") {
        val totalWeight = DetectionLevel.values.map(_.weight).sum
        assertTrue(math.abs(totalWeight - 1.0) < 1e-9)
      },
      test("indices are sequential from 1 to 5") {
        val indices = DetectionLevel.values.map(_.index).sorted.toVector
        assertTrue(indices == Vector(1, 2, 3, 4, 5))
      },
      test("all weights are positive") {
        assertTrue(DetectionLevel.values.forall(_.weight > 0.0))
      },
      test("contains expected levels") {
        val names = DetectionLevel.values.map(_.toString).toSet
        assertTrue(
          names.contains("Lexical"),
          names.contains("Syntactic"),
          names.contains("Structural"),
          names.contains("Semantic"),
          names.contains("Statistical")
        )
      }
    )
