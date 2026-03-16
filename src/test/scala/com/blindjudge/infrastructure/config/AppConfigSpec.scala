package com.blindjudge.infrastructure.config

import zio.test.ZIOSpecDefault
import zio.test.assertTrue
import zio.test.suite
import zio.test.test

object AppConfigSpec extends ZIOSpecDefault:
  override def spec =
    suite("AppConfig")(
      test("loads configuration from application.conf") {
        val config = AppConfig.load
        val maxFiles = config.analysis.maxFiles
        val maxFileSize = config.analysis.maxFileSizeBytes
        val parallelism = config.analysis.parallelism
        val likelyAi = config.thresholds.likelyAi
        val ambiguous = config.thresholds.ambiguous
        assertTrue(
          maxFiles > 0,
          maxFileSize > 0L,
          parallelism > 0,
          likelyAi > ambiguous,
          likelyAi > 0.0 && likelyAi <= 1.0,
          ambiguous > 0.0 && ambiguous <= 1.0
        )
      },
      test("repository-cache-dir is set") {
        val config = AppConfig.load
        assertTrue(config.repositoryCacheDir.toString.nonEmpty)
      }
    )
