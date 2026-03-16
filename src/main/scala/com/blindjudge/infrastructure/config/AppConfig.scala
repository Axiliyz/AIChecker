package com.blindjudge.infrastructure.config

import com.typesafe.config.ConfigFactory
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

final case class AppConfig(
  repositoryCacheDir: Path,
  analysis: AnalysisConfig,
  thresholds: ThresholdConfig
)

object AppConfig:
  lazy val load: AppConfig =
    val config = ConfigFactory.load().getConfig("ai-detector")
    AppConfig(
      repositoryCacheDir = Path.of(config.getString("repository-cache-dir")),
      analysis = AnalysisConfig(
        maxFiles = config.getConfig("analysis").getInt("max-files"),
        maxFileSizeBytes = config.getConfig("analysis").getLong("max-file-size-bytes"),
        parallelism = config.getConfig("analysis").getInt("parallelism")
      ),
      thresholds = ThresholdConfig(
        likelyAi = config.getConfig("thresholds").getDouble("likely-ai"),
        ambiguous = config.getConfig("thresholds").getDouble("ambiguous")
      )
    )
