package com.blindjudge.domain.config

import com.blindjudge.domain.model.DetectionLevel
import java.nio.file.Path

final case class AnalysisConfig(
  maxFiles: Int,
  maxFileSizeBytes: Long,
  parallelism: Int
)

final case class ThresholdConfig(
  likelyAi: Double,
  ambiguous: Double
)

final case class RuleOverride(
  enabled: Boolean,
  weight: Option[Double]
)

final case class LevelWeightsConfig(
  lexical: Double,
  syntactic: Double,
  structural: Double,
  semantic: Double,
  statistical: Double
):
  def weightFor(level: DetectionLevel): Double = level match
    case DetectionLevel.Lexical     => lexical
    case DetectionLevel.Syntactic   => syntactic
    case DetectionLevel.Structural  => structural
    case DetectionLevel.Semantic    => semantic
    case DetectionLevel.Statistical => statistical

object LevelWeightsConfig:
  val default: LevelWeightsConfig = LevelWeightsConfig(
    lexical     = 0.10,
    syntactic   = 0.25,
    structural  = 0.35,
    semantic    = 0.20,
    statistical = 0.10
  )

final case class MetricsConfig(
  levelWeights: LevelWeightsConfig,
  rules: Map[String, RuleOverride]
)

object MetricsConfig:
  val default: MetricsConfig = MetricsConfig(LevelWeightsConfig.default, Map.empty)

final case class AppConfig(
  repositoryCacheDir: Path,
  analysis: AnalysisConfig,
  thresholds: ThresholdConfig,
  metrics: MetricsConfig
)
