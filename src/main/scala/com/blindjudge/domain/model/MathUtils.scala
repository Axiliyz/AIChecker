package com.blindjudge.domain.model

object MathUtils:
  def clamp(value: Double, min: Double = 0.0, max: Double = 1.0): Double =
    math.max(min, math.min(max, value))
