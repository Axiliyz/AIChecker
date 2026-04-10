package com.blindjudge.infrastructure.ai_detection

import com.blindjudge.domain.error.DetectionError
import com.blindjudge.domain.model.PerFileEvaluations
import com.blindjudge.domain.model.RepositorySnapshot
import com.blindjudge.domain.model.RuleEngineOutput
import com.blindjudge.domain.ports.RuleEnginePort
import com.blindjudge.infrastructure.ai_detection.analysis.AnalysisContext
import com.blindjudge.infrastructure.ai_detection.analysis.ScalaMetaAnalyzer
import com.blindjudge.infrastructure.ai_detection.rules.MarkerRule
import com.blindjudge.infrastructure.syntax.zioIsBifunctorMonad
import zio.IO
import zio.ZIO

/** Infrastructure implementation of RuleEnginePort.
 *  Encapsulates ScalaMetaAnalyzer + MarkerRule evaluation so that the application layer
 *  (AIDetectionService) has no direct dependency on infrastructure rule implementations.
 */
final class RuleEngineAdapter(
  scalaMetaAnalyzer: ScalaMetaAnalyzer,
  rules: Vector[MarkerRule],
  parallelism: Int
) extends RuleEnginePort[[E, A] =>> IO[E, A]]:

  override def evaluate(snapshot: RepositorySnapshot): IO[DetectionError, RuleEngineOutput] =
    for
      context      <- scalaMetaAnalyzer.buildContext(snapshot)
      globalEvals  <- ZIO.foreachPar(rules)(_.evaluate(context))
                        .withParallelism(parallelism)
                        .map(_.flatten)
      perFileRules  = rules.filter(_.perFileApplicable)
      perFileEvals <- ZIO.foreachPar(context.parsedFiles) { parsedFile =>
                        val fileSnapshot = snapshot.copy(scalaFiles = Vector(parsedFile.file))
                        val fileContext  = AnalysisContext(fileSnapshot, Vector(parsedFile), context.traitImplementations)
                        ZIO.foreachPar(perFileRules)(_.evaluate(fileContext))
                          .withParallelism(parallelism)
                          .map(evals => PerFileEvaluations(parsedFile.file.relativePath, evals.flatten))
                      }.withParallelism(parallelism)
    yield RuleEngineOutput(
      ruleDefinitions   = rules.map(_.definition),
      globalEvaluations = globalEvals,
      perFileEvaluations = perFileEvals
    )
