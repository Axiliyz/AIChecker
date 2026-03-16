package com.blindjudge.application.service

import com.blindjudge.domain.error.DetectionError
import com.blindjudge.domain.model.AIDetectionResult
import com.blindjudge.domain.model.RepositorySource
import com.blindjudge.domain.ports.AIDetectionPort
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
      repositoryRoot <- repositoryMaterializer.materialize(source)
      snapshot <- snapshotLoader.load(repositoryRoot)
      context <- scalaMetaAnalyzer.buildContext(snapshot)
      evaluations <- ZIO.foreachPar(rules)(_.evaluate(context)).withParallelism(config.analysis.parallelism).map(_.flatten)
    yield ScoreAggregator.aggregate(rules, evaluations, config.thresholds)
