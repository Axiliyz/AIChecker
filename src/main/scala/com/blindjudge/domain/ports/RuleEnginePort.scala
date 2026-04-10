package com.blindjudge.domain.ports

import com.blindjudge.domain.error.DetectionError
import com.blindjudge.domain.model.RepositorySnapshot
import com.blindjudge.domain.model.RuleEngineOutput
import com.blindjudge.domain.syntax.BifunctorMonad

/** Tagless Final port for the rule evaluation engine.
 *  Decouples the application layer (AIDetectionService) from concrete infrastructure
 *  implementations (ScalaMetaAnalyzer, MarkerRule, etc.).
 *  Production binding: F = [E, A] =>> zio.IO[E, A]
 */
trait RuleEnginePort[F[_, _]: BifunctorMonad]:
  def evaluate(snapshot: RepositorySnapshot): F[DetectionError, RuleEngineOutput]
