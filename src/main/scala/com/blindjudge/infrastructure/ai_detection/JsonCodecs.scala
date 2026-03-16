package com.blindjudge.infrastructure.ai_detection

import com.blindjudge.domain.model.AIDetectionResult
import com.blindjudge.domain.model.DetectedMarker
import zio.json.DeriveJsonEncoder
import zio.json.JsonEncoder

object JsonCodecs:
  given JsonEncoder[DetectedMarker] = DeriveJsonEncoder.gen[DetectedMarker]
  given JsonEncoder[AIDetectionResult] = DeriveJsonEncoder.gen[AIDetectionResult]
