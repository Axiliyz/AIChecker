package com.blindjudge.infrastructure.ai_detection

import com.blindjudge.domain.model.AIDetectionResult
import com.blindjudge.domain.model.DetectedMarker
import com.blindjudge.domain.model.DetectionLevel
import com.blindjudge.infrastructure.ai_detection.JsonCodecs.given
import zio.json.*
import zio.test.ZIOSpecDefault
import zio.test.assertTrue
import zio.test.suite
import zio.test.test

object JsonCodecsSpec extends ZIOSpecDefault:
  override def spec =
    suite("JsonCodecs")(
      test("encodes DetectedMarker to valid JSON") {
        val marker = DetectedMarker("M-0.1", "Test marker", DetectionLevel.Lexical, "some evidence", 0.8, 0.75)
        val json = marker.toJson
        assertTrue(
          json.contains("\"id\":\"M-0.1\""),
          json.contains("\"aiProbability\":0.75")
        )
      },
      test("encodes AIDetectionResult to valid JSON") {
        val result = AIDetectionResult(
          overallScore = 0.85,
          levelScores = Map(
            DetectionLevel.Lexical -> 0.9,
            DetectionLevel.Syntactic -> 0.8,
            DetectionLevel.Structural -> 0.7,
            DetectionLevel.Semantic -> 0.6,
            DetectionLevel.Statistical -> 0.5
          ),
          markers = List(
            DetectedMarker("M-0.1", "Test", DetectionLevel.Lexical, "ev", 0.8, 0.9)
          ),
          confidence = 0.75,
          explanation = "High AI probability",
          perFileResults = List.empty
        )
        val json = result.toJson
        assertTrue(
          json.contains("\"overallScore\":0.85"),
          json.contains("\"confidence\":0.75")
        )
      },
      test("encodes to pretty JSON") {
        val result = AIDetectionResult(
          overallScore = 0.5,
          levelScores = Map.empty,
          markers = List.empty,
          confidence = 0.55,
          explanation = "No markers",
          perFileResults = List.empty
        )
        val prettyJson = result.toJsonPretty
        assertTrue(prettyJson.contains("\n"))
      }
    )
