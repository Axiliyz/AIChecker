package com.blindjudge.application.service

import com.blindjudge.domain.model.DetectionLevel
import com.blindjudge.domain.model.MarkerDefinition
import com.blindjudge.domain.model.RuleEvaluation
import com.blindjudge.infrastructure.config.LevelWeightsConfig
import com.blindjudge.infrastructure.config.ThresholdConfig
import zio.ZLayer
import zio.test.Assertion.*
import zio.test.Gen
import zio.test.ZIOSpecDefault
import zio.test.assertTrue
import zio.test.check
import zio.test.suite
import zio.test.test

object ScoreAggregatorSpec extends ZIOSpecDefault:
  private val defaultThresholds = ThresholdConfig(0.7, 0.4)
  private val defaultLayer      = ZLayer.succeed(LevelWeightsConfig.default)

  override def spec =
    suite("ScoreAggregator")(
      suite("overall and level scores")(
        test("keeps overall and level scores in [0, 1]") {
          val rules = Vector(
            dummyDef("A", DetectionLevel.Lexical, 0.5),
            dummyDef("B", DetectionLevel.Syntactic, 0.8),
            dummyDef("C", DetectionLevel.Structural, 0.9)
          )

          check(Gen.double(-2.0, 2.0), Gen.double(-2.0, 2.0), Gen.double(-2.0, 2.0)) { (p1, p2, p3) =>
            val evaluations = Vector(
              RuleEvaluation(rules(0), p1, Vector("a")),
              RuleEvaluation(rules(1), p2, Vector("b")),
              RuleEvaluation(rules(2), p3, Vector("c"))
            )
            for result <- ScoreAggregator.aggregate(rules, evaluations, defaultThresholds).provide(defaultLayer)
            yield assertTrue(
              result.overallScore >= 0.0 && result.overallScore <= 1.0,
              result.levelScores.values.forall(score => score >= 0.0 && score <= 1.0)
            )
          }
        },
        test("returns zero scores when no evaluations fired") {
          val rules = Vector(dummyDef("A", DetectionLevel.Lexical, 1.0))
          for result <- ScoreAggregator.aggregate(rules, Vector.empty, defaultThresholds).provide(defaultLayer)
          yield assertTrue(
            result.overallScore == 0.0,
            result.levelScores.values.forall(_ == 0.0)
          )
        },
        test("returns high score when all rules fire with probability 1.0") {
          val rules = DetectionLevel.values.toVector.map { level =>
            dummyDef(s"R-${level.index}", level, 1.0)
          }
          val evaluations = rules.map { rule =>
            RuleEvaluation(rule, 1.0, Vector("evidence"))
          }
          for result <- ScoreAggregator.aggregate(rules, evaluations, defaultThresholds).provide(defaultLayer)
          yield assertTrue(result.overallScore >= 0.95)
        },
        test("level scores map contains all five levels") {
          val rules = Vector(dummyDef("A", DetectionLevel.Lexical, 1.0))
          for result <- ScoreAggregator.aggregate(rules, Vector.empty, defaultThresholds).provide(defaultLayer)
          yield assertTrue(
            result.levelScores.size == 5,
            result.levelScores.contains(DetectionLevel.Lexical),
            result.levelScores.contains(DetectionLevel.Syntactic),
            result.levelScores.contains(DetectionLevel.Structural),
            result.levelScores.contains(DetectionLevel.Semantic),
            result.levelScores.contains(DetectionLevel.Statistical)
          )
        }
      ),
      suite("confidence")(
        test("confidence is always in [0, 1]") {
          check(Gen.double(-2.0, 2.0)) { p =>
            val rules = Vector(dummyDef("A", DetectionLevel.Lexical, 1.0))
            val evaluations = Vector(RuleEvaluation(rules.head, p, Vector("e")))
            for result <- ScoreAggregator.aggregate(rules, evaluations, defaultThresholds).provide(defaultLayer)
            yield assertTrue(result.confidence >= 0.0 && result.confidence <= 1.0)
          }
        },
        test("confidence is at least 0.55 even with no evaluations") {
          val rules = Vector(dummyDef("A", DetectionLevel.Lexical, 1.0))
          for result <- ScoreAggregator.aggregate(rules, Vector.empty, defaultThresholds).provide(defaultLayer)
          yield assertTrue(result.confidence >= 0.55)
        },
        test("confidence grows with more evaluations") {
          val rules = Vector(dummyDef("A", DetectionLevel.Lexical, 1.0))
          val fewEvals = Vector(RuleEvaluation(rules.head, 0.8, Vector("e")))
          val manyRules = (1 to 6).toVector.map(i => dummyDef(s"R$i", DetectionLevel.Lexical, 1.0))
          val manyEvals = manyRules.map(rule => RuleEvaluation(rule, 0.8, Vector("e")))
          for
            resultFew  <- ScoreAggregator.aggregate(rules, fewEvals, defaultThresholds).provide(defaultLayer)
            resultMany <- ScoreAggregator.aggregate(manyRules, manyEvals, defaultThresholds).provide(defaultLayer)
          yield assertTrue(resultMany.confidence >= resultFew.confidence)
        }
      ),
      suite("explanation")(
        test("contains likely-AI verdict for high scores") {
          val rules = DetectionLevel.values.toVector.map(level => dummyDef(s"R-${level.index}", level, 1.0))
          val evaluations = rules.map(rule => RuleEvaluation(rule, 1.0, Vector("evidence")))
          for result <- ScoreAggregator.aggregate(rules, evaluations, defaultThresholds).provide(defaultLayer)
          yield assertTrue(result.explanation.contains("Высокая вероятность AI-генерации"))
        },
        test("contains no-AI verdict for low scores") {
          val rules = Vector(dummyDef("A", DetectionLevel.Lexical, 1.0))
          for result <- ScoreAggregator.aggregate(rules, Vector.empty, defaultThresholds).provide(defaultLayer)
          yield assertTrue(result.explanation.contains("Сильных признаков AI-генерации не обнаружено"))
        }
      ),
      suite("markers")(
        test("markers are sorted by weight * probability descending") {
          val rules = Vector(
            dummyDef("low", DetectionLevel.Lexical, 0.3),
            dummyDef("high", DetectionLevel.Syntactic, 0.9)
          )
          val evaluations = Vector(
            RuleEvaluation(rules(0), 0.5, Vector("lo")),
            RuleEvaluation(rules(1), 0.8, Vector("hi"))
          )
          for result <- ScoreAggregator.aggregate(rules, evaluations, defaultThresholds).provide(defaultLayer)
          yield assertTrue(result.markers.head.id == "high")
        },
        test("markers list is empty when no evaluations") {
          val rules = Vector(dummyDef("A", DetectionLevel.Lexical, 1.0))
          for result <- ScoreAggregator.aggregate(rules, Vector.empty, defaultThresholds).provide(defaultLayer)
          yield assertTrue(result.markers.isEmpty)
        },
        test("marker evidence is joined by semicolons") {
          val rules = Vector(dummyDef("A", DetectionLevel.Lexical, 1.0))
          val evaluations = Vector(RuleEvaluation(rules.head, 0.8, Vector("ev1", "ev2")))
          for result <- ScoreAggregator.aggregate(rules, evaluations, defaultThresholds).provide(defaultLayer)
          yield assertTrue(result.markers.head.evidence == "ev1; ev2")
        }
      ),
      suite("edge cases")(
        // Lexical level weight = 0.10; only Lexical fires → firedDenom = 0.10 < minFiredDenominator (0.35)
        // The denominator is floored to 0.35, so the score is dampened:
        //   overallNumer = levelScore(Lexical) * 0.10 = 1.0 * 0.10 = 0.10
        //   overallScore = 0.10 / 0.35 ≈ 0.286  (vs 1.0 without the floor)
        test("score is dampened when firedDenom < minFiredDenominator") {
          val rules = Vector(dummyDef("A", DetectionLevel.Lexical, 1.0))
          val evaluations = Vector(RuleEvaluation(rules.head, 1.0, Vector("e")))
          for result <- ScoreAggregator.aggregate(rules, evaluations, defaultThresholds).provide(defaultLayer)
          yield assertTrue(
            result.overallScore > 0.0,
            // Without the minFiredDenominator floor the score would be 1.0;
            // with the floor it is ~0.286 — well below the likelyAi threshold.
            result.overallScore < defaultThresholds.likelyAi,
            result.overallScore >= 0.0 && result.overallScore <= 1.0
          )
        },
        // Weight-0.0 rules can still produce evaluations, but contribute nothing to any level score.
        // overallScore must stay 0.0, yet markers ARE present and confidence exceeds the base value.
        test("weight-0.0 rules: overallScore is 0 but markers are non-empty") {
          val rules = Vector(dummyDef("zero", DetectionLevel.Lexical, 0.0))
          val evaluations = Vector(RuleEvaluation(rules.head, 1.0, Vector("ev")))
          for result <- ScoreAggregator.aggregate(rules, evaluations, defaultThresholds).provide(defaultLayer)
          yield assertTrue(
            result.overallScore == 0.0,
            result.levelScores.values.forall(_ == 0.0),
            result.markers.nonEmpty,
            result.markers.head.id == "zero",
            // evaluations exist → evidence count contributes → confidence > base 0.55
            result.confidence > 0.55
          )
        },
        test("weight-0.0 rules: confidence still in [0, 1]") {
          val rules = (1 to 10).toVector.map(i => dummyDef(s"z$i", DetectionLevel.Lexical, 0.0))
          val evaluations = rules.map(r => RuleEvaluation(r, 1.0, Vector("ev")))
          for result <- ScoreAggregator.aggregate(rules, evaluations, defaultThresholds).provide(defaultLayer)
          yield assertTrue(result.confidence >= 0.0 && result.confidence <= 1.0)
        }
      )
    )

  private def dummyDef(id: String, level: DetectionLevel, weight: Double): MarkerDefinition =
    MarkerDefinition(id, id, level, weight)
