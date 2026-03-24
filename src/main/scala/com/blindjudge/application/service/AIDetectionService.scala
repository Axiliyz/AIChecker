package com.blindjudge.application.service

import com.blindjudge.domain.error.DetectionError
import com.blindjudge.domain.model.AIDetectionResult
import com.blindjudge.domain.model.DetectedMarker
import com.blindjudge.domain.model.FileAIScore
import com.blindjudge.domain.model.RepositorySource
import com.blindjudge.domain.ports.AIDetectionPort
import com.blindjudge.infrastructure.ai_detection.analysis.AnalysisContext
import com.blindjudge.infrastructure.ai_detection.analysis.ScalaMetaAnalyzer
import com.blindjudge.infrastructure.ai_detection.git.RepositoryMaterializer
import com.blindjudge.infrastructure.ai_detection.git.RepositorySnapshotLoader
import com.blindjudge.infrastructure.ai_detection.rules.MarkerRule
import com.blindjudge.infrastructure.config.AppConfig
import zio.IO
import zio.ZIO

final class AIDetectionService(
  repositoryMaterializer: RepositoryMaterializer,
  snapshotLoader: RepositorySnapshotLoader,
  scalaMetaAnalyzer: ScalaMetaAnalyzer,
  rules: Vector[MarkerRule],
  config: AppConfig
) extends AIDetectionPort:
  override def analyze(source: RepositorySource): IO[DetectionError, AIDetectionResult] =
    for
      repositoryRoot   <- repositoryMaterializer.materialize(source)
      snapshot         <- snapshotLoader.load(repositoryRoot)
      context          <- scalaMetaAnalyzer.buildContext(snapshot)
      evaluations      <- ZIO.foreachPar(rules)(_.evaluate(context)).withParallelism(config.analysis.parallelism).map(_.flatten)
      perFileResults   <- ZIO.foreach(context.parsedFiles) { parsedFile =>
                            val fileSnapshot = snapshot.copy(scalaFiles = Vector(parsedFile.file))
                            val fileContext  = AnalysisContext(fileSnapshot, Vector(parsedFile))
                            ZIO.foreachPar(rules)(_.evaluate(fileContext))
                              .withParallelism(config.analysis.parallelism)
                              .map(_.flatten)
                              .map { evals =>
                                val score = ScoreAggregator.scoreForFile(rules, evals)
                                val markers = evals
                                  .sortBy(e => -(e.definition.weight * e.probability))
                                  .map(e => DetectedMarker(e.definition.id, e.definition.name, e.definition.level.index, e.evidence.mkString("; "), e.definition.weight, e.probability))
                                  .toList
                                FileAIScore(parsedFile.file.relativePath, score, markers)
                              }
                          }
    yield ScoreAggregator.aggregate(rules, evaluations, config.thresholds, perFileResults.toList)
