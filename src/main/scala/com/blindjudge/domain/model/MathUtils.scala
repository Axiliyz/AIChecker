package com.blindjudge.domain.model

import com.blindjudge.domain.syntax.Clampable
import com.blindjudge.domain.syntax.Clampable.given

object MathUtils:
  def clamp(value: Double, min: Double = 0.0, max: Double = 1.0): Double =
    value.clamp(min, max)
