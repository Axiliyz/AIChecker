package com.blindjudge.domain.syntax

trait Clampable[A]:
  def clamp(value: A, min: A, max: A): A

object Clampable:
  given Clampable[Double] with
    def clamp(value: Double, min: Double, max: Double): Double =
      math.max(min, math.min(max, value))

  extension [A](value: A)(using C: Clampable[A])
    def clamp(min: A, max: A): A = C.clamp(value, min, max)
