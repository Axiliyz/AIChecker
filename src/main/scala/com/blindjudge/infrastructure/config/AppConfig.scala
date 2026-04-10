package com.blindjudge.infrastructure.config

import com.blindjudge.domain.model.DetectionLevel
import com.typesafe.config.Config
import com.typesafe.config.ConfigFactory
import java.nio.file.Path
import scala.jdk.CollectionConverters.*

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
    lexical = DetectionLevel.Lexical.weight,
    syntactic = DetectionLevel.Syntactic.weight,
    structural = DetectionLevel.Structural.weight,
    semantic = DetectionLevel.Semantic.weight,
    statistical = DetectionLevel.Statistical.weight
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

object AppConfig:
  import cats.data.Validated
  import cats.data.ValidatedNec
  import cats.syntax.apply.*
  import zio.{IO, ZIO}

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
      // Cats Validated: accumulates ALL config errors before failing, instead of short-circuiting at the first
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
            lexical = if lw.hasPath("lexical") then lw.getDouble("lexical") else DetectionLevel.Lexical.weight,
            syntactic = if lw.hasPath("syntactic") then lw.getDouble("syntactic") else DetectionLevel.Syntactic.weight,
            structural = if lw.hasPath("structural") then lw.getDouble("structural") else DetectionLevel.Structural.weight,
            semantic = if lw.hasPath("semantic") then lw.getDouble("semantic") else DetectionLevel.Semantic.weight,
            statistical = if lw.hasPath("statistical") then lw.getDouble("statistical") else DetectionLevel.Statistical.weight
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
