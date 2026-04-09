package com.blindjudge.application.service

import com.blindjudge.domain.model.DetectionLevel
import com.blindjudge.infrastructure.ai_detection.analysis.AnalysisContext
import com.blindjudge.infrastructure.ai_detection.rules.MarkerDefinition
import com.blindjudge.infrastructure.ai_detection.rules.MarkerRule
import com.blindjudge.infrastructure.ai_detection.rules.RuleEvaluation
import com.blindjudge.infrastructure.config.ThresholdConfig
import zio.UIO
import zio.ZIO
import zio.test.Assertion.*
import zio.test.Gen
import zio.test.ZIOSpecDefault
import zio.test.assertTrue
import zio.test.check
import zio.test.suite
import zio.test.test

object ScoreAggregatorSpec extends ZIOSpecDefault:
  private val defaultThresholds = ThresholdConfig(0.7, 0.4)

  override def spec =
    suite("ScoreAggregator")(
      suite("overall and level scores")(
        test("keeps overall and level scores in [0, 1]") {
          val rules = Vector(
            dummyRule("A", DetectionLevel.Lexical, 0.5),
            dummyRule("B", DetectionLevel.Syntactic, 0.8),
            dummyRule("C", DetectionLevel.Structural, 0.9)
          )

          check(Gen.double(-2.0, 2.0), Gen.double(-2.0, 2.0), Gen.double(-2.0, 2.0)) { (p1, p2, p3) =>
            val evaluations = Vector(
              RuleEvaluation(rules(0).definition, p1, Vector("a")),
              RuleEvaluation(rules(1).definition, p2, Vector("b")),
              RuleEvaluation(rules(2).definition, p3, Vector("c"))
            )
            val result = ScoreAggregator.aggregate(rules, evaluations, defaultThresholds)
            assertTrue(
              result.overallScore >= 0.0 && result.overallScore <= 1.0,
              result.levelScores.values.forall(score => score >= 0.0 && score <= 1.0)
            )
          }
        },
        test("returns zero scores when no evaluations fired") {
          val rules = Vector(dummyRule("A", DetectionLevel.Lexical, 1.0))
          val result = ScoreAggregator.aggregate(rules, Vector.empty, defaultThresholds)
          assertTrue(
            result.overallScore == 0.0,
            result.levelScores.values.forall(_ == 0.0)
          )
        },
        test("returns high score when all rules fire with probability 1.0") {
          val rules = DetectionLevel.values.toVector.map { level =>
            dummyRule(s"R-${level.index}", level, 1.0)
          }
          val evaluations = rules.map { rule =>
            RuleEvaluation(rule.definition, 1.0, Vector("evidence"))
          }
          val result = ScoreAggregator.aggregate(rules, evaluations, defaultThresholds)
          assertTrue(result.overallScore >= 0.95)
        },
        test("level scores map contains all five levels") {
          val rules = Vector(dummyRule("A", DetectionLevel.Lexical, 1.0))
          val result = ScoreAggregator.aggregate(rules, Vector.empty, defaultThresholds)
          assertTrue(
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
            val rules = Vector(dummyRule("A", DetectionLevel.Lexical, 1.0))
            val evaluations = Vector(
              RuleEvaluation(rules.head.definition, p, Vector("e"))
            )
            val result = ScoreAggregator.aggregate(rules, evaluations, defaultThresholds)
            assertTrue(result.confidence >= 0.0 && result.confidence <= 1.0)
          }
        },
        test("confidence is at least 0.55 even with no evaluations") {
          val rules = Vector(dummyRule("A", DetectionLevel.Lexical, 1.0))
          val result = ScoreAggregator.aggregate(rules, Vector.empty, defaultThresholds)
          assertTrue(result.confidence >= 0.55)
        },
        test("confidence grows with more evaluations") {
          val rules = Vector(dummyRule("A", DetectionLevel.Lexical, 1.0))
          val fewEvals = Vector(
            RuleEvaluation(rules.head.definition, 0.8, Vector("e"))
          )
          val manyRules = (1 to 6).toVector.map(i => dummyRule(s"R$i", DetectionLevel.Lexical, 1.0))
          val manyEvals = manyRules.map(rule =>
            RuleEvaluation(rule.definition, 0.8, Vector("e"))
          )
          val resultFew = ScoreAggregator.aggregate(rules, fewEvals, defaultThresholds)
          val resultMany = ScoreAggregator.aggregate(manyRules, manyEvals, defaultThresholds)
          assertTrue(resultMany.confidence >= resultFew.confidence)
        }
      ),
      suite("explanation")(
        test("contains likely-AI verdict for high scores") {
          val rules = DetectionLevel.values.toVector.map(level => dummyRule(s"R-${level.index}", level, 1.0))
          val evaluations = rules.map(rule =>
            RuleEvaluation(rule.definition, 1.0, Vector("evidence"))
          )
          val result = ScoreAggregator.aggregate(rules, evaluations, defaultThresholds)
          assertTrue(result.explanation.contains("Высокая вероятность AI-генерации"))
        },
        test("contains no-AI verdict for low scores") {
          val rules = Vector(dummyRule("A", DetectionLevel.Lexical, 1.0))
          val result = ScoreAggregator.aggregate(rules, Vector.empty, defaultThresholds)
          assertTrue(result.explanation.contains("Сильных признаков AI-генерации не обнаружено"))
        }
      ),
      suite("markers")(
        test("markers are sorted by weight * probability descending") {
          val rules = Vector(
            dummyRule("low", DetectionLevel.Lexical, 0.3),
            dummyRule("high", DetectionLevel.Syntactic, 0.9)
          )
          val evaluations = Vector(
            RuleEvaluation(rules(0).definition, 0.5, Vector("lo")),
            RuleEvaluation(rules(1).definition, 0.8, Vector("hi"))
          )
          val result = ScoreAggregator.aggregate(rules, evaluations, defaultThresholds)
          assertTrue(result.markers.head.id == "high")
        },
        test("markers list is empty when no evaluations") {
          val rules = Vector(dummyRule("A", DetectionLevel.Lexical, 1.0))
          val result = ScoreAggregator.aggregate(rules, Vector.empty, defaultThresholds)
          assertTrue(result.markers.isEmpty)
        },
        test("marker evidence is joined by semicolons") {
          val rules = Vector(dummyRule("A", DetectionLevel.Lexical, 1.0))
          val evaluations = Vector(
            RuleEvaluation(rules.head.definition, 0.8, Vector("ev1", "ev2"))
          )
          val result = ScoreAggregator.aggregate(rules, evaluations, defaultThresholds)
          assertTrue(result.markers.head.evidence == "ev1; ev2")
        }
      )
    )

  private def dummyRule(id: String, level: DetectionLevel, weight: Double): MarkerRule =
    new MarkerRule:
      override val definition: MarkerDefinition =
        MarkerDefinition(id, id, level, weight)
      override def evaluate(context: AnalysisContext): UIO[Option[RuleEvaluation]] =
        ZIO.none
