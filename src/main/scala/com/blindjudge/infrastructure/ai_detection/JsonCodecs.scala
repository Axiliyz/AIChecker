package com.blindjudge.infrastructure.ai_detection

import com.blindjudge.domain.model.AIDetectionResult
import com.blindjudge.domain.model.DetectedMarker
import com.blindjudge.domain.model.FileAIScore
import zio.json.DeriveJsonEncoder
import zio.json.JsonEncoder

object JsonCodecs:
  given JsonEncoder[DetectedMarker] = DeriveJsonEncoder.gen[DetectedMarker]
  given JsonEncoder[FileAIScore]    = DeriveJsonEncoder.gen[FileAIScore]
  given JsonEncoder[AIDetectionResult] = DeriveJsonEncoder.gen[AIDetectionResult]
