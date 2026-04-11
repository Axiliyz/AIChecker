package com.blindjudge.infrastructure.config

import cats.data.Validated
import cats.data.ValidatedNec
import cats.syntax.apply.*
import cats.syntax.foldable.*
import com.blindjudge.domain.config.*
import com.typesafe.config.Config
import com.typesafe.config.ConfigFactory
import java.nio.file.Path
import scala.jdk.CollectionConverters.*
import zio.IO
import zio.ZIO

object AppConfigLoader:
  val load: IO[String, AppConfig] = ZIO
    .attempt {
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
        ),
        metrics = loadMetrics(config)
      )
    }
    .mapError(_.getMessage)
    .flatMap { appConfig =>
      validate(appConfig) match
        case Validated.Valid(cfg)      => ZIO.succeed(cfg)
        case Validated.Invalid(errors) => ZIO.fail(errors.toList.mkString("\n"))
    }

  /** Cats Validated: accumulates all validation errors (vs. fail-fast require) */
  private def validate(config: AppConfig): ValidatedNec[String, AppConfig] =
    val thresholdsV = Validated.condNec(
      config.thresholds.likelyAi > config.thresholds.ambiguous,
      (),
      s"likelyAi (${config.thresholds.likelyAi}) must be greater than ambiguous (${config.thresholds.ambiguous})"
    )
    val lw = config.metrics.levelWeights
    val allWeights = Vector(lw.lexical, lw.syntactic, lw.structural, lw.semantic, lw.statistical)
    val weightsV = Validated.condNec(
      allWeights.forall(w => w >= 0.0 && w <= 1.0),
      (),
      s"All level weights must be in [0, 1], got: $allWeights"
    )
    (thresholdsV, weightsV).mapN((_, _) => config)

  private def loadMetrics(config: Config): MetricsConfig =
    if !config.hasPath("metrics") then MetricsConfig.default
    else
      val mc = config.getConfig("metrics")
      val levelWeights =
        if !mc.hasPath("level-weights") then LevelWeightsConfig.default
        else
          val lw = mc.getConfig("level-weights")
          LevelWeightsConfig(
            lexical = if lw.hasPath("lexical") then lw.getDouble("lexical") else 0.10,
            syntactic = if lw.hasPath("syntactic") then lw.getDouble("syntactic") else 0.25,
            structural = if lw.hasPath("structural") then lw.getDouble("structural") else 0.35,
            semantic = if lw.hasPath("semantic") then lw.getDouble("semantic") else 0.20,
            statistical = if lw.hasPath("statistical") then lw.getDouble("statistical") else 0.10
          )
      val rules =
        if !mc.hasPath("rules") then Map.empty[String, RuleOverride]
        else
          val rc = mc.getConfig("rules")
          rc.root().keySet().asScala.map { ruleId =>
            val ruleConf = rc.getConfig(s""""$ruleId"""")
            val enabled = if ruleConf.hasPath("enabled") then ruleConf.getBoolean("enabled") else true
            val weight = if ruleConf.hasPath("weight") then Some(ruleConf.getDouble("weight")) else None
            ruleId -> RuleOverride(enabled, weight)
          }.toMap
      MetricsConfig(levelWeights, rules)
