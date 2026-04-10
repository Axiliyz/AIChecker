package com.blindjudge.domain.ports

import com.blindjudge.domain.error.DetectionError
import com.blindjudge.domain.model.AIDetectionResult
import com.blindjudge.domain.model.RepositorySource
import com.blindjudge.domain.syntax.BifunctorMonad

/** Tagless Final: parameterised over a bifunctor F[Error, Result].
 *  The BifunctorMonad constraint gives implementations the vocabulary to compose
 *  F-values (flatMap, raiseError, mapError) without coupling to ZIO directly.
 *  Production binding: F = [E, A] =>> zio.IO[E, A]
 */
trait AIDetectionPort[F[_, _]: BifunctorMonad]:
  def analyze(source: RepositorySource): F[DetectionError, AIDetectionResult]
