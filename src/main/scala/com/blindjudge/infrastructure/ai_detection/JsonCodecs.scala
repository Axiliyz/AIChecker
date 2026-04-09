package com.blindjudge.infrastructure.ai_detection

import com.blindjudge.domain.model.AIDetectionResult
import com.blindjudge.domain.model.DetectedMarker
import com.blindjudge.domain.model.DetectionLevel
import com.blindjudge.domain.model.FileAIScore
import zio.json.DeriveJsonEncoder
import zio.json.JsonEncoder
import zio.json.internal.Write

object JsonCodecs:
  given JsonEncoder[DetectionLevel] = JsonEncoder.int.contramap(_.index)

  given JsonEncoder[DetectedMarker] = DeriveJsonEncoder.gen[DetectedMarker]
  given JsonEncoder[FileAIScore]    = DeriveJsonEncoder.gen[FileAIScore]

  given mapDetectionLevelEncoder[V: JsonEncoder]: JsonEncoder[Map[DetectionLevel, V]] =
    JsonEncoder[Map[String, V]].contramap(_.map((k, v) => k.index.toString -> v))

  given JsonEncoder[AIDetectionResult] = DeriveJsonEncoder.gen[AIDetectionResult]
