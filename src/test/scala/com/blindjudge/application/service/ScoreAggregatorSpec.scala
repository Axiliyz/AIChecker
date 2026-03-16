package com.blindjudge.application.service

import com.blindjudge.domain.model.AiModel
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
              RuleEvaluation(rules(0).definition, p1, Vector("a"), Map.empty),
              RuleEvaluation(rules(1).definition, p2, Vector("b"), Map.empty),
              RuleEvaluation(rules(2).definition, p3, Vector("c"), Map.empty)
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
            RuleEvaluation(rule.definition, 1.0, Vector("evidence"), Map.empty)
          }
          val result = ScoreAggregator.aggregate(rules, evaluations, defaultThresholds)
          assertTrue(result.overallScore >= 0.95)
        },
        test("level scores map contains all five levels") {
          val rules = Vector(dummyRule("A", DetectionLevel.Lexical, 1.0))
          val result = ScoreAggregator.aggregate(rules, Vector.empty, defaultThresholds)
          assertTrue(
            result.levelScores.size == 5,
            result.levelScores.contains(1),
            result.levelScores.contains(2),
            result.levelScores.contains(3),
            result.levelScores.contains(4),
            result.levelScores.contains(5)
          )
        }
      ),
      suite("confidence")(
        test("confidence is always in [0, 1]") {
          check(Gen.double(-2.0, 2.0)) { p =>
            val rules = Vector(dummyRule("A", DetectionLevel.Lexical, 1.0))
            val evaluations = Vector(
              RuleEvaluation(rules.head.definition, p, Vector("e"), Map.empty)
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
            RuleEvaluation(rules.head.definition, 0.8, Vector("e"), Map.empty)
          )
          val manyRules = (1 to 6).toVector.map(i => dummyRule(s"R$i", DetectionLevel.Lexical, 1.0))
          val manyEvals = manyRules.map(rule =>
            RuleEvaluation(rule.definition, 0.8, Vector("e"), Map.empty)
          )
          val resultFew = ScoreAggregator.aggregate(rules, fewEvals, defaultThresholds)
          val resultMany = ScoreAggregator.aggregate(manyRules, manyEvals, defaultThresholds)
          assertTrue(resultMany.confidence >= resultFew.confidence)
        }
      ),
      suite("model inference")(
        test("infers model when score >= 0.45") {
          val rules = Vector(dummyRuleWithModel("A", DetectionLevel.Lexical, 1.0, Map(AiModel.Claude -> 1.0)))
          val evaluations = Vector(
            RuleEvaluation(rules.head.definition, 0.8, Vector("e"), Map(AiModel.Claude -> 0.8))
          )
          val result = ScoreAggregator.aggregate(rules, evaluations, defaultThresholds)
          assertTrue(result.mostLikelyModel.contains("Claude"))
        },
        test("returns None when no model signals") {
          val rules = Vector(dummyRule("A", DetectionLevel.Lexical, 1.0))
          val evaluations = Vector(
            RuleEvaluation(rules.head.definition, 0.8, Vector("e"), Map.empty)
          )
          val result = ScoreAggregator.aggregate(rules, evaluations, defaultThresholds)
          assertTrue(result.mostLikelyModel.isEmpty)
        },
        test("returns None when model score < 0.45") {
          val rules = Vector(dummyRuleWithModel("A", DetectionLevel.Lexical, 1.0, Map(AiModel.GPT4 -> 0.3)))
          val evaluations = Vector(
            RuleEvaluation(rules.head.definition, 0.8, Vector("e"), Map(AiModel.GPT4 -> 0.3))
          )
          val result = ScoreAggregator.aggregate(rules, evaluations, defaultThresholds)
          assertTrue(result.mostLikelyModel.isEmpty)
        },
        test("picks model with highest total signal") {
          val rules = Vector(
            dummyRuleWithModel("A", DetectionLevel.Lexical, 1.0, Map(AiModel.Claude -> 1.0)),
            dummyRuleWithModel("B", DetectionLevel.Syntactic, 1.0, Map(AiModel.GPT4 -> 1.0))
          )
          val evaluations = Vector(
            RuleEvaluation(rules(0).definition, 0.9, Vector("e"), Map(AiModel.Claude -> 0.9)),
            RuleEvaluation(rules(1).definition, 0.3, Vector("e"), Map(AiModel.GPT4 -> 0.3))
          )
          val result = ScoreAggregator.aggregate(rules, evaluations, defaultThresholds)
          assertTrue(result.mostLikelyModel.contains("Claude"))
        }
      ),
      suite("explanation")(
        test("contains likely-AI verdict for high scores") {
          val rules = DetectionLevel.values.toVector.map(level => dummyRule(s"R-${level.index}", level, 1.0))
          val evaluations = rules.map(rule =>
            RuleEvaluation(rule.definition, 1.0, Vector("evidence"), Map.empty)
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
            RuleEvaluation(rules(0).definition, 0.5, Vector("lo"), Map.empty),
            RuleEvaluation(rules(1).definition, 0.8, Vector("hi"), Map.empty)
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
            RuleEvaluation(rules.head.definition, 0.8, Vector("ev1", "ev2"), Map.empty)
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

  private def dummyRuleWithModel(
    id: String,
    level: DetectionLevel,
    weight: Double,
    modelHints: Map[AiModel, Double]
  ): MarkerRule =
    new MarkerRule:
      override val definition: MarkerDefinition =
        MarkerDefinition(id, id, level, weight, modelHints)
      override def evaluate(context: AnalysisContext): UIO[Option[RuleEvaluation]] =
        ZIO.none
