package com.blindjudge.infrastructure.report

import com.blindjudge.domain.error.DetectionError
import com.blindjudge.domain.model.AIDetectionResult
import zio.json.*

object TextReportRenderer:

  def renderSingle(result: AIDetectionResult, asJson: Boolean)(using JsonEncoder[AIDetectionResult]): String =
    if asJson then result.toJsonPretty
    else
      val markers =
        if result.markers.isEmpty then "  - none"
        else
          result.markers
            .take(10)
            .map(marker => s"  - ${marker.id}: ${marker.evidence}")
            .mkString(System.lineSeparator())
      val perFile =
        if result.perFileResults.isEmpty then ""
        else
          val fileLines = result.perFileResults
            .map { fr =>
              val fm =
                if fr.markers.isEmpty then "    none"
                else
                  fr.markers
                    .take(5)
                    .map(m => s"    ${m.id} (${(m.aiProbability * 100).round}%): ${m.evidence}")
                    .mkString(System.lineSeparator())
              s"  ${fr.fileName}: ${(fr.score * 100).round}%${System.lineSeparator()}$fm"
            }
            .mkString(System.lineSeparator())
          s"${System.lineSeparator()}Per file:${System.lineSeparator()}$fileLines"
      s"""AI score: ${(result.overallScore * 100).round}%
         |Confidence: ${(result.confidence * 100).round}%
         |Explanation: ${result.explanation}
         |Level scores: ${result.levelScores.toSeq
          .sortBy(_._1.index)
          .map { case (level, score) => s"$level=${"%.2f".format(score)}" }
          .mkString(", ")}
         |Markers:
         |$markers$perFile""".stripMargin

  def renderBatchText(results: Vector[(String, AIDetectionResult)]): String =
    val sorted = results.sortBy(-_._2.overallScore)
    val lines = sorted.map { (name, result) =>
      val pct = (result.overallScore * 100).round
      val label = if result.overallScore >= 0.70 then "HIGH" else if result.overallScore >= 0.40 then "MED" else "LOW"
      val top = result.markers.take(4).map(_.id).mkString(" ")
      f"$pct%3d%%  [$label%-4s]  $name%-40s  $top"
    }
    lines.mkString(System.lineSeparator())

  def renderBatchJson(results: Vector[(String, AIDetectionResult)]): String =
    results
      .map { (name, r) =>
        s"""{"name":${name.toJson},"score":${r.overallScore},"confidence":${r.confidence},"explanation":${r.explanation.toJson}}"""
      }
      .mkString("[", ",", "]")

  def renderError(error: DetectionError): String =
    s"Analysis failed: ${error.message}"
