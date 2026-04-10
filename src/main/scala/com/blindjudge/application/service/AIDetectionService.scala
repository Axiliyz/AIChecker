package com.blindjudge.application.service

import com.blindjudge.domain.error.DetectionError
import com.blindjudge.domain.model.AIDetectionResult
import com.blindjudge.domain.model.FileAIScore
import com.blindjudge.domain.model.RepositorySource
import com.blindjudge.domain.ports.AIDetectionPort
import com.blindjudge.domain.ports.RepositoryMaterializerPort
import com.blindjudge.domain.ports.RuleEnginePort
import com.blindjudge.domain.ports.SnapshotLoaderPort
import com.blindjudge.infrastructure.config.AppConfig
import com.blindjudge.infrastructure.syntax.zioIsBifunctorMonad
import zio.IO
import zio.ZIO
import zio.ZLayer

// Production TF binding: F = [E, A] =>> IO[E, A]
final class AIDetectionService(
  repositoryMaterializer: RepositoryMaterializerPort[[E, A] =>> IO[E, A]],
  snapshotLoader: SnapshotLoaderPort[[E, A] =>> IO[E, A]],
  ruleEngine: RuleEnginePort[[E, A] =>> IO[E, A]],
  config: AppConfig
) extends AIDetectionPort[[E, A] =>> IO[E, A]]:

  private val levelWeightsLayer = ZLayer.succeed(config.metrics.levelWeights)

  override def analyze(source: RepositorySource): IO[DetectionError, AIDetectionResult] =
    for
      repositoryRoot <- repositoryMaterializer.materialize(source)
      snapshot       <- snapshotLoader.load(repositoryRoot)
      ruleOutput     <- ruleEngine.evaluate(snapshot)
      perFileResults <- ZIO.foreachPar(ruleOutput.perFileEvaluations) { perFileEvals =>
                          ScoreAggregator.scoreForFile(ruleOutput.ruleDefinitions, perFileEvals.evaluations)
                            .provide(levelWeightsLayer)
                            .map { score =>
                              val markers = perFileEvals.evaluations
                                .sortBy(e => -(e.definition.weight * e.probability))
                                .map(_.toMarker)
                                .toList
                              FileAIScore(perFileEvals.relativePath, score, markers)
                            }
                        }.withParallelism(config.analysis.parallelism)
      result         <- ScoreAggregator.aggregate(
                          ruleOutput.ruleDefinitions,
                          ruleOutput.globalEvaluations,
                          config.thresholds,
                          perFileResults.toList
                        ).provide(levelWeightsLayer)
    yield result
