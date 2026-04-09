package com.blindjudge.application.service

import com.blindjudge.domain.error.DetectionError
import com.blindjudge.domain.model.AIDetectionResult
import com.blindjudge.domain.model.DetectedMarker
import com.blindjudge.domain.model.FileAIScore
import com.blindjudge.domain.model.RepositorySource
import com.blindjudge.domain.ports.AIDetectionPort
import com.blindjudge.domain.ports.RepositoryMaterializerPort
import com.blindjudge.domain.ports.SnapshotLoaderPort
import com.blindjudge.infrastructure.ai_detection.analysis.AnalysisContext
import com.blindjudge.infrastructure.ai_detection.analysis.ScalaMetaAnalyzer
import com.blindjudge.infrastructure.ai_detection.rules.MarkerRule
import com.blindjudge.infrastructure.config.AppConfig
import zio.IO
import zio.ZIO

final class AIDetectionService(
  repositoryMaterializer: RepositoryMaterializerPort,
  snapshotLoader: SnapshotLoaderPort,
  scalaMetaAnalyzer: ScalaMetaAnalyzer,
  rules: Vector[MarkerRule],
  config: AppConfig
) extends AIDetectionPort:
  private val levelWeights = config.metrics.levelWeights

  override def analyze(source: RepositorySource): IO[DetectionError, AIDetectionResult] =
    for
      repositoryRoot <- repositoryMaterializer.materialize(source)
      snapshot       <- snapshotLoader.load(repositoryRoot)
      context        <- scalaMetaAnalyzer.buildContext(snapshot)
      evaluations    <- ZIO.foreachPar(rules)(_.evaluate(context)).withParallelism(config.analysis.parallelism).map(_.flatten)
      perFileRules    = rules.filter(_.perFileApplicable)
      perFileResults <- ZIO.foreachPar(context.parsedFiles) { parsedFile =>
                          val fileSnapshot = snapshot.copy(scalaFiles = Vector(parsedFile.file))
                          val fileContext  = AnalysisContext(fileSnapshot, Vector(parsedFile))
                          ZIO.foreachPar(perFileRules)(_.evaluate(fileContext))
                            .withParallelism(config.analysis.parallelism)
                            .map(_.flatten)
                            .map { evals =>
                              val score = ScoreAggregator.scoreForFile(perFileRules, evals, levelWeights)
                              val markers = evals
                                .sortBy(e => -(e.definition.weight * e.probability))
                                .map(e => DetectedMarker(e.definition.id, e.definition.name, e.definition.level, e.evidence.mkString("; "), e.definition.weight, e.probability))
                                .toList
                              FileAIScore(parsedFile.file.relativePath, score, markers)
                            }
                        }.withParallelism(config.analysis.parallelism)
    yield ScoreAggregator.aggregate(rules, evaluations, config.thresholds, levelWeights, perFileResults.toList)
