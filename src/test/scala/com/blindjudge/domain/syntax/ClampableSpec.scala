package com.blindjudge.domain.syntax

import zio.test.Gen
import zio.test.ZIOSpecDefault
import zio.test.assertTrue
import zio.test.check
import zio.test.suite
import zio.test.test

object ClampableSpec extends ZIOSpecDefault:
  // Helpers to produce a valid [lo, hi] bracket from two arbitrary doubles.
  // Using a bounded range avoids NaN / ±Infinity from Double.MaxValue arithmetic.
  private val doubleGen = Gen.double(-1.0e6, 1.0e6)

  private inline def lo(a: Double, b: Double) = math.min(a, b)
  private inline def hi(a: Double, b: Double) = math.max(a, b)

  private val C = summon[Clampable[Double]]

  override def spec = suite("Clampable[Double] laws")(
    test("result >= lo for any x, lo <= hi") {
      check(doubleGen, doubleGen, doubleGen) { (a, b, x) =>
        assertTrue(C.clamp(x, lo(a, b), hi(a, b)) >= lo(a, b))
      }
    },
    test("result <= hi for any x, lo <= hi") {
      check(doubleGen, doubleGen, doubleGen) { (a, b, x) =>
        assertTrue(C.clamp(x, lo(a, b), hi(a, b)) <= hi(a, b))
      }
    },
    test("clamp(lo, lo, hi) == lo (lower boundary preserved)") {
      check(doubleGen, doubleGen) { (a, b) =>
        assertTrue(C.clamp(lo(a, b), lo(a, b), hi(a, b)) == lo(a, b))
      }
    },
    test("clamp(hi, lo, hi) == hi (upper boundary preserved)") {
      check(doubleGen, doubleGen) { (a, b) =>
        assertTrue(C.clamp(hi(a, b), lo(a, b), hi(a, b)) == hi(a, b))
      }
    },
    test("idempotence: clamp(clamp(x, lo, hi), lo, hi) == clamp(x, lo, hi)") {
      check(doubleGen, doubleGen, doubleGen) { (a, b, x) =>
        val once  = C.clamp(x, lo(a, b), hi(a, b))
        val twice = C.clamp(once, lo(a, b), hi(a, b))
        assertTrue(once == twice)
      }
    }
  )
