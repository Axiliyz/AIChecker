package com.blindjudge.infrastructure.config

import com.blindjudge.domain.model.DetectionLevel
import zio.test.ZIOSpecDefault
import zio.test.assertTrue
import zio.test.suite
import zio.test.test

object AppConfigSpec extends ZIOSpecDefault:
  override def spec =
    suite("AppConfig")(
      test("loads configuration from application.conf") {
        for config <- AppConfig.load yield
          assertTrue(
            config.analysis.maxFiles > 0,
            config.analysis.maxFileSizeBytes > 0L,
            config.analysis.parallelism > 0,
            config.thresholds.likelyAi > config.thresholds.ambiguous,
            config.thresholds.likelyAi > 0.0 && config.thresholds.likelyAi <= 1.0,
            config.thresholds.ambiguous > 0.0 && config.thresholds.ambiguous <= 1.0
          )
      },
      test("repository-cache-dir is set") {
        for config <- AppConfig.load yield
          assertTrue(config.repositoryCacheDir.toString.nonEmpty)
      },
      test("metrics level-weights are loaded") {
        for config <- AppConfig.load yield
          val lw = config.metrics.levelWeights
          assertTrue(
            lw.lexical > 0.0,
            lw.syntactic > 0.0,
            lw.structural > 0.0,
            lw.semantic > 0.0,
            lw.statistical > 0.0
          )
      },
      test("metrics rules overrides are loaded") {
        for config <- AppConfig.load yield
          assertTrue(config.metrics.rules.nonEmpty)
      },
      test("LevelWeightsConfig.default matches DetectionLevel enum weights") {
        val lw = LevelWeightsConfig.default
        assertTrue(
          lw.lexical == DetectionLevel.Lexical.weight,
          lw.syntactic == DetectionLevel.Syntactic.weight,
          lw.structural == DetectionLevel.Structural.weight,
          lw.semantic == DetectionLevel.Semantic.weight,
          lw.statistical == DetectionLevel.Statistical.weight
        )
      },
      test("weightFor returns correct values") {
        val lw = LevelWeightsConfig(0.1, 0.2, 0.3, 0.4, 0.5)
        assertTrue(
          lw.weightFor(DetectionLevel.Lexical) == 0.1,
          lw.weightFor(DetectionLevel.Syntactic) == 0.2,
          lw.weightFor(DetectionLevel.Structural) == 0.3,
          lw.weightFor(DetectionLevel.Semantic) == 0.4,
          lw.weightFor(DetectionLevel.Statistical) == 0.5
        )
      }
    )
